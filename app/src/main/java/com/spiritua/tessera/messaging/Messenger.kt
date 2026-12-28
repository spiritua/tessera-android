package com.spiritua.tessera.messaging

import com.spiritua.tessera.R
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.crypto.CryptoEngine
import com.spiritua.tessera.data.ChatMessage
import com.spiritua.tessera.data.Contact
import com.spiritua.tessera.data.Kind
import com.spiritua.tessera.data.Retract
import com.spiritua.tessera.data.SealedMedia
import com.spiritua.tessera.data.VaultRepository
import com.spiritua.tessera.domain.Expiry
import com.spiritua.tessera.domain.ModificationRule
import com.spiritua.tessera.domain.ReadMode
import com.spiritua.tessera.domain.RetractionRule
import com.spiritua.tessera.moderation.Franking
import com.spiritua.tessera.security.AccountStore
import com.spiritua.tessera.security.EncryptedFileStore
import com.spiritua.tessera.transport.Ids
import com.spiritua.tessera.transport.InboxItem
import com.spiritua.tessera.transport.Schema
import com.spiritua.tessera.transport.Transport
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.security.MessageDigest
import java.util.Base64

/**
 * Chef d'orchestre de la messagerie réelle (mode serveur) : contacts (QR en face à face, @pseudo),
 * demandes, réception en direct, envoi texte et médias, statut « lu », retrait, changement de clé.
 *
 * Le serveur ne voit que des enveloppes scellées ; toutes les vérifications d'identité ont lieu ici :
 * clé publiée (keys/{uid}) = clé du message d'ouverture, pseudo annoncé = pseudo du compte (handles/{h}),
 * clé épinglée = clé du serveur avant chaque envoi.
 */
class Messenger(
    private val crypto: CryptoEngine,
    private val transport: Transport,
    private val messages: MessageService,
    private val vault: VaultRepository,
    private val account: AccountStore,
    private val mailboxKeys: EncryptedFileStore,
    /** Messages retenus d'un contact dont la clé a changé (AUD-08). */
    val quarantine: Quarantine,
    private val rotateAccessKey: suspend () -> Result<Unit>,
) {
    private val b64 = Base64.getEncoder()
    private val b64d = Base64.getDecoder()
    private val inboxMutex = Mutex()

    /**
     * Appels : reçoit chaque signal d'appel authentifié (session Signal) d'un contact actif, non bloqué,
     * à la clé inchangée : (expéditeur, contenu, heure serveur du dépôt). Branché par AppContainer.
     * Doit rendre la main vite (appelé sous le verrou de la boîte).
     */
    @Volatile var onCallSignal: (suspend (String, SealedContent, Long) -> Unit)? = null
    private val requestMutex = Mutex()

    /** « En train d'écrire » ; branché par AppContainer (null : mode démo). */
    @Volatile var frappe: Frappe? = null
    private val modifications = Modifications(vault)
    /** Un retrait et une modification du même message ne se croisent pas. */
    private val modifMutex = Mutex()

    /** Relais vers le module circles (défis, Cercles, partage) ; branché par AppContainer. */
    @Volatile var extension: (suspend (item: InboxItem, from: String, content: SealedContent) -> Unit)? = null

    /** Dernier passage avant un blocage (Anneaux et fleurs) ; branché par AppContainer. */
    @Volatile var avantBlocage: (suspend (uid: String) -> Unit)? = null

    private fun me(): String = account.state.value.uid
    private fun myHandle(): String = account.state.value.handle
    private fun myAccessKey(): ByteArray =
        mailboxKeys.get(ACCESS_KEY) ?: throw IllegalStateException(Tr.s(R.string.boite_non_configuree))

    // ================================================================== QR code de contact (usage unique)

    /** QR affiché : contenu, emplacement, empreinte du jeton, heure locale d'expiration. */
    class QrTicket(val payload: String, val slot: Int, val tokenHash: String, val expiresAtMs: Long)

    /**
     * MON QR à usage unique (docs/SECURITE.md § 16) : jeton aléatoire de 128 bits dont seule l'empreinte est
     * publiée (qrt/{moi}/t/{emplacement}, 5 min, une unité de quota) ; le jeton précédent de l'emplacement est
     * révoqué. Le QR porte uid, pseudo, clé d'identité, emplacement et jeton, JAMAIS la clé d'accès de la boîte.
     */
    suspend fun publishQr(): Result<QrTicket> = runCatching {
        crypto.ensureIdentity()
        val token = ContactQr.newToken()
        val hash = ContactQr.tokenHash(token)
        val slot = transport.qrSlot()
        val payload = ContactQr.format(me(), myHandle(), crypto.publicBundle().identityKey, slot, token)
        // Noté AVANT la publication : une demande peut arriver dès que le QR est à l'écran.
        rememberIssued(hash)
        val exp = transport.publishQrToken(slot, hash).getOrThrow()
        QrTicket(payload, slot, hash, exp)
    }

    /** Vrai tant que le QR [t] est utilisable ; faux dès qu'il a servi (jeton consommé) ou a été remplacé. */
    fun watchQr(t: QrTicket): Flow<Boolean> = transport.watchQrToken(t.slot, t.tokenHash)

    /** Écran quitté : le QR encore affiché est retiré du serveur (une photo prise après ne sert à rien). */
    suspend fun revokeQr(t: QrTicket) {
        transport.revokeQrToken(t.slot, t.tokenHash)
    }

    fun parseQr(payload: String): ContactQr.Parsed? = ContactQr.parse(payload)

    /**
     * Ajout (ou vérification) en face à face : la clé du QR doit être celle publiée par le serveur. On dépose une
     * demande scellée qui PROUVE le jeton du QR et le consomme dans le même lot (règles demandeQr) : un QR ne sert
     * qu'une fois, pendant 5 min. Le contact devient « vérifié » (sceau « Vu en vrai ») ; il nous remettra sa clé
     * d'accès en acceptant. QR de la version 1 : « QR périmé, demandez-en un nouveau ».
     * @return le pseudo du contact.
     */
    suspend fun addFromQr(payload: String): Result<String> = runCatching {
        val qr = when (val r = ContactQr.read(payload)) {
            is ContactQr.Reading.Valid -> r.qr
            ContactQr.Reading.Outdated -> throw IllegalArgumentException(Tr.s(R.string.qr_perime_demandez_nouveau))
            ContactQr.Reading.Invalid -> throw IllegalArgumentException(Tr.s(R.string.ce_qr_est_pas_qr))
        }
        require(qr.uid != me()) { Tr.s(R.string.c_est_propre_qr) }
        val published = transport.fetchIdentityKey(qr.uid)
            ?: throw IllegalStateException(Tr.s(R.string.compte_introuvable_ou_reseau_indisponibl))
        if (!MessageDigest.isEqual(published, qr.identityKey)) {
            throw IllegalStateException(Tr.s(R.string.cle_ce_qr_ne_correspond))
        }
        // Le pseudo du QR est écrit par celui qui le montre : il doit appartenir à ce compte.
        if (transport.lookupHandle(qr.handle) != qr.uid) throw IllegalStateException(Tr.s(R.string.ce_qr_est_pas_qr))
        crypto.trustPeerIdentity(qr.uid, qr.identityKey)
        // Il nous avait déjà demandé par @pseudo : on accepte d'abord (nous avons sa clé d'accès).
        if (vault.contact(qr.uid)?.status == Contact.RECEIVED) acceptRequest(qr.uid).getOrThrow()
        val content = SealedContent(
            Ids.random(), SealedContent.REQUEST, sentAt = System.currentTimeMillis(),
            handle = myHandle(), accessKey = b64.encodeToString(myAccessKey()), qrToken = qr.token,
        )
        withContext(NonCancellable) {
            val env = messages.seal(qr.uid, content, qr.identityKey, Schema.REQUEST_SIZES, refreshSession = true)
            transport.sendQrContactRequest(qr.uid, env, qr.slot, qr.token).getOrElse { e ->
                val f = ContactFailure.of(e)
                // Refus des règles : jeton expiré, déjà consommé (ou remplacé par un QR plus récent).
                throw if (f.kind == com.spiritua.tessera.ui.auth.SetupFailure.Kind.CONFIG) {
                    IllegalStateException(Tr.s(R.string.qr_expire_ou_deja_utilise), e)
                } else f
            }
            val now = vault.contact(qr.uid)
            val ikB64 = b64.encodeToString(qr.identityKey)
            vault.upsertContact(
                (now ?: Contact(uid = qr.uid, handle = qr.handle, ik = ikB64, status = Contact.SENT, addedAt = System.currentTimeMillis()))
                    .copy(
                        handle = qr.handle, ik = ikB64, verified = true, keyChanged = false, blocked = false,
                        status = if (now?.status == Contact.ACTIVE) Contact.ACTIVE else Contact.SENT,
                    ),
            )
        }
        qr.handle
    }

    private val issuedLock = Any()
    private val migrationMutex = Mutex()

    /** Empreintes des derniers jetons émis par CE téléphone (coffre chiffré), pour authentifier les demandes par QR. */
    private fun rememberIssued(hash: String) = synchronized(issuedLock) {
        val raw = hexBytes(hash)
        val old = mailboxKeys.get(QR_ISSUED) ?: ByteArray(0)
        val keep = old.copyOfRange(maxOf(0, old.size - (QR_ISSUED_MAX - 1) * 32), old.size)
        mailboxKeys.put(QR_ISSUED, keep + raw)
    }

    /** Vrai (et oublié aussitôt : une seule demande par jeton) si [hash] est un jeton émis ici. */
    private fun consumeIssued(hash: String): Boolean = synchronized(issuedLock) {
        val raw = runCatching { hexBytes(hash) }.getOrNull() ?: return false
        val all = mailboxKeys.get(QR_ISSUED) ?: return false
        val chunks = (0 until all.size / 32).map { all.copyOfRange(it * 32, it * 32 + 32) }
        val found = chunks.any { MessageDigest.isEqual(it, raw) }
        if (found) mailboxKeys.put(QR_ISSUED, chunks.filterNot { MessageDigest.isEqual(it, raw) }.fold(ByteArray(0)) { a, b -> a + b })
        found
    }

    private fun hexBytes(h: String): ByteArray {
        require(ContactQr.isTokenHash(h))
        return ByteArray(32) { h.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }

    /**
     * Demande par QR authentique : jeton prouvé auprès du serveur (q, identifiant = son empreinte), identique au
     * jeton SCELLÉ par l'expéditeur, et émis par ce téléphone. Seule voie vers le sceau « Vu en vrai » chez moi.
     */
    private fun qrProof(item: InboxItem, c: SealedContent): Boolean {
        val q = item.qrToken ?: return false
        return c.qrToken == q && ContactQr.proves(q, item.id) && consumeIssued(item.id)
    }

    /**
     * Les QR de la version 1 portaient la clé d'accès PERMANENTE de ma boîte : la photo d'un ancien QR permettrait
     * encore d'y déposer des messages. Une fois, au premier affichage d'un QR v2 sur le téléphone principal (et non à
     * chaque démarrage de tous les comptes : deux contacts qui changeraient de clé au même instant pourraient perdre
     * chacun la nouvelle clé de l'autre) : nouvelle clé d'accès, remise scellée aux contacts actifs, comme après un
     * blocage. Une demande que j'ai envoyée et qui n'est pas encore acceptée se répare seule (acceptation refusée →
     * demande neuve, ContactPlan.afterAcceptFailure).
     */
    suspend fun retireOutdatedQrKey(): Unit = withContext(NonCancellable) { migrationMutex.withLock {
        if (mailboxKeys.get(QR_V2_MIGRATED) != null) return@withLock
        if (transport.qrSlot() != 0 || mailboxKeys.get(ACCESS_KEY) == null) return@withLock
        rotateAccessKey().onFailure { return@withLock }
        for (c in vault.contacts.value) {
            if (c.blocked || c.status != Contact.ACTIVE || c.ak == null) continue
            sendControl(c.uid, SealedContent.ACCESS_KEY).onFailure { ContactSteps.log("QR v2 : clé d'accès non remise · ${ContactSteps.journalDetail(it)}") }
        }
        mailboxKeys.put(QR_V2_MIGRATED, byteArrayOf(1))
        ContactSteps.log("QR v2 : clé d'accès des anciens QR retirée")
    } }

    // ================================================================== Demande par @pseudo

    /**
     * Envoie une demande de contact scellée à @pseudo (contact « non vérifié » jusqu'à vérification).
     * Chaque étape réseau a un délai ([ContactSteps]) et une trace dans le journal de diagnostic.
     */
    suspend fun requestByHandle(rawHandle: String): Result<String> = runCatching {
        withTimeout(ContactSteps.TOTAL_MS) {
            val handle = rawHandle.trim().removePrefix("@").lowercase()
            require(Schema.HANDLE_REGEX.matches(handle)) { Tr.s(R.string.pseudo_invalide_3_20_caracteres) }
            require(handle != myHandle()) { Tr.s(R.string.c_est_propre_pseudo) }
            ContactSteps.log("demande : début")
            val uid = ContactSteps.run("demande.pseudo", ContactSteps.READ_MS) { transport.lookupHandle(handle) }
                ?: throw IllegalStateException(Tr.s(R.string.aucun_compte_ou_reseau_indisponible, handle))
            val existing = vault.contact(uid)
            if (existing?.status == Contact.ACTIVE) throw IllegalStateException(Tr.s(R.string.est_deja_dans_liens, handle))
            if (existing?.restauration == Contact.A_RENOUER) {
                if (!renouer(uid).getOrThrow()) throw IdentityMismatchException()
                return@withTimeout handle
            }
            if (existing?.status == Contact.RECEIVED) {
                // Il nous a déjà écrit : accepter suffit.
                acceptRequest(uid).getOrThrow()
                return@withTimeout handle
            }
            val ik = ContactSteps.run("demande.cle", ContactSteps.READ_MS) { transport.fetchIdentityKey(uid) }
                ?: throw IllegalStateException(Tr.s(R.string.cles_introuvables, handle))
            sendRequest(uid, handle, ik)
            ContactSteps.log("demande : envoyée")
            handle
        }
    }.recoverCatching { throw ContactFailure.of(it) }

    /** Dépose une demande scellée pour [uid] (clé publiée [ik]) et le note « demande envoyée ». */
    private suspend fun sendRequest(uid: String, handle: String, ik: ByteArray) = withContext(NonCancellable) {
        // Non interrompu par l'écran (quitter la page ne laisse pas une demande déposée mais non notée) ;
        // chaque étape garde son délai.
        val content = SealedContent(
            Ids.random(), SealedContent.REQUEST, sentAt = System.currentTimeMillis(),
            handle = myHandle(), accessKey = b64.encodeToString(myAccessKey()),
        )
        // Scellement : paquet de clés (prékeys consommées contre une unité chacune) ou session existante ;
        // une session ouverte avec une ANCIENNE clé est refaite (MessageService.seal).
        val env = ContactSteps.run("demande.scellement", ContactSteps.SEND_MS) { messages.seal(uid, content, ik, Schema.REQUEST_SIZES, refreshSession = true) }
        ContactSteps.run("demande.depot", ContactSteps.SEND_MS) { transport.sendContactRequest(uid, env).getOrThrow() }
        val previous = vault.contact(uid)
        if (previous?.restauration == Contact.A_RENOUER && previous.ik == b64.encodeToString(ik)) {
            // Contact restauré, même clé : son sceau et son image sont gardés.
            vault.upsertContact(previous.copy(status = Contact.SENT, restauration = Contact.RENOUE))
            return@withContext
        }
        vault.upsertContact(
            Contact(
                uid = uid, handle = handle, ik = b64.encodeToString(ik), status = Contact.SENT,
                muted = previous?.muted ?: false, addedAt = previous?.addedAt ?: System.currentTimeMillis(),
            ),
        )
    }

    /**
     * Contact restauré d'une sauvegarde : nouvelle demande vers sa clé ÉPINGLÉE. Faux si la clé publiée a
     * changé depuis : alerte, rien n'est envoyé avant que l'utilisateur l'accepte ([acceptNewIdentity]).
     */
    suspend fun renouer(uid: String): Result<Boolean> = runCatching {
        val c = vault.contact(uid)?.takeIf { it.restauration == Contact.A_RENOUER && it.status == Contact.SENT && !it.blocked }
            ?: throw IllegalStateException(Tr.s(R.string.contact_inconnu))
        val published = ContactSteps.run("renouer.cle", ContactSteps.READ_MS) { transport.fetchIdentityKey(uid) }
            ?: throw IllegalStateException(Tr.s(R.string.reseau_indisponible))
        if (c.keyChanged || !MessageDigest.isEqual(published, b64d.decode(c.ik))) {
            vault.updateContact(uid) { it.copy(keyChanged = true, verified = false) }
            return@runCatching false
        }
        sendRequest(uid, c.handle, published)
        true
    }

    /** Traite les demandes reçues (req/{moi}/items) : authentification, puis suppression du serveur. */
    suspend fun processRequests(items: List<InboxItem>) = requestMutex.withLock {
        for (item in items.sortedBy { it.sentAt }) {
            if (vault.isProcessed(item.id)) {
                transport.deleteContactRequest(item.id)
                continue
            }
            val opened = messages.open(item).getOrElse { e ->
                if (e is ForeignEnvelopeException) {
                    // Scellée pour une autre clé : si ce téléphone n'est plus l'appareil principal du compte
                    // (clé remplacée ailleurs), elle est pour le nouveau ; on n'y touche pas.
                    vault.markProcessed(item.id)
                    if (stillPublished()) transport.deleteContactRequest(item.id)
                } else if (e !is UnverifiableException) {
                    vault.markProcessed(item.id)
                    transport.deleteContactRequest(item.id)
                }
                ContactSteps.log("réception : demande écartée · ${e.javaClass.simpleName}")
                null
            } ?: continue
            vault.markProcessed(item.id)
            transport.deleteContactRequest(item.id)
            val c = opened.content
            val from = opened.senderUid
            val ik = opened.senderIdentity ?: continue
            val ak = c.accessKey?.let { runCatching { b64d.decode(it) }.getOrNull() }
            val handle = c.handle
            if (c.kind != SealedContent.REQUEST || handle == null || ak == null || ak.size != 32) continue
            // Anti-usurpation : le pseudo annoncé doit appartenir à ce compte.
            if (transport.lookupHandle(handle) != from) {
                ContactSteps.log("réception : pseudo annoncé refusé")
                continue
            }
            val viaQr = qrProof(item, c)
            if (item.qrToken != null && !viaQr) ContactSteps.log("réception : preuve de QR non reconnue, demande sans sceau")
            val existing = vault.contact(from)
            val pinned = existing?.ik?.let { runCatching { b64d.decode(it) }.getOrNull() }
            val decision = ContactPlan.incoming(existing?.status, existing?.blocked == true, pinned, ik, (existing?.restauration ?: 0) != Contact.PAS_RESTAURE || existing?.verified == true)
            ContactSteps.log("réception : demande${if (viaQr) " par QR" else ""} · ${decision.name}")
            when (decision) {
                ContactPlan.Incoming.IGNORE -> Unit
                ContactPlan.Incoming.CROSSED_ACCEPT -> {
                    // Demandes croisées : les deux le veulent, on accepte directement. La clé épinglée devient
                    // celle de CETTE demande (authentifiée contre keys/{uid}) : il a pu remplacer la sienne
                    // depuis notre demande ; sinon l'acceptation serait scellée pour l'ancienne et perdue.
                    vault.upsertContact(
                        existing!!.copy(
                            handle = handle, ik = b64.encodeToString(ik), ak = b64.encodeToString(ak), status = Contact.ACTIVE,
                            verified = (existing.verified && MessageDigest.isEqual(pinned, ik)) || viaQr,
                        ),
                    )
                    sendControl(from, SealedContent.ACCEPT).onFailure { ContactSteps.log("acceptation croisée : échec · ${ContactSteps.journalDetail(it)}") }
                }
                ContactPlan.Incoming.ACTIVE_REACCEPT -> {
                    vault.upsertContact(existing!!.copy(ak = b64.encodeToString(ak), verified = existing.verified || viaQr))
                    // Il nous redemande alors que nous sommes liés (réinstallation, demande croisée perdue) :
                    // sans réponse, il resterait « demande envoyée » pour toujours.
                    if (peutRepondre("a", from)) sendControl(from, SealedContent.ACCEPT).onFailure { ContactSteps.log("réacceptation : échec · ${ContactSteps.journalDetail(it)}") }
                }
                ContactPlan.Incoming.ACTIVE_KEY_CHANGED -> {
                    // Nouvelle identité d'un contact lié : alerte « clé changée » (sceau retiré). Notre acceptation
                    // repart quand l'utilisateur accepte la nouvelle clé (acceptNewIdentity).
                    vault.upsertContact(existing!!.copy(ak = b64.encodeToString(ak), status = Contact.ACTIVE, keyChanged = true, verified = false))
                }
                ContactPlan.Incoming.RECEIVED -> vault.upsertContact(
                    Contact(
                        uid = from, handle = handle, ik = b64.encodeToString(ik), ak = b64.encodeToString(ak),
                        status = Contact.RECEIVED, addedAt = existing?.addedAt ?: System.currentTimeMillis(),
                        muted = existing?.muted ?: false, viaQr = viaQr,
                    ),
                )
            }
            if (decision != ContactPlan.Incoming.IGNORE && decision != ContactPlan.Incoming.ACTIVE_KEY_CHANGED) noterFonctions(from, c)
        }
    }

    /**
     * J'accepte : je lui remets MA clé d'accès (scellée) dans sa boîte.
     * Demande périmée (il a remplacé la clé de son compte, ou changé sa clé d'accès depuis) : l'acceptation
     * serait refusée par le serveur à chaque essai ; on lui envoie à la place une demande neuve, qu'il
     * acceptera automatiquement (demandes croisées). Délai sur chaque étape, trace dans le journal.
     */
    suspend fun acceptRequest(uid: String): Result<Unit> = runCatching {
        withTimeout(ContactSteps.TOTAL_MS) {
            val c = vault.contact(uid) ?: throw IllegalStateException(Tr.s(R.string.demande_introuvable))
            require(c.status == Contact.RECEIVED) { Tr.s(R.string.rien_accepter) }
            ContactSteps.log("acceptation : début")
            val published = ContactSteps.run("acceptation.cle", ContactSteps.READ_MS) { transport.fetchIdentityKey(uid) }
                ?: throw IllegalStateException(Tr.s(R.string.reseau_indisponible))
            val pinned = b64d.decode(c.ik)
            var plan = ContactPlan.beforeAccept(pinned, published)
            ContactSteps.log("acceptation : clé publiée · ${if (plan == ContactPlan.Accept.SEND_ACCEPT) "identique" else "changée"}")
            if (plan == ContactPlan.Accept.SEND_ACCEPT) {
                // CAUSE PRINCIPALE du bogue du 23/12/2026 : le contact passait « actif » AVANT l'envoi ; la carte
                // de la demande (affichée pour les seuls contacts « reçus ») quittait alors l'écran, ce qui
                // annulait sa coroutine en plein envoi ; l'annulation remettait la demande en attente et la
                // carte revenait, sans message. Désormais : statut changé APRÈS l'envoi réussi, et l'envoi,
                // borné par son délai, ne peut plus être interrompu par l'écran.
                val sent = withContext(NonCancellable) {
                    runCatching {
                        ContactSteps.run("acceptation.envoi", ContactSteps.SEND_MS) { sendControl(uid, SealedContent.ACCEPT).getOrThrow() }
                        (vault.contact(uid) ?: c).let { cur ->
                            // Demande par QR prouvé (qrProof) : sceau « Vu en vrai » de mon côté aussi.
                            vault.upsertContact(cur.copy(status = Contact.ACTIVE, verified = cur.verified || cur.viaQr, viaQr = false, keyChanged = false))
                        }
                    }
                }
                if (sent.isSuccess) {
                    ContactSteps.log("acceptation : terminée")
                    return@withTimeout
                }
                val failure = ContactFailure.of(sent.exceptionOrNull()!!)
                plan = ContactPlan.afterAcceptFailure(failure.kind) ?: throw failure
                ContactSteps.log("acceptation : refusée par le serveur, clé d'accès périmée")
            }
            // Demande périmée : demande neuve vers sa clé ACTUELLE (il nous a en « demande envoyée »,
            // ou nous ne sommes plus rien pour lui : dans les deux cas il recevra notre demande).
            ContactSteps.log("acceptation : demande neuve")
            sendRequest(uid, c.handle, published)
            ContactSteps.log("acceptation : demande neuve envoyée")
        }
    }.recoverCatching { throw ContactFailure.of(it) }

    fun refuseRequest(uid: String) {
        val c = vault.contact(uid) ?: return
        if (c.status == Contact.RECEIVED) vault.removeContact(uid)
    }

    @Volatile private var publishedCheck: Pair<Long, Boolean>? = null

    /**
     * Ma clé d'identité est-elle toujours celle publiée (keys/{moi}) ? Faux si le compte a été repris par
     * un autre téléphone (« Remplacer la clé du compte ») : ce téléphone ne doit plus rien effacer.
     * Hors ligne : vrai (comportement d'avant). Mis en cache 60 s.
     */
    private suspend fun stillPublished(): Boolean {
        val now = System.currentTimeMillis()
        publishedCheck?.let { (t, v) -> if (now - t < 60_000L) return v }
        val mine = runCatching { crypto.publicBundle().identityKey }.getOrNull() ?: return true
        val published = runCatching { withTimeout(ContactSteps.READ_MS) { transport.fetchIdentityKey(me()) } }.getOrNull() ?: return true
        val same = MessageDigest.isEqual(mine, published)
        if (!same) ContactSteps.log("appareil : clé du compte remplacée ailleurs")
        publishedCheck = now to same
        return same
    }

    private suspend fun sendControl(uid: String, kind: String): Result<Unit> = runCatching {
        val c = vault.contact(uid) ?: throw IllegalStateException(Tr.s(R.string.contact_inconnu))
        val ak = c.ak?.let { b64d.decode(it) } ?: throw IllegalStateException(Tr.s(R.string.cle_acces_inconnue))
        val content = SealedContent(
            Ids.random(), kind, sentAt = System.currentTimeMillis(),
            handle = myHandle(), accessKey = b64.encodeToString(myAccessKey()),
        )
        messages.sendContent(uid, ak, content, b64d.decode(c.ik), refreshSession = true).getOrThrow().let { }
    }

    // ================================================================== Réception

    /** Éléments de la boîte qui étaient des signaux d'appel (en mémoire) : jamais annoncés comme des messages. */
    val signauxAppel: MutableSet<String> = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap())

    /** Traite ma boîte (écouteur Firestore) : nouveaux messages, contrôle, demandes de retrait. */
    suspend fun processInbox(items: List<InboxItem>) = inboxMutex.withLock {
        runCatching { quarantine.purge(System.currentTimeMillis()) }
        for (item in items.sortedBy { it.sentAt }) {
            when (item.state) {
                Schema.State.SEALED, Schema.State.OPENED -> if (!vault.isProcessed(item.id)) receive(item)
                Schema.State.RETRACT_REQUESTED -> answerRetraction(item)
                else -> Unit
            }
        }
    }

    private suspend fun receive(item: InboxItem) {
        val opened = messages.open(item).getOrElse { e ->
            if (e is ForeignEnvelopeException) {
                // Scellé pour une autre clé du compte (clé remplacée sur un autre téléphone) : pas pour nous.
                vault.markProcessed(item.id)
                if (stillPublished()) transport.deleteFromInbox(item.id)
            } else if (e !is UnverifiableException) {
                vault.markProcessed(item.id)
                transport.deleteFromInbox(item.id)
            }
            return
        }
        vault.markProcessed(item.id)
        val from = opened.senderUid
        if (from == me()) {
            // Un autre appareil de mon compte (devices/DeviceManager) : synchronisation ou copie d'un envoi.
            val delete = runCatching { messages.devices?.onOwnDeviceMessage(item, opened) }.getOrNull() ?: true
            if (delete) transport.deleteFromInbox(item.id)
            return
        }
        val c = opened.content.copy(fr = null, ver = 0) // clé de frappe et version : jamais gardées avec un message
        val contact = vault.contact(from)
        val senderIk = opened.senderIdentity
        // Clé changée (acceptée par libsignal car identique à celle publiée) : alerte, sceau retiré, et
        // QUARANTAINE (AUD-08) : rien de ce que la nouvelle clé a signé n'est affiché ni traité avant que
        // l'utilisateur l'accepte. Les signaux d'appel, éphémères, sont simplement ignorés.
        if (contact != null && senderIk != null && !MessageDigest.isEqual(senderIk, b64d.decode(contact.ik))) {
            vault.updateContact(from) { it.copy(keyChanged = true, verified = false) }
            if (c.kind != SealedContent.CALL && !contact.blocked) {
                runCatching {
                    quarantine.add(
                        Quarantine.Entry(from, b64.encodeToString(senderIk), item.id, item.sentAt, b64.encodeToString(messages.encodeContent(c))),
                    )
                }
            }
            transport.deleteFromInbox(item.id)
            return
        }
        if (opened.senderDevice == 1) noterFonctions(from, opened.content)
        if (c.kind in SealedContent.MESSAGE_KINDS && opened.senderDevice == 1) frappe?.recevoir(from, opened.content)
        dispatch(item, from, c, senderIk, contact)
    }

    /** Version annoncée par le téléphone principal d'un contact authentifié. Jamais abaissée : un ancien message peut arriver tard. */
    private fun noterFonctions(uid: String, c: SealedContent) {
        val v = Fonctions.lue(c)
        if (v > (vault.contact(uid)?.fonctions ?: return)) vault.updateContact(uid) { it.copy(fonctions = v) }
    }

    /** Ce contact n'a pas encore montré qu'il sait afficher [minimum] : à dire avant l'envoi, sans le bloquer. */
    fun pasAJour(uid: String, minimum: Int): Boolean = vault.contact(uid)?.let { it.fonctions < minimum } == true

    /** Traitement d'un contenu authentifié (réception directe, ou sortie de quarantaine après acceptation de la clé). */
    private suspend fun dispatch(item: InboxItem, from: String, c: SealedContent, senderIk: ByteArray?, contact: Contact?, replay: Boolean = false) {
        when (c.kind) {
            SealedContent.ACCEPT, SealedContent.HELLO, SealedContent.ACCESS_KEY -> {
                handleControl(from, c, senderIk)
                if (!replay) transport.deleteFromInbox(item.id)
            }
            SealedContent.CALL -> {
                // Signal éphémère : jamais stocké, effacé du serveur dès sa lecture.
                if (replay) return
                signauxAppel += item.id
                transport.deleteFromInbox(item.id)
                val now = vault.contact(from)
                if (now != null && now.status == Contact.ACTIVE && !now.blocked && !now.keyChanged) {
                    runCatching { onCallSignal?.invoke(from, c, item.sentAt) }
                }
            }
            SealedContent.REACTION -> {
                signauxAppel += item.id
                if (!replay) transport.deleteFromInbox(item.id)
                if (contact == null || contact.status != Contact.ACTIVE || contact.blocked) return
                val cible = c.re?.let { vault.messageByServerId(it) }?.takeIf { it.linkId == from && !it.retracted } ?: return
                vault.updateMessage(cible.id) { it.copy(saReaction = c.text?.takeIf { t -> CODE_EMOJI.matches(t) }) }
            }
            SealedContent.EDIT -> {
                signauxAppel += item.id // corriger une faute ne notifie pas
                if (!replay) transport.deleteFromInbox(item.id)
                if (contact == null || contact.status != Contact.ACTIVE || contact.blocked) return
                val tag = frankingTag(from, c.copy(kind = SealedContent.TEXT), ByteArray(0), Kind.TEXT)
                modifications.recevoir(from, deMoi = false, c, item.sentAt, tag)
            }
            SealedContent.ANIMAL -> {
                signauxAppel += item.id
                if (!replay) transport.deleteFromInbox(item.id)
                if (contact == null || contact.status != Contact.ACTIVE || contact.blocked) return
                val code = c.text?.takeIf { CODE_ANIMAL.matches(it) }
                // « Moi aussi » : ce proche vient d'installer une version qui connaît les animaux ; celui que je lui avais
                // envoyé avant a été ignoré par son ancienne version, il faut le lui renvoyer.
                val renvoyer = c.reason == ANIMAL_AUSSI && peutRepondre("i", from)
                vault.updateContact(from) { it.copy(animal = code, animalEnvoye = if (renvoyer) null else it.animalEnvoye) }
            }
            in SealedContent.MESSAGE_KINDS -> {
                if (contact == null || contact.status != Contact.ACTIVE || contact.blocked) {
                    if (!replay) transport.deleteFromInbox(item.id)
                    return
                }
                storeReceived(item, c, from)
            }
            else -> {
                // Défis, invitations de Cercle, partage avec consentement (module circles).
                extension?.let { ext -> runCatching { ext(item, from, c) } }
                if (!replay) transport.deleteFromInbox(item.id)
            }
        }
    }

    private val reponses = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** Une réponse automatique par contact et par sorte toutes les 10 min : sinon il dépense MON quota d'envoi. */
    private fun peutRepondre(sorte: String, uid: String): Boolean {
        val now = System.currentTimeMillis()
        var ok = false
        reponses.compute("$sorte/$uid") { _, avant -> if (avant == null || now - avant >= 600_000L) { ok = true; now } else avant }
        return ok
    }

    private suspend fun handleControl(from: String, c: SealedContent, senderIk: ByteArray?) {
        val ak = c.accessKey?.let { runCatching { b64d.decode(it) }.getOrNull() }?.takeIf { it.size == 32 } ?: return
        val existing = vault.contact(from)
        if (existing?.blocked == true) return
        when (c.kind) {
            SealedContent.ACCEPT -> if (existing != null && existing.status == Contact.SENT) {
                vault.upsertContact(existing.copy(ak = b64.encodeToString(ak), status = Contact.ACTIVE))
            }
            SealedContent.ACCESS_KEY -> if (existing != null && existing.status == Contact.ACTIVE) {
                vault.upsertContact(existing.copy(ak = b64.encodeToString(ak)))
            }
            SealedContent.HELLO -> {
                // Quelqu'un a scanné MON QR (il avait donc ma clé d'accès).
                if (existing == null) {
                    val handle = c.handle?.takeIf { Schema.HANDLE_REGEX.matches(it) } ?: return
                    // Anti-usurpation : le pseudo annoncé doit appartenir à ce compte.
                    if (transport.lookupHandle(handle) != from) return
                    val ik = senderIk ?: return
                    vault.upsertContact(
                        Contact(
                            uid = from, handle = handle, ik = b64.encodeToString(ik), ak = b64.encodeToString(ak),
                            // Ancien client (QR v1, sans jeton prouvé) : pas de sceau « Vu en vrai ».
                            status = Contact.RECEIVED, addedAt = System.currentTimeMillis(), viaQr = false,
                        ),
                    )
                } else if (existing.status == Contact.SENT) {
                    vault.upsertContact(existing.copy(ak = b64.encodeToString(ak), status = Contact.ACTIVE))
                } else {
                    vault.upsertContact(existing.copy(ak = b64.encodeToString(ak)))
                }
            }
        }
    }

    private fun storeReceived(item: InboxItem, recu: SealedContent, from: String) {
        val c = if (recu.kind == SealedContent.TEXT) recu.copy(text = recu.text?.take(com.spiritua.tessera.security.InputRules.MESSAGE_MAX)) else recu
        val kind = when (c.kind) {
            SealedContent.IMAGE -> Kind.IMAGE
            SealedContent.VOICE -> Kind.VOICE
            SealedContent.FILE -> Kind.FILE
            SealedContent.VIDEO -> Kind.VIDEO
            else -> Kind.TEXT
        }
        // Identifiant local = identifiant du document dans MA boîte (unique ; jamais celui choisi par l'expéditeur).
        val id = item.id
        val modif = modifications.enAttente(from, deMoi = false, id, item.sentAt, c)
        val payload = if (kind == Kind.TEXT) (modif?.texte ?: c.text ?: "").toByteArray() else messages.encodeContent(messages.pieceJointe(c) ?: return)
        val media = try {
            SealedMedia.seal(payload, id)
        } finally {
            payload.fill(0)
        }
        vault.addMessage(
            ChatMessage(
                id = id, linkId = from, fromMe = false, kind = kind, mode = ReadMode.fromKey(c.mode),
                sentAt = item.sentAt, expiry = vault.newExpiry(item.sentAt),
                media = media, serverId = item.id,
                remote = kind != Kind.TEXT, fileName = c.name?.let { com.spiritua.tessera.security.InputRules.fileName(it) }, mime = c.mime?.take(80), size = c.size,
                reponseA = c.re?.takeIf { REPONSE.matches(it) },
                franking = when {
                    modif != null -> modif.franking
                    kind == Kind.TEXT -> frankingTag(from, c, ByteArray(0), kind)
                    else -> frankingTagMedia(c)
                },
                forme = TexteForme.de(c), revision = modif?.rev ?: 0,
            ),
        )
    }

    // ================================================================== Envoi

    /** Engagement d'expéditeur (AUD-10) : le destinataire pourra prouver aux modérateurs que J'AI écrit ce contenu. */
    private fun frank(to: String, content: SealedContent, mediaSha256: ByteArray?): SealedContent = runCatching {
        val digest = Franking.digest(content.kind, if (mediaSha256 == null) content.text else null, mediaSha256)
        val (fk, sig) = Franking.create(me(), to, content.id, content.sentAt, digest) { crypto.sign(it) }
        content.copy(fk = b64.encodeToString(fk), fs = b64.encodeToString(sig))
    }.getOrDefault(content)

    /** Engagement reçu : vérifié avec la clé épinglée de l'expéditeur, gardé seulement s'il est valide. */
    private fun frankingTag(from: String, c: SealedContent, payload: ByteArray, kind: Kind): String? = runCatching {
        val fkS = c.fk ?: return null
        val fsS = c.fs ?: return null
        val fk = b64d.decode(fkS)
        val sig = b64d.decode(fsS)
        val ik = b64d.decode(vault.contact(from)?.ik ?: return null)
        val digest = if (kind == Kind.TEXT) Franking.digest(c.kind, c.text ?: "", null) else return null // pièce jointe : vérifiée au signalement
        if (!Franking.verify(from, me(), c.id, c.sentAt, digest, fk, sig, ik) { k, m, s -> crypto.verify(k, m, s) }) return null
        frankJson.encodeToString(Franking.Tag.serializer(), Franking.Tag(c.id, c.sentAt, fkS, fsS))
    }.getOrNull()

    private fun frankingTagMedia(c: SealedContent): String? {
        val fk = c.fk ?: return null
        val fs = c.fs ?: return null
        if (fk.length > 64 || fs.length > 128 || c.id.length > 64) return null
        return frankJson.encodeToString(Franking.Tag.serializer(), Franking.Tag(c.id, c.sentAt, fk, fs))
    }

    private val frankJson = kotlinx.serialization.json.Json { encodeDefaults = true }

    /** Vérifie que la clé publiée est toujours celle épinglée ; sinon alerte et blocage de l'envoi. */
    suspend fun checkIdentity(uid: String): Boolean {
        val c = vault.contact(uid) ?: return false
        val published = transport.fetchIdentityKey(uid) ?: return !c.keyChanged // hors ligne : on garde l'état connu
        val same = MessageDigest.isEqual(published, b64d.decode(c.ik))
        if (!same && !c.keyChanged) vault.updateContact(uid) { it.copy(keyChanged = true, verified = false) }
        return same && !c.keyChanged
    }

    private suspend fun ready(uid: String): Pair<Contact, ByteArray> {
        val c = vault.contact(uid) ?: throw IllegalStateException(Tr.s(R.string.contact_inconnu))
        if (c.blocked) throw IllegalStateException(Tr.s(R.string.contact_bloque_2))
        if (c.status != Contact.ACTIVE) throw IllegalStateException(Tr.s(R.string.contact_pas_encore_accepte))
        val ak = c.ak?.let { b64d.decode(it) } ?: throw IllegalStateException(Tr.s(R.string.cle_acces_inconnue))
        if (!checkIdentity(uid)) throw IdentityMismatchException()
        return c to ak
    }

    private val animalMutex = kotlinx.coroutines.sync.Mutex()

    /**
     * Envoie mon image de profil, scellée, aux contacts qui ne l'ont pas encore (nouveau choix ou nouveau contact).
     * Un échec est sans conséquence : la prochaine ouverture de l'appli réessaie.
     */
    suspend fun partagerAnimal(code: String) = animalMutex.withLock {
        if (code.isNotEmpty() && !CODE_ANIMAL.matches(code)) return@withLock
        for (c in vault.contacts.value.filter { it.status == Contact.ACTIVE && !it.blocked && !it.keyChanged && it.ak != null }) {
            if (!animalAEnvoyer(c, code)) continue
            runCatching {
                val (pret, ak) = ready(c.uid)
                val content = SealedContent(Ids.random(), SealedContent.ANIMAL, text = code, sentAt = System.currentTimeMillis(), reason = if (c.animalDemande < DEMANDE_ANIMAL) ANIMAL_AUSSI else null)
                messages.sendContent(c.uid, ak, content, b64d.decode(pret.ik)).getOrThrow()
                vault.updateContact(c.uid) { it.copy(animalEnvoye = code, animalDemande = DEMANDE_ANIMAL) }
            }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
        }
    }

    suspend fun sendText(uid: String, text: String, mode: ReadMode, reponseA: String? = null): Result<Unit> = envoyerTexte(uid, text, mode, reponseA)

    /** Autocollant du catalogue : seul son code part, scellé, jamais une image. */
    suspend fun envoyerAutocollant(uid: String, code: String, reponseA: String? = null): Result<Unit> = runCatching {
        require(Autocollants.connu(code)) { Tr.s(R.string.autocollant_inconnu) }
        envoyerTexte(uid, TexteForme.autocollant(code), ReadMode.MURMURE, reponseA, stk = code).getOrThrow()
    }

    /** Position mesurée une fois (position/Localisation) et envoyée une fois. Conversations à deux seulement. */
    suspend fun envoyerPosition(uid: String, position: com.spiritua.tessera.position.Position, mode: ReadMode): Result<Unit> =
        envoyerTexte(uid, TexteForme.position(position), mode, null, pos = position.geo())

    /** Texte, autocollant ou position d'un message (après déverrouillage), toujours dans sa version actuelle. */
    suspend fun lire(messageId: String): Result<ContenuTexte> = runCatching {
        val m = vault.message(messageId)?.takeIf { it.kind == Kind.TEXT } ?: throw IllegalStateException(Tr.s(R.string.message_introuvable))
        val plain = openPayload(m).getOrThrow()
        try { TexteForme.lire(m.forme, plain.toString(Charsets.UTF_8)) } finally { plain.fill(0) }
    }

    private suspend fun envoyerTexte(uid: String, text: String, mode: ReadMode, reponseA: String?, stk: String? = null, pos: String? = null): Result<Unit> = runCatching {
        require(text.isNotBlank() && text.length <= com.spiritua.tessera.security.InputRules.MESSAGE_MAX) { Tr.s(R.string.message_vide_ou_trop_long) }
        val (c, ak) = ready(uid)
        val content = frank(uid, SealedContent(Ids.random(), SealedContent.TEXT, text = text, mode = mode.name, sentAt = System.currentTimeMillis(), re = reponseA, stk = stk, pos = pos), null)
        val sent = messages.sendContent(uid, ak, avecFrappe(uid, content), b64d.decode(c.ik)).getOrThrow()
        val bytes = text.toByteArray()
        val media = try {
            SealedMedia.seal(bytes, content.id)
        } finally {
            bytes.fill(0)
        }
        vault.addMessage(
            ChatMessage(
                id = content.id, linkId = uid, fromMe = true, kind = Kind.TEXT, mode = mode,
                sentAt = content.sentAt, expiry = vault.newExpiry(content.sentAt), media = media,
                serverId = sent.messageId, retractSecret = sent.retractSecret, reponseA = reponseA, forme = TexteForme.de(content),
            ),
        )
    }

    private fun avecFrappe(uid: String, c: SealedContent): SealedContent = frappe?.joindre(uid, c) ?: c

    /** Mon message peut-il être modifié maintenant ? (texte ordinaire, non retiré, 5 min, 5 fois au plus) */
    fun modifiable(m: ChatMessage, now: Long = System.currentTimeMillis()): Boolean =
        m.fromMe && m.kind == Kind.TEXT && m.forme == com.spiritua.tessera.data.Forme.TEXTE && m.media != null && m.serverId != null &&
            !m.retracted && m.retractState != Retract.PENDING &&
            ModificationRule.senderCheck(m.sentAt, now, m.revision) == ModificationRule.Verdict.ALLOWED

    /**
     * Remplace le texte d'un de mes messages chez les deux (une unité de quota). Déjà lu : permis, et signalé
     * ([ChatMessage.modifieApresLecture]). L'ancien texte est effacé ici ; chez l'autre aussi, sauf s'il l'avait lu : son
     * téléphone le garde alors scellé jusqu'à l'effacement du message, pour un signalement ([ChatMessage.versionsLues]).
     */
    suspend fun modifier(messageId: String, texte: String): Result<Unit> = runCatching {
        require(texte.isNotBlank() && texte.length <= com.spiritua.tessera.security.InputRules.MESSAGE_MAX) { Tr.s(R.string.message_vide_ou_trop_long) }
        modifMutex.withLock {
            val debut = System.currentTimeMillis()
            val m = vault.message(messageId) ?: throw IllegalStateException(Tr.s(R.string.message_introuvable))
            check(modifiable(m, debut)) { Tr.s(R.string.modification_impossible) }
            val actuel = openPayload(m).getOrThrow()
            val inchange = try { actuel.toString(Charsets.UTF_8) == texte } finally { actuel.fill(0) }
            if (inchange) return@withLock
            val sid = m.serverId!!
            val (c, ak) = ready(m.linkId)
            // Engagement calculé comme pour un texte : un signalement porte sur la version affichée.
            val content = frank(m.linkId, SealedContent(Ids.random(), SealedContent.TEXT, text = texte, sentAt = debut), null)
                .copy(kind = SealedContent.EDIT, re = sid, rev = m.revision + 1)
            withContext(NonCancellable) {
                messages.sendContent(m.linkId, ak, content, b64d.decode(c.ik)).getOrThrow()
                // Envoi trop lent : l'autre téléphone le refusera, l'original reste des deux côtés.
                check(System.currentTimeMillis() - m.sentAt <= ModificationRule.WINDOW_MS + ModificationRule.TRANSIT_MS) { Tr.s(R.string.modification_impossible) }
                vault.remplacerTexte(m.id, content.rev, texte)
                runCatching { messages.devices?.editCopies(sid, content.copy(to = m.linkId)) }
            }
        }
    }

    /** Réaction à un message ([code] null : la retirer). Visible aussitôt ici, annulée si l'envoi échoue. */
    suspend fun reagir(messageId: String, code: String?): Result<Unit> = runCatching {
        val m = vault.message(messageId) ?: throw IllegalStateException(Tr.s(R.string.message_introuvable))
        val sid = m.serverId ?: throw IllegalStateException(Tr.s(R.string.message_non_envoye))
        require(!m.retracted && (code == null || CODE_EMOJI.matches(code)))
        val avant = m.maReaction
        vault.updateMessage(m.id) { it.copy(maReaction = code) }
        try {
            val (c, ak) = ready(m.linkId)
            val content = SealedContent(Ids.random(), SealedContent.REACTION, text = code.orEmpty(), sentAt = System.currentTimeMillis(), re = sid)
            messages.sendContent(m.linkId, ak, content, b64d.decode(c.ik)).getOrThrow()
        } catch (e: Throwable) {
            vault.updateMessage(m.id) { it.copy(maReaction = avant) }
            throw e
        }
    }

    /** Signal d'appel (offre, réponse, fin) scellé dans la boîte du contact : 1 unité de quota. */
    suspend fun sendCallSignal(uid: String, content: SealedContent): Result<Unit> = runCatching {
        require(content.kind == SealedContent.CALL)
        val (c, ak) = ready(uid)
        messages.sendContent(uid, ak, content, b64d.decode(c.ik)).getOrThrow()
    }

    /**
     * Photo, vocal ou fichier : chiffrement AES-256-GCM (clé par message), morceaux de 256 Kio,
     * clé et identifiant du blob transmis dans le message scellé. [onProgress] : (morceaux, total), -1 = pause quota.
     */
    suspend fun sendMedia(
        uid: String,
        kind: Kind,
        bytes: ByteArray,
        mime: String?,
        name: String?,
        mode: ReadMode,
        reponseA: String? = null,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
    ): Result<Unit> = runCatching {
        require(kind != Kind.TEXT)
        require(bytes.size <= MAX_MEDIA_BYTES) { Tr.s(R.string.fichier_trop_gros_16_mio) }
        val (c, ak) = ready(uid)
        val k = when (kind) {
            Kind.IMAGE -> SealedContent.IMAGE
            Kind.VOICE -> SealedContent.VOICE
            else -> SealedContent.FILE
        }
        var content = SealedContent(Ids.random(), k, mime = mime, mode = mode.name, sentAt = System.currentTimeMillis(), name = name?.take(120), re = reponseA)
        content = messages.attachMedia(content, bytes, listOf(uid), onProgress)
        content = frank(uid, content, Franking.sha256(bytes))
        val sent = messages.sendContent(uid, ak, avecFrappe(uid, content), b64d.decode(c.ik)).getOrThrow()
        val descriptor = messages.encodeContent(content)
        val media = try {
            SealedMedia.seal(descriptor, content.id)
        } finally {
            descriptor.fill(0)
        }
        vault.addMessage(
            ChatMessage(
                id = content.id, linkId = uid, fromMe = true, kind = kind, mode = mode,
                sentAt = content.sentAt, expiry = vault.newExpiry(content.sentAt), media = media,
                serverId = sent.messageId, retractSecret = sent.retractSecret, remote = true, reponseA = reponseA,
                fileName = content.name, mime = mime, size = bytes.size.toLong(),
            ),
        )
    }

    /**
     * Vidéo scellée : [video] est un fichier temporaire privé déjà transcodé (effacé par l'appelant),
     * chiffré par segments, déposé en morceaux ; durée et dimensions voyagent dans le contenu scellé.
     */
    suspend fun sendVideo(
        uid: String,
        video: com.spiritua.tessera.media.VideoPrep.Prepared,
        mode: ReadMode,
        reponseA: String? = null,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
    ): Result<Unit> = runCatching {
        val (c, ak) = ready(uid)
        var content = SealedContent(
            Ids.random(), SealedContent.VIDEO, mime = "video/mp4", mode = mode.name, sentAt = System.currentTimeMillis(),
            durationMs = video.meta.durationMs, width = video.meta.displayWidth, height = video.meta.displayHeight, re = reponseA,
        )
        content = messages.attachVideo(content, video.file, listOf(uid), onProgress)
        val sent = messages.sendContent(uid, ak, avecFrappe(uid, content), b64d.decode(c.ik)).getOrThrow()
        val descriptor = messages.encodeContent(content)
        val media = try {
            SealedMedia.seal(descriptor, content.id)
        } finally {
            descriptor.fill(0)
        }
        vault.addMessage(
            ChatMessage(
                id = content.id, linkId = uid, fromMe = true, kind = Kind.VIDEO, mode = mode,
                sentAt = content.sentAt, expiry = vault.newExpiry(content.sentAt), media = media,
                serverId = sent.messageId, retractSecret = sent.retractSecret, remote = true, reponseA = reponseA,
                mime = "video/mp4", size = content.size,
            ),
        )
    }

    /** Vidéo reçue : descripteur déchiffré localement, chiffré téléchargé, lecture à la volée. */
    suspend fun openVideo(m: ChatMessage): Result<com.spiritua.tessera.media.SealedVideo> = runCatching {
        val media = m.media ?: throw IllegalStateException(Tr.s(R.string.message_efface))
        require(m.kind == Kind.VIDEO && m.remote)
        val plain = media.open()
        val content = try {
            messages.decodeContent(plain)
        } finally {
            plain.fill(0)
        }
        messages.fetchVideo(content).getOrThrow()
    }

    /** Contenu clair à afficher (après biométrie) : texte, ou pièce jointe téléchargée et déchiffrée. */
    suspend fun openPayload(m: ChatMessage): Result<ByteArray> = runCatching {
        // Un écran peut tenir un message modifié entre-temps : toujours la version actuelle.
        val media = (vault.message(m.id) ?: m).media ?: throw IllegalStateException(Tr.s(R.string.message_efface))
        val plain = try {
            media.open()
        } catch (e: java.security.GeneralSecurityException) {
            // Modifié pendant l'ouverture : l'ancienne clé vient d'être détruite, on ouvre la version actuelle.
            vault.message(m.id)?.media?.takeIf { it !== media }?.open() ?: throw e
        }
        if (!m.remote) return@runCatching plain
        val content = try {
            messages.decodeContent(plain)
        } finally {
            plain.fill(0)
        }
        messages.fetchMedia(content).getOrThrow()
    }

    // ================================================================== « Lu », retrait

    /** Ouverture locale ; publiée au serveur seulement si mon statut « lu » est visible. */
    suspend fun markOpened(m: ChatMessage) {
        vault.markOpened(m.id)
        val sid = m.serverId ?: return
        if (RetractionRule.mayPublishOpened(account.state.value.readStatusVisible)) {
            transport.markOpened(sid)
        }
    }

    /** Demande de retrait (5 min, non ouvert, « lu » visible des deux côtés : vérifié par le serveur). */
    suspend fun retract(messageId: String): Result<Unit> = modifMutex.withLock { retirer(messageId) }

    private suspend fun retirer(messageId: String): Result<Unit> = runCatching {
        val m = vault.message(messageId) ?: throw IllegalStateException(Tr.s(R.string.message_introuvable))
        require(m.fromMe) { Tr.s(R.string.seuls_messages_peuvent_etre_retires) }
        val verdict = RetractionRule.senderCheck(m.sentAt, System.currentTimeMillis(), !account.state.value.readStatusVisible)
        when (verdict) {
            RetractionRule.Verdict.ALLOWED -> Unit
            RetractionRule.Verdict.READ_STATUS_HIDDEN -> throw IllegalStateException(Tr.s(R.string.retrait_impossible_statut_lu_est_2))
            else -> throw IllegalStateException(Tr.s(R.string.retrait_impossible_plus_5_minutes))
        }
        val sid = m.serverId ?: throw IllegalStateException(Tr.s(R.string.message_non_envoye))
        val secret = m.retractSecret ?: throw IllegalStateException(Tr.s(R.string.secret_retrait_absent))
        transport.requestRetraction(m.linkId, sid, secret).getOrElse {
            throw IllegalStateException(Tr.s(R.string.retrait_refuse_par_serveur_deja))
        }
        runCatching { messages.devices?.retractCopies(sid, secret) } // copies des appareils liés
        // Une modification encore en route n'est pas retirée à part : si le retrait est refusé (déjà ouvert), l'autre
        // doit la recevoir ; s'il est accepté, son téléphone l'écarte (Modifications.recevoir).
        vault.updateMessage(messageId) { it.copy(retractState = Retract.PENDING) }
    }

    /** Côté destinataire : le téléphone décide et signe (x = retiré partout, n = déjà ouvert). */
    private suspend fun answerRetraction(item: InboxItem) {
        val local = vault.messageByServerId(item.id)
        val accepted = local == null || !local.opened
        if (accepted && local != null) vault.retract(local.id)
        if (accepted) vault.oublierModifs(item.id)
        vault.markProcessed(item.id)
        val sig = crypto.sign(retractAck(item.id, accepted))
        transport.answerRetraction(item.id, accepted, sig)
    }

    /**
     * Suit en direct mes messages envoyés à [uid] (ouvert, retrait accepté ou refusé, signature vérifiée).
     * Suspend tant que l'écran de conversation est affiché.
     */
    suspend fun trackSent(uid: String) {
        val contact = vault.contact(uid) ?: return
        val ik = b64d.decode(contact.ik)
        val now = System.currentTimeMillis()
        val tracked = vault.conversation(uid).filter {
            it.fromMe && it.serverId != null && !it.retracted && it.retractState != Retract.REFUSED &&
                !Expiry.isExpired(it.sentAt, now) && (!it.openedByPeer || it.retractState == Retract.PENDING)
        }
        coroutineScope {
            for (m in tracked) {
                val sid = m.serverId ?: continue
                launch {
                    transport.watchSent(uid, sid).collect { st ->
                        if (st == null) return@collect
                        when (st.state) {
                            Schema.State.OPENED -> vault.updateMessage(m.id) { it.copy(openedByPeer = true) }
                            Schema.State.RETRACTED, Schema.State.RETRACT_REFUSED -> {
                                val accepted = st.state == Schema.State.RETRACTED
                                val ack = st.ack
                                if (ack != null && crypto.verify(ik, retractAck(sid, accepted), ack)) {
                                    if (accepted) {
                                        vault.retract(m.id)
                                    } else {
                                        vault.updateMessage(m.id) { it.copy(retractState = Retract.REFUSED, openedByPeer = true) }
                                    }
                                }
                            }
                            else -> Unit
                        }
                    }
                }
            }
        }
    }

    private fun retractAck(serverId: String, accepted: Boolean): ByteArray =
        "tessera/retrait/v1|$serverId|${if (accepted) "x" else "n"}".toByteArray()

    // ================================================================== Vérification, clé changée, blocage

    fun safetyNumber(uid: String): String? {
        val c = vault.contact(uid) ?: return null
        return runCatching { crypto.safetyNumber(me(), uid, b64d.decode(c.ik)) }.getOrNull()
    }

    /** Numéros comparés de vive voix (ou à distance par un canal sûr) : sceau « vérifié ». */
    fun markVerified(uid: String) {
        vault.updateContact(uid) { if (it.keyChanged) it else it.copy(verified = true) }
    }

    /** L'utilisateur prend acte du changement de clé : nouvelle clé épinglée, NON vérifiée. */
    suspend fun acceptNewIdentity(uid: String): Result<Int> = runCatching {
        val published = transport.fetchIdentityKey(uid) ?: throw IllegalStateException(Tr.s(R.string.reseau_indisponible))
        crypto.trustPeerIdentity(uid, published)
        vault.updateContact(uid) { it.copy(ik = b64.encodeToString(published), keyChanged = false, verified = false, frappeMoi = null, frappeLui = null, fonctions = 0) }
        // Sortie de quarantaine : seuls les éléments signés par LA clé acceptée sont rejoués, dans l'ordre.
        // Il nous avait redemandé avec cette nouvelle clé (réinstallation) : il attend notre acceptation.
        if (vault.contact(uid)?.status == Contact.ACTIVE && vault.contact(uid)?.ak != null) {
            sendControl(uid, SealedContent.ACCEPT).onFailure { ContactSteps.log("acceptation (nouvelle clé) : échec · ${ContactSteps.journalDetail(it)}") }
        }
        val released = quarantine.release(uid, b64.encodeToString(published))
        inboxMutex.withLock {
            for (e in released) {
                val c = runCatching { messages.decodeContent(b64d.decode(e.content)) }.getOrNull() ?: continue
                val item = InboxItem(e.id, ByteArray(0), e.sentAt, Schema.State.SEALED)
                runCatching { dispatch(item, uid, c, published, vault.contact(uid), replay = true) }
            }
        }
        released.size
    }

    /** Messages retenus pour [uid] (clé changée, non acceptée). */
    fun quarantined(uid: String): Int = runCatching { quarantine.count(uid) }.getOrDefault(0)

    /**
     * Bloquer : nouvelle clé d'accès pour MA boîte, remise (scellée) à tous les autres contacts.
     * Le contact bloqué ne peut plus rien déposer ; ses demandes et messages sont ignorés.
     */
    suspend fun block(uid: String): Result<Int> = runCatching {
        // Fleurs communes de nouveau privées tant qu'un message peut encore passer entre nous.
        runCatching { avantBlocage?.invoke(uid) }
        vault.updateContact(uid) { it.copy(blocked = true, frappeMoi = null, frappeLui = null) }
        runCatching { quarantine.drop(uid) }
        rotateAccessKey().getOrThrow()
        var told = 0
        for (c in vault.contacts.value) {
            if (c.uid == uid || c.blocked || c.status != Contact.ACTIVE || c.ak == null) continue
            if (sendControl(c.uid, SealedContent.ACCESS_KEY).isSuccess) told++
        }
        told
    }

    /** Vérification XEdDSA (signalement : engagements d'expéditeur). */
    fun verifySignature(identityKey: ByteArray, message: ByteArray, signature: ByteArray): Boolean =
        runCatching { crypto.verify(identityKey, message, signature) }.getOrDefault(false)

    fun displayName(uid: String): String = vault.contact(uid)?.handle?.let { "@$it" } ?: Tr.s(R.string.contact)

    companion object {
        const val ACCESS_KEY = "accessKey"
        private val CODE_EMOJI = Regex("^[a-z0-9_~-]{1,48}$")
        private const val ANIMAL_AUSSI = "aussi"
        private const val DEMANDE_ANIMAL = 1

        /** Vrai si ce contact n'a pas encore mon image [code], ou n'a jamais été invité à m'envoyer la sienne. */
        fun animalAEnvoyer(c: Contact, code: String): Boolean = c.animalEnvoye.orEmpty() != code || c.animalDemande < DEMANDE_ANIMAL
        private val CODE_ANIMAL = Regex("[a-z]{2,20}-[a-z]{2,12}")
        private val REPONSE = Regex("^[A-Za-z0-9_-]{8,64}$")
        /** Empreintes des derniers jetons de QR émis (32 o chacune, [QR_ISSUED_MAX] au plus). */
        private const val QR_ISSUED = "qr.issued"
        private const val QR_ISSUED_MAX = 16
        /** Clé d'accès des QR version 1 retirée (une fois). */
        private const val QR_V2_MIGRATED = "qr.v2"
        /** 64 morceaux de 256 Kio, moins l'en-tête de longueur (4 o) et l'étiquette GCM (16 o). */
        const val MAX_MEDIA_BYTES = Schema.CHUNK_SIZE * Schema.MAX_CHUNKS - 4 - 16
    }
}
