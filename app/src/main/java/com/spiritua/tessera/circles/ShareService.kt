package com.spiritua.tessera.circles

import com.spiritua.tessera.R
import com.spiritua.tessera.i18n.Tr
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
        val plain = m.media?.open() ?: throw IllegalStateException(Tr.s(R.string.message_efface_ou_retire))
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

    /** Identifiant du blob d'un message à pièce jointe de ma base locale (null pour un texte). */
    private fun mediaBlobId(m: ChatMessage): String? {
        if (!m.remote) return null
        val plain = m.media?.open() ?: return null
        return try {
            d.messages.decodeContent(plain).blobId
        } finally {
            plain.fill(0)
        }
    }

    // ------------------------------------------------------------------ Demandeur (Bob)

    /** Demande à l'auteur du message reçu [localId] l'autorisation de le transférer à [recipient]. */
    suspend fun ask(localId: String, recipient: String): Result<Unit> = runCatching {
        val m = d.vault.message(localId) ?: throw IllegalStateException(Tr.s(R.string.message_introuvable))
        require(!m.fromMe) { Tr.s(R.string.c_est_propre_message_tu) }
        require(!m.retracted && m.media != null) { Tr.s(R.string.message_retire_ou_efface) }
        val mid = m.serverId ?: throw IllegalStateException(Tr.s(R.string.message_non_partageable))
        val author = m.linkId
        require(recipient != author && recipient != d.me()) { Tr.s(R.string.choisis_autre_destinataire) }
        val to = d.vault.contact(recipient)?.takeIf { it.status == Contact.ACTIVE && !it.blocked }
            ?: throw IllegalStateException(Tr.s(R.string.destinataire_doit_etre_liens_actifs))
        val ask = ShareAsk(Ids.random(), author, mid, recipient, System.currentTimeMillis())
        d.send(author, Kinds.SHARE_ASK, Ext(ask = ask.id, mid = mid, to = recipient, toHandle = to.handle)).getOrThrow()
        store.upsertAsk(ask)
        store.log(Tr.s(R.string.tu_as_demande_partager_son, d.handleOf(author)), Tr.s(R.string.vers_attente_son_accord, to.handle), 0xFFA4ABA7)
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
            store.log(Tr.s(R.string.autorisation_rejetee, d.handleOf(from)), if (!sigOk) Tr.s(R.string.signature_invalide) else if (!fpOk) Tr.s(R.string.contenu_ne_correspond_pas) else Tr.s(R.string.expiree), 0xFFA4ABA7)
            return
        }
        store.upsertAsk(ask.copy(state = ShareAsk.GRANTED, grantId = g.id, issuedAt = g.issuedAt, expiresAt = g.expiresAt, sig = g.sig))
        store.log(Tr.s(R.string.autorise_transferer_fois, d.handleOf(from)), Tr.s(R.string.vers_valable_10_min_signature, d.handleOf(ask.recipient)), 0xFF5FE3B8)
        forward(ask.id)
    }

    fun onRefused(from: String, c: SealedContent) {
        val ask = store.ask(d.ext(c)?.ask ?: return) ?: return
        if (ask.author != from || ask.state != ShareAsk.PENDING) return
        store.upsertAsk(ask.copy(state = ShareAsk.REFUSED))
        store.log(Tr.s(R.string.refuse_partage, d.handleOf(from)), Tr.s(R.string.message_reste_entre_vous), 0xFF2ED3A0)
    }

    /** Transfère (une seule fois) le message autorisé : dépôt + consommation dans le même lot. */
    suspend fun forward(askId: String): Result<Unit> = runCatching {
        val ask = store.ask(askId) ?: throw IllegalStateException(Tr.s(R.string.demande_introuvable))
        require(ask.state == ShareAsk.GRANTED) { Tr.s(R.string.pas_autorisation_valable) }
        if (System.currentTimeMillis() >= ask.expiresAt) {
            store.upsertAsk(ask.copy(state = ShareAsk.FAILED))
            throw IllegalStateException(Tr.s(R.string.autorisation_expiree_10_min))
        }
        val be = backend() ?: throw IllegalStateException(Tr.s(R.string.serveur_indisponible))
        val m = d.vault.message(ask.mid) ?: throw IllegalStateException(Tr.s(R.string.message_efface))
        val plain = m.media?.open() ?: throw IllegalStateException(Tr.s(R.string.message_efface))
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
            throw IllegalStateException(Tr.s(R.string.transfert_refuse_par_serveur_autorisatio))
        }
        store.upsertAsk(ask.copy(state = ShareAsk.USED))
        store.log(Tr.s(R.string.message_transfere, d.handleOf(ask.author), to.handle), Tr.s(R.string.autorisation_consommee_usage_unique), 0xFF5FE3B8)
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
            store.log(Tr.s(R.string.demande_partage_ignoree), Tr.s(R.string.message_inconnu_ou_deja_efface, d.handleOf(from)), 0xFFA4ABA7)
            return
        }
        // Le pseudo annoncé du destinataire doit appartenir à ce compte.
        val handle = e.toHandle?.takeIf { transport.lookupHandle(it) == to } ?: d.vault.contact(to)?.handle ?: "inconnu"
        if (store.incoming(askId) != null) return
        store.upsertIncoming(ShareIncoming(askId, from, mid, to, handle, System.currentTimeMillis()))
    }

    /** J'autorise : autorisation signée, publiée (grants/{gid}) puis remise scellée au demandeur. */
    suspend fun allow(incomingId: String): Result<Unit> = runCatching {
        val inc = store.incoming(incomingId) ?: throw IllegalStateException(Tr.s(R.string.demande_introuvable))
        require(inc.state == ShareAsk.PENDING) { Tr.s(R.string.deja_traitee) }
        val m = d.vault.messageByServerId(inc.mid)?.takeIf { it.fromMe } ?: throw IllegalStateException(Tr.s(R.string.message_expire))
        val now = System.currentTimeMillis()
        val grant = ShareGrant(Ids.random(), d.me(), inc.requester, inc.recipient, fingerprint(m, inc.mid), now, now + ShareGrant.VALIDITY_MS)
            .signedWith(IdentitySigner(d.crypto))
        // Pièce jointe : le destinataire final devient lecteur déclaré du blob (règles : lecteurs, audit X03).
        mediaBlobId(m)?.let { bid -> transport.addBlobReader(bid, inc.recipient).getOrThrow() }
        transport.publishGrant(grant).getOrThrow()
        d.send(inc.requester, Kinds.SHARE_OK, Ext(ask = inc.id, grant = grant.toWire())).getOrThrow()
        store.upsertIncoming(inc.copy(state = ShareAsk.GRANTED))
        store.log(Tr.s(R.string.peut_transferer_fois, d.handleOf(inc.requester), inc.recipientHandle), Tr.s(R.string.autorise_par_toi_signe_valable), 0xFF5FE3B8)
    }

    suspend fun refuse(incomingId: String): Result<Unit> = runCatching {
        val inc = store.incoming(incomingId) ?: throw IllegalStateException(Tr.s(R.string.demande_introuvable))
        store.upsertIncoming(inc.copy(state = ShareAsk.REFUSED))
        d.send(inc.requester, Kinds.SHARE_NO, Ext(ask = inc.id))
        store.log(Tr.s(R.string.voulait_partager_message, d.handleOf(inc.requester)), Tr.s(R.string.refuse_par_toi), 0xFF2ED3A0)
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
        val reject: (String) -> Unit = { why -> store.log(Tr.s(R.string.transfert_rejete, d.handleOf(from)), why, 0xFFA4ABA7) }
        if (g.b != from || g.c != d.me() || g.a == from || g.a == d.me() || e.author != g.a) return reject(Tr.s(R.string.autorisation_qui_ne_te_concerne))
        val server = backend()?.fetchGrant(g.id) ?: return reject(Tr.s(R.string.autorisation_introuvable_sur_serveur))
        val mhOk = server.mh != null && MessageDigest.isEqual(server.mh, com.spiritua.tessera.transport.Schema.grantMessageHash(item.id))
        if (!server.used || !mhOk || server.a != g.a || server.b != from || server.c != d.me()) {
            return reject(Tr.s(R.string.autorisation_non_consommee_pour_ce))
        }
        val grant = g.toGrant()
        if (!MessageDigest.isEqual(server.fp, grant.contentHash)) return reject(Tr.s(R.string.empreinte_differente_celle_autorisee))
        // Auteur vérifié seulement si c'est un contact à la clé épinglée et inchangée ; sinon sa clé vient
        // du serveur et l'affichage le dit (AUD-08 : jamais « signature vérifiée » sur la foi du serveur).
        val authorContact = d.vault.contact(g.a)?.takeIf { !it.keyChanged }
        val authorVerified = authorContact != null
        val authorIk = authorContact?.ik?.let { d.b64d.decode(it) } ?: transport.fetchIdentityKey(g.a) ?: return reject(Tr.s(R.string.cle_auteur_indisponible))
        if (!verifier.verify(authorIk, grant.signedBytes(), grant.signature)) return reject(Tr.s(R.string.signature_auteur_invalide))
        val fp = if (kind == Kind.TEXT) ShareFingerprint.of(mid, Kind.TEXT.name, inner.text)
        else ShareFingerprint.of(mid, kind.name, inner.blobId, inner.mediaKey, inner.mediaNonce)
        if (!MessageDigest.isEqual(fp, grant.contentHash)) return reject(Tr.s(R.string.contenu_modifie_apres_accord))
        if (item.sentAt < grant.issuedAt - 120_000L || item.sentAt > grant.expiresAt + 120_000L) return reject(Tr.s(R.string.transfert_hors_fenetre_10_min))
        val authorName = e.authorHandle?.takeIf { transport.lookupHandle(it) == g.a }?.let { "@$it" } ?: Tr.s(R.string.son_auteur)
        // La mention ne va jamais dans le texte : un contact pourrait en écrire une fausse, identique.
        val mention = if (authorVerified) Tr.s(R.string.shared_with_consent_header, authorName) else Tr.s(R.string.partage_avec_accord, authorName) + "\n" + Tr.s(R.string.auteur_non_verifie_cle_serveur)
        val payload = if (kind == Kind.TEXT) {
            (inner.text ?: "").take(com.spiritua.tessera.security.InputRules.MESSAGE_MAX).toByteArray()
        } else {
            d.messages.encodeContent(d.messages.pieceJointe(inner) ?: return)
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
                remote = kind != Kind.TEXT, fileName = com.spiritua.tessera.security.InputRules.fileName(inner.name ?: Tr.s(R.string.partage_avec_accord, authorName)),
                mime = inner.mime?.take(80), size = inner.size, partage = mention,
            ),
        )
        store.log(
            Tr.s(R.string.transfere_message, d.handleOf(from), authorName),
            if (authorVerified) Tr.s(R.string.accord_auteur_verifie_signature_empreint) else Tr.s(R.string.auteur_non_verifie_cle_serveur),
            if (authorVerified) 0xFF5FE3B8 else 0xFFD8BE7A,
        )
    }

    private fun GrantWire.toGrant() = ShareGrant(id, a, b, c, d.b64d.decode(fp), issuedAt, expiresAt, d.b64d.decode(sig))

    private fun ShareGrant.toWire() = GrantWire(
        grantId, authorUid, requesterUid, recipientUid, d.b64.encodeToString(contentHash), issuedAt, expiresAt, d.b64.encodeToString(signature),
    )
}
