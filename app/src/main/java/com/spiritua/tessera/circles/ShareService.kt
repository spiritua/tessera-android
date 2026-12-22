package com.spiritua.tessera.circles

import com.spiritua.tessera.crypto.signal.IdentitySigner
import com.spiritua.tessera.crypto.signal.IdentityVerifier
import com.spiritua.tessera.data.ChatMessage
import com.spiritua.tessera.data.Contact
import com.spiritua.tessera.data.Kind
import com.spiritua.tessera.data.SealedMedia
import com.spiritua.tessera.domain.ReadMode
import com.spiritua.tessera.domain.ShareGrant
import com.spiritua.tessera.domain.sha256
import com.spiritua.tessera.messaging.SealedContent
import com.spiritua.tessera.transport.Ids
import com.spiritua.tessera.transport.InboxItem
import com.spiritua.tessera.transport.Transport
import java.security.MessageDigest

/**
 * Partage avec consentement entre contacts réels.
 *  1. Bob demande à Alice (auteur) de transférer un message d'elle à Carol (message scellé).
 *  2. Alice autorise : autorisation signée (XEdDSA, clé d'identité) — destinataire précis, usage unique,
 *     10 min, empreinte du contenu — publiée dans grants/{gid} et remise à Bob (scellée).
 *  3. Bob transfère : dépôt chez Carol ET consommation de l'autorisation dans le même lot (règles).
 *  4. Carol vérifie la signature d'Alice, l'empreinte, et que l'autorisation a été consommée pour CE message.
 */
class ShareService(
    private val d: Direct,
    private val store: CircleStore,
    private val transport: Transport,
    private val backend: () -> CircleBackend?,
) {
    private val verifier get() = IdentityVerifier(d.crypto)

    /** Empreinte d'un message de ma base locale (texte, ou référence complète de la pièce jointe). */
    private fun fingerprint(m: ChatMessage, serverMid: String): ByteArray {
        val plain = m.media?.open() ?: throw IllegalStateException("Message effacé ou retiré")
        try {
            return if (m.remote) {
                val c = d.messages.decodeContent(plain)
                ShareFingerprint.of(serverMid, m.kind.name, c.blobId, c.mediaKey, c.mediaNonce)
            } else {
                ShareFingerprint.of(serverMid, Kind.TEXT.name, String(plain, Charsets.UTF_8))
            }
        } finally {
            plain.fill(0)
        }
    }

    // ------------------------------------------------------------------ Demandeur (Bob)

    /** Demande à l'auteur du message reçu [localId] l'autorisation de le transférer à [recipient]. */
    suspend fun ask(localId: String, recipient: String): Result<Unit> = runCatching {
        val m = d.vault.message(localId) ?: throw IllegalStateException("Message introuvable")
        require(!m.fromMe) { "C'est ton propre message : tu n'as besoin de l'accord de personne." }
        require(!m.retracted && m.media != null) { "Message retiré ou effacé" }
        val mid = m.serverId ?: throw IllegalStateException("Message non partageable")
        val author = m.linkId
        require(recipient != author && recipient != d.me()) { "Choisis un autre destinataire" }
        val to = d.vault.contact(recipient)?.takeIf { it.status == Contact.ACTIVE && !it.blocked }
            ?: throw IllegalStateException("Le destinataire doit être un de tes liens actifs")
        val ask = ShareAsk(Ids.random(), author, mid, recipient, System.currentTimeMillis())
        d.send(author, Kinds.SHARE_ASK, Ext(ask = ask.id, mid = mid, to = recipient, toHandle = to.handle)).getOrThrow()
        store.upsertAsk(ask)
        store.log("Tu as demandé à ${d.handleOf(author)} de partager son message", "Vers @${to.handle} · en attente de son accord", 0xFFA4ABA7)
    }

    /** Autorisation reçue de l'auteur : vérifiée (signature, empreinte, destinataire) puis transfert immédiat. */
    suspend fun onGranted(from: String, c: SealedContent) {
        val e = d.ext(c) ?: return
        val ask = store.ask(e.ask ?: return) ?: return
        val g = e.grant ?: return
        if (ask.author != from || ask.state != ShareAsk.PENDING) return
        if (g.a != from || g.b != d.me() || g.c != ask.recipient || !Ids.isValid(g.id)) return
        val author = d.vault.contact(from) ?: return
        val grant = g.toGrant()
        val m = d.vault.message(ask.mid)
        val fpOk = m != null && runCatching { MessageDigest.isEqual(fingerprint(m, ask.mid), grant.contentHash) }.getOrDefault(false)
        val sigOk = verifier.verify(d.b64d.decode(author.ik), grant.signedBytes(), grant.signature)
        if (!fpOk || !sigOk || System.currentTimeMillis() >= grant.expiresAt) {
            store.upsertAsk(ask.copy(state = ShareAsk.FAILED))
            store.log("Autorisation de ${d.handleOf(from)} rejetée", if (!sigOk) "Signature invalide" else if (!fpOk) "Le contenu ne correspond pas" else "Expirée", 0xFFA4ABA7)
            return
        }
        store.upsertAsk(ask.copy(state = ShareAsk.GRANTED, grantId = g.id, issuedAt = g.issuedAt, expiresAt = g.expiresAt, sig = g.sig))
        store.log("${d.handleOf(from)} t'autorise à transférer, une fois", "Vers ${d.handleOf(ask.recipient)} · valable 10 min · signature vérifiée", 0xFF5FE3B8)
        forward(ask.id)
    }

    fun onRefused(from: String, c: SealedContent) {
        val ask = store.ask(d.ext(c)?.ask ?: return) ?: return
        if (ask.author != from || ask.state != ShareAsk.PENDING) return
        store.upsertAsk(ask.copy(state = ShareAsk.REFUSED))
        store.log("${d.handleOf(from)} a refusé le partage", "Le message reste entre vous", 0xFF2ED3A0)
    }

    /** Transfère (une seule fois) le message autorisé : dépôt + consommation dans le même lot. */
    suspend fun forward(askId: String): Result<Unit> = runCatching {
        val ask = store.ask(askId) ?: throw IllegalStateException("Demande introuvable")
        require(ask.state == ShareAsk.GRANTED) { "Pas d'autorisation valable" }
        if (System.currentTimeMillis() >= ask.expiresAt) {
            store.upsertAsk(ask.copy(state = ShareAsk.FAILED))
            throw IllegalStateException("Autorisation expirée (10 min)")
        }
        val be = backend() ?: throw IllegalStateException("Serveur indisponible")
        val m = d.vault.message(ask.mid) ?: throw IllegalStateException("Message effacé")
        val plain = m.media?.open() ?: throw IllegalStateException("Message effacé")
        val inner: SealedContent = try {
            if (m.remote) d.messages.decodeContent(plain)
            else SealedContent(Ids.random(), "text", text = String(plain, Charsets.UTF_8), mode = m.mode.name, sentAt = m.sentAt)
        } finally {
            plain.fill(0)
        }
        val wire = GrantWire(ask.grantId!!, ask.author, d.me(), ask.recipient, "", ask.issuedAt, ask.expiresAt, ask.sig!!)
        val fp = fingerprint(m, ask.mid)
        val fwd = d.content(
            Kinds.FORWARD,
            Ext(
                grant = wire.copy(fp = d.b64.encodeToString(fp)),
                inner = d.json.encodeToString(SealedContent.serializer(), inner),
                author = ask.author, authorHandle = d.vault.contact(ask.author)?.handle,
                mid = ask.mid, kindName = m.kind.name,
            ),
        ).copy(mode = m.mode.name)
        val (to, ak) = d.ready(ask.recipient)
        val env = d.messages.seal(ask.recipient, fwd, d.b64d.decode(to.ik))
        be.sendForwarded(ask.recipient, ak, env, sha256(Ids.secret32()), wire.id).getOrElse {
            store.upsertAsk(ask.copy(state = ShareAsk.FAILED))
            throw IllegalStateException("Transfert refusé par le serveur (autorisation déjà utilisée ou expirée).")
        }
        store.upsertAsk(ask.copy(state = ShareAsk.USED))
        store.log("Message de ${d.handleOf(ask.author)} transféré à @${to.handle}", "Autorisation consommée · usage unique", 0xFF5FE3B8)
    }

    // ------------------------------------------------------------------ Auteur (Alice)

    /** Demande reçue : acceptée seulement pour un message que J'AI envoyé à ce contact. */
    suspend fun onAsk(from: String, c: SealedContent) {
        if (!d.isActiveContact(from)) return
        val e = d.ext(c) ?: return
        val askId = e.ask?.takeIf { Ids.isValid(it) } ?: return
        val mid = e.mid ?: return
        val to = e.to ?: return
        val mine = d.vault.messageByServerId(mid)
        if (mine == null || !mine.fromMe || mine.linkId != from || mine.retracted || to == from || to == d.me()) {
            store.log("Demande de partage ignorée", "De ${d.handleOf(from)} : message inconnu ou déjà effacé", 0xFFA4ABA7)
            return
        }
        // Le pseudo annoncé du destinataire doit appartenir à ce compte.
        val handle = e.toHandle?.takeIf { transport.lookupHandle(it) == to } ?: d.vault.contact(to)?.handle ?: "inconnu"
        if (store.incoming(askId) != null) return
        store.upsertIncoming(ShareIncoming(askId, from, mid, to, handle, System.currentTimeMillis()))
    }

    /** J'autorise : autorisation signée, publiée (grants/{gid}) puis remise scellée au demandeur. */
    suspend fun allow(incomingId: String): Result<Unit> = runCatching {
        val inc = store.incoming(incomingId) ?: throw IllegalStateException("Demande introuvable")
        require(inc.state == ShareAsk.PENDING) { "Déjà traitée" }
        val m = d.vault.messageByServerId(inc.mid)?.takeIf { it.fromMe } ?: throw IllegalStateException("Ton message a expiré")
        val now = System.currentTimeMillis()
        val grant = ShareGrant(Ids.random(), d.me(), inc.requester, inc.recipient, fingerprint(m, inc.mid), now, now + ShareGrant.VALIDITY_MS)
            .signedWith(IdentitySigner(d.crypto))
        transport.publishGrant(grant).getOrThrow()
        d.send(inc.requester, Kinds.SHARE_OK, Ext(ask = inc.id, grant = grant.toWire())).getOrThrow()
        store.upsertIncoming(inc.copy(state = ShareAsk.GRANTED))
        store.log("${d.handleOf(inc.requester)} peut transférer à @${inc.recipientHandle}, une fois", "Autorisé par toi · signé · valable 10 min", 0xFF5FE3B8)
    }

    suspend fun refuse(incomingId: String): Result<Unit> = runCatching {
        val inc = store.incoming(incomingId) ?: throw IllegalStateException("Demande introuvable")
        store.upsertIncoming(inc.copy(state = ShareAsk.REFUSED))
        d.send(inc.requester, Kinds.SHARE_NO, Ext(ask = inc.id))
        store.log("${d.handleOf(inc.requester)} voulait partager ton message", "Refusé par toi", 0xFF2ED3A0)
    }

    // ------------------------------------------------------------------ Destinataire final (Carol)

    /**
     * Message transféré reçu de [from] : n'est affiché que si l'autorisation est signée par l'auteur,
     * désigne [from] comme demandeur et moi comme destinataire, correspond au contenu, et a été
     * consommée côté serveur pour CE message précis.
     */
    suspend fun onForward(item: InboxItem, from: String, c: SealedContent) {
        if (!d.isActiveContact(from)) return
        val e = d.ext(c) ?: return
        val g = e.grant ?: return
        val inner = e.inner?.let { runCatching { d.json.decodeFromString(SealedContent.serializer(), it) }.getOrNull() } ?: return
        val kind = runCatching { Kind.valueOf(e.kindName ?: "") }.getOrNull() ?: return
        val mid = e.mid ?: return
        val reject: (String) -> Unit = { why -> store.log("Transfert de ${d.handleOf(from)} rejeté", why, 0xFFA4ABA7) }
        if (g.b != from || g.c != d.me() || g.a == from || g.a == d.me() || e.author != g.a) return reject("autorisation qui ne te concerne pas")
        val server = backend()?.fetchGrant(g.id) ?: return reject("autorisation introuvable sur le serveur")
        if (!server.used || server.mid != item.id || server.a != g.a || server.b != from || server.c != d.me()) {
            return reject("autorisation non consommée pour ce message (volée ou réutilisée)")
        }
        val grant = g.toGrant()
        if (!MessageDigest.isEqual(server.fp, grant.contentHash)) return reject("empreinte différente de celle autorisée")
        val authorIk = d.vault.contact(g.a)?.ik?.let { d.b64d.decode(it) } ?: transport.fetchIdentityKey(g.a) ?: return reject("clé de l'auteur indisponible")
        if (!verifier.verify(authorIk, grant.signedBytes(), grant.signature)) return reject("signature de l'auteur invalide")
        val fp = if (kind == Kind.TEXT) ShareFingerprint.of(mid, Kind.TEXT.name, inner.text)
        else ShareFingerprint.of(mid, kind.name, inner.blobId, inner.mediaKey, inner.mediaNonce)
        if (!MessageDigest.isEqual(fp, grant.contentHash)) return reject("contenu modifié après l'accord")
        if (item.sentAt < grant.issuedAt - 120_000L || item.sentAt > grant.expiresAt + 120_000L) return reject("transfert hors de la fenêtre de 10 min")
        val authorName = e.authorHandle?.takeIf { transport.lookupHandle(it) == g.a }?.let { "@$it" } ?: "son auteur"
        val payload = if (kind == Kind.TEXT) {
            "↪ Partagé avec l'accord de $authorName · signature vérifiée\n\n${inner.text ?: ""}".toByteArray()
        } else {
            d.messages.encodeContent(inner)
        }
        val media = try {
            SealedMedia.seal(payload, item.id)
        } finally {
            payload.fill(0)
        }
        d.vault.addMessage(
            ChatMessage(
                id = item.id, linkId = from, fromMe = false, kind = kind, mode = ReadMode.fromKey(c.mode),
                sentAt = item.sentAt, expiry = d.vault.newExpiry(item.sentAt), media = media,
                remote = kind != Kind.TEXT, fileName = (inner.name ?: "Partagé avec l'accord de $authorName").take(120),
                mime = inner.mime?.take(80), size = inner.size,
            ),
        )
        store.log("${d.handleOf(from)} t'a transféré un message de $authorName", "Accord de l'auteur vérifié (signature, empreinte, usage unique)", 0xFF5FE3B8)
    }

    private fun GrantWire.toGrant() = ShareGrant(id, a, b, c, d.b64d.decode(fp), issuedAt, expiresAt, d.b64d.decode(sig))

    private fun ShareGrant.toWire() = GrantWire(
        grantId, authorUid, requesterUid, recipientUid, d.b64.encodeToString(contentHash), issuedAt, expiresAt, d.b64.encodeToString(signature),
    )
}
