package com.spiritua.tessera.devices

import com.spiritua.tessera.R
import com.spiritua.tessera.i18n.Tr
import android.os.Build
import com.spiritua.tessera.crypto.CryptoEngine
import com.spiritua.tessera.data.ChatMessage
import com.spiritua.tessera.data.Contact
import com.spiritua.tessera.data.Forme
import com.spiritua.tessera.data.Kind
import com.spiritua.tessera.data.SealedMedia
import com.spiritua.tessera.data.VaultRepository
import com.spiritua.tessera.domain.ReadMode
import com.spiritua.tessera.domain.sha256
import com.spiritua.tessera.messaging.DeviceHooks
import com.spiritua.tessera.messaging.Fonctions
import com.spiritua.tessera.messaging.IdentityMismatchException
import com.spiritua.tessera.messaging.MessageService
import com.spiritua.tessera.messaging.Messenger
import com.spiritua.tessera.messaging.Modifications
import com.spiritua.tessera.messaging.TexteForme
import com.spiritua.tessera.messaging.SealedContent
import com.spiritua.tessera.messaging.UnverifiableException
import com.spiritua.tessera.security.AccountStore
import com.spiritua.tessera.security.EncryptedFileStore
import com.spiritua.tessera.transport.EnvelopeCodec
import com.spiritua.tessera.transport.Ids
import com.spiritua.tessera.transport.InboxItem
import com.spiritua.tessera.transport.Transport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import org.signal.libsignal.protocol.ecc.ECKeyPair
import org.signal.libsignal.protocol.ecc.ECPrivateKey
import org.signal.libsignal.protocol.ecc.ECPublicKey
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/**
 * Appareils liés (tablette, 2e téléphone) — docs/SECURITE.md § 13.
 *
 *  - Chaque appareil a SA propre identité libsignal (identifiant 1 = principal, 2 à 5 = liés) ;
 *    la clé du compte reste celle de l'appareil principal (numéros de sécurité inchangés).
 *  - La liste des appareils liés est publiée dans devs/{uid}, SIGNÉE par l'appareil principal ;
 *    chaque expéditeur la vérifie avec la clé épinglée du contact avant de chiffrer pour ces appareils.
 *    Liste non signée, signature fausse, ancienne version : refusée (appareil fantôme).
 *  - Un message est chiffré séparément pour chaque appareil (session Signal par appareil), déposé
 *    dans la boîte de l'appareil (dmail/{uid}/d{n}) ; une copie va aussi à MES autres appareils.
 *  - Aucun historique n'est transféré à la liaison ; les contacts sont synchronisés par le principal.
 */
class DeviceManager(
    private val crypto: CryptoEngine,
    private val transport: Transport,
    private val dt: DeviceTransport,
    val store: DeviceStore,
    private val vault: VaultRepository,
    private val account: AccountStore,
    private val mailboxKeys: EncryptedFileStore,
    private val notify: (String) -> Unit,
) : DeviceHooks {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val b64 = Base64.getEncoder()
    private val b64d = Base64.getDecoder()
    private val mutex = Mutex()
    private val cache = ConcurrentHashMap<String, Pair<Long, Map<Int, ByteArray>>>()
    private val forcedAt = ConcurrentHashMap<String, Long>()
    @Volatile private var hpkeOverhead = -1

    private val _revoked = MutableStateFlow(false)
    /** Vrai si CET appareil lié a été retiré de la liste signée : il doit s'effacer. */
    val revoked: StateFlow<Boolean> = _revoked.asStateFlow()

    val available: Boolean get() = dt.available
    private fun me(): String = account.state.value.uid
    fun myDevice(): Int = store.deviceId()
    val isLinked: Boolean get() = store.role.value == DeviceRole.LINKED
    val isPrimary: Boolean get() = store.role.value == DeviceRole.PRIMARY || store.role.value == DeviceRole.UNSET
    private fun eq(a: ByteArray?, b: ByteArray?) = a != null && b != null && MessageDigest.isEqual(a, b)
    private fun myAccessKey(): ByteArray? = mailboxKeys.get(Messenger.ACCESS_KEY)

    /** Clé d'identité du COMPTE [uid] : la mienne (principal) ou celle épinglée pour un contact. */
    private fun accountIdentity(uid: String): ByteArray? = when {
        uid == me() && isLinked -> store.accountIdentity?.let { runCatching { b64d.decode(it) }.getOrNull() }
        uid == me() -> runCatching { crypto.publicBundle().identityKey }.getOrNull()
        else -> vault.contact(uid)?.ik?.let { runCatching { b64d.decode(it) }.getOrNull() }
    }

    // ================================================================== Listes signées

    /**
     * Appareils liés de [uid] d'après sa liste signée (vérifiée). Liste absente : aucun.
     * Liste refusée (signature, retour arrière) : alerte, et on garde la dernière liste valide connue.
     * @throws UnverifiableException si le serveur est injoignable.
     */
    suspend fun verifiedDevices(uid: String, force: Boolean = false): Map<Int, ByteArray> {
        val now = System.currentTimeMillis()
        if (!force) cache[uid]?.let { (t, m) -> if (now - t < CACHE_MS) return m }
        if (!dt.available) return emptyMap()
        val aik = accountIdentity(uid) ?: return emptyMap()
        val remote = dt.fetchList(uid).getOrElse { throw UnverifiableException(Tr.s(R.string.liste_appareils_indisponible)) }
        val own = uid == me()
        val known = if (own) store.ownKnown() else store.known(uid)
        val result: Map<Int, ByteArray> = if (remote == null) {
            emptyMap()
        } else {
            when (val v = DeviceList.verify(uid, remote.list, remote.signature, remote.version, aik, known?.v ?: 0, crypto::verify)) {
                is DeviceList.Verdict.Valid -> {
                    record(uid, v, known, own)
                    v.devices
                }
                is DeviceList.Verdict.Rollback -> {
                    refused(uid, own, Tr.s(R.string.ancienne_liste_appareils_ete_rejouee))
                    decode(known)
                }
                else -> {
                    refused(uid, own, Tr.s(R.string.liste_appareils_sans_signature_valide))
                    decode(known)
                }
            }
        }
        cache[uid] = now to result
        return result
    }

    private fun decode(k: KnownList?): Map<Int, ByteArray> =
        k?.devices?.mapNotNull { (i, s) -> runCatching { i to b64d.decode(s) }.getOrNull() }?.toMap() ?: emptyMap()

    private fun name(uid: String) = vault.contact(uid)?.handle?.let { "@$it" } ?: Tr.s(R.string.contact_2)

    private fun record(uid: String, v: DeviceList.Verdict.Valid, known: KnownList?, own: Boolean) {
        val enc = v.devices.mapValues { b64.encodeToString(it.value) }
        if (known != null && v.body.v <= known.v && enc == known.devices) return
        val added = enc.filter { (i, k) -> known?.devices?.get(i) != k }.keys
        if (known != null && added.isNotEmpty()) {
            val text = if (own) Tr.s(R.string.nouvel_appareil_ete_lie_compte, added.joinToString())
            else Tr.s(R.string.lie_nouvel_appareil_messages_lui, name(uid))
            store.addAlert(text, danger = false)
            if (own) notify(text)
        }
        store.saveKnown(uid, KnownList(v.body.v, enc, System.currentTimeMillis()), own)
    }

    private fun refused(uid: String, own: Boolean, why: String) {
        val text = if (own) Tr.s(R.string.compte_ignoree_si_ce_est, why)
        else Tr.s(R.string.ignoree_messages_ne_vont_ses, name(uid), why)
        store.addAlert(text, danger = true)
        if (own) notify(text)
    }

    // ================================================================== DeviceHooks (MessageService)

    override fun cleDuCompte(): ByteArray? = if (isLinked) accountIdentity(me()) else null

    override suspend fun deviceIdentity(uid: String, deviceId: Int): ByteArray? {
        var devices = verifiedDevices(uid)
        if (deviceId !in devices) {
            // Appareil tout juste lié : on relit la liste (au plus toutes les 30 s par compte).
            val now = System.currentTimeMillis()
            if (now - (forcedAt[uid] ?: 0L) > 30_000L) {
                forcedAt[uid] = now
                devices = verifiedDevices(uid, force = true)
            }
        }
        if (uid == me() && deviceId == myDevice()) return null
        return devices[deviceId]
    }

    override suspend fun afterSend(toUid: String, accessKey: ByteArray, content: SealedContent, retractHash: ByteArray, primaryMid: String) {
        if (!dt.available || content.kind !in SealedContent.MESSAGE_KINDS || content.to != null) return
        val copies = ArrayList<CopyRef>()
        // 1) Ses appareils liés (liste signée vérifiée avec SA clé épinglée).
        if (toUid != me()) {
            val theirs = runCatching { verifiedDevices(toUid) }.getOrDefault(emptyMap())
            for ((d, ik) in theirs) runCatching { sendCopy(toUid, d, ik, accessKey, content, retractHash) }.onSuccess { copies += it }
        }
        // 2) Mes autres appareils : copie de ce que J'AI envoyé (champ « to »).
        val myAk = myAccessKey()
        if (myAk != null) {
            val targets = runCatching { verifiedDevices(me()) }.getOrDefault(emptyMap()).filterKeys { it != myDevice() }.toMutableMap()
            if (isLinked) accountIdentity(me())?.let { targets[DeviceList.PRIMARY_ID] = it }
            val copy = content.copy(to = toUid)
            for ((d, ik) in targets) runCatching { sendCopy(me(), d, ik, myAk, copy, retractHash) }.onSuccess { copies += it }
        }
        store.addCopies(primaryMid, copies)
    }

    override suspend fun retractCopies(primaryMid: String, retractSecret: ByteArray) {
        for (c in store.copies(primaryMid)) {
            runCatching {
                if (c.box == BOX_PRIMARY) transport.requestRetraction(c.uid, c.mid, retractSecret).getOrThrow()
                else dt.retractCopy(c.uid, c.box, c.mid, retractSecret).getOrThrow()
            }
        }
    }

    override suspend fun editCopies(primaryMid: String, content: SealedContent) {
        if (!dt.available) return
        for (c in store.copies(primaryMid)) {
            runCatching {
                val d = if (c.box == BOX_PRIMARY) DeviceList.PRIMARY_ID else c.box.removePrefix("d").toInt()
                val own = c.uid == me()
                val ik = if (d == DeviceList.PRIMARY_ID) accountIdentity(c.uid) else verifiedDevices(c.uid)[d]
                val ak = if (own) myAccessKey() else vault.contact(c.uid)?.ak?.let { b64d.decode(it) }
                // Chaque copie a son propre identifiant : c'est elle que la modification désigne.
                val copy = content.copy(re = c.mid, to = if (own) content.to else null)
                if (ik != null && ak != null) sendCopy(c.uid, d, ik, ak, copy, sha256(Ids.secret32()))
            }
        }
    }

    override suspend fun onOwnDeviceMessage(item: InboxItem, opened: MessageService.Opened): Boolean {
        val c = opened.content
        return when {
            c.kind == SealedContent.SYNC -> {
                // Seul l'appareil principal fait autorité sur les contacts.
                if (isLinked && opened.senderDevice == DeviceList.PRIMARY_ID) {
                    c.text?.let { t -> runCatching { applySync(json.decodeFromString(SyncPayload.serializer(), t)) } }
                }
                true
            }
            c.kind == SealedContent.EDIT && c.to != null -> {
                Modifications(vault).recevoir(c.to, deMoi = true, c, item.sentAt, franking = null)
                true
            }
            c.kind in SealedContent.MESSAGE_KINDS && c.to != null -> {
                storeOwnCopy(item, c, c.to)
                false // gardé : un retrait de l'original s'applique aussi à cette copie
            }
            else -> true
        }
    }

    private fun storeOwnCopy(item: InboxItem, c: SealedContent, to: String) {
        val kind = when (c.kind) {
            SealedContent.IMAGE -> Kind.IMAGE
            SealedContent.VOICE -> Kind.VOICE
            SealedContent.FILE -> Kind.FILE
            SealedContent.VIDEO -> Kind.VIDEO
            else -> Kind.TEXT
        }
        val modif = Modifications(vault).enAttente(to, deMoi = true, item.id, item.sentAt, c)
        val payload = if (kind == Kind.TEXT) (modif?.texte ?: c.text ?: "").toByteArray() else json.encodeToString(SealedContent.serializer(), c).toByteArray()
        val media = try {
            SealedMedia.seal(payload, item.id)
        } finally {
            payload.fill(0)
        }
        vault.addMessage(
            ChatMessage(
                id = item.id, linkId = to, fromMe = true, kind = kind, mode = ReadMode.fromKey(c.mode),
                sentAt = item.sentAt, expiry = vault.newExpiry(item.sentAt), media = media, serverId = item.id,
                remote = kind != Kind.TEXT, fileName = c.name?.take(120), mime = c.mime?.take(80), size = c.size,
                forme = if (kind == Kind.TEXT) TexteForme.de(c) else Forme.TEXTE, revision = modif?.rev ?: 0,
            ),
        )
    }

    // ================================================================== Chiffrement par appareil

    private suspend fun sendCopy(uid: String, d: Int, ik: ByteArray, accessKey: ByteArray, content: SealedContent, retractHash: ByteArray): CopyRef {
        val env = sealFor(uid, d, ik, content)
        val now = System.currentTimeMillis()
        return if (d == DeviceList.PRIMARY_ID) {
            CopyRef(uid, BOX_PRIMARY, transport.send(uid, accessKey, env, retractHash).getOrThrow(), now)
        } else {
            CopyRef(uid, "d$d", dt.sendCopy(uid, "d$d", accessKey, env, retractHash).getOrThrow(), now)
        }
    }

    /** Scelle [content] pour l'appareil [d] de [uid] dont la clé (liste signée) est [ik]. */
    private suspend fun sealFor(uid: String, d: Int, ik: ByteArray, content: SealedContent): ByteArray = withContext(Dispatchers.Default) {
        val known = crypto.deviceIdentity(uid, d)
        if (d != DeviceList.PRIMARY_ID && known != null && !eq(known, ik)) crypto.resetDevice(uid, d) // identifiant réattribué
        if (!crypto.hasSession(uid, d)) {
            val bundle = (if (d == DeviceList.PRIMARY_ID) transport.fetchKeys(uid) else dt.fetchDeviceBundle(uid, d))
                ?: throw IllegalStateException(Tr.s(R.string.cles_appareil_introuvables))
            if (!eq(bundle.identityKey, ik) || bundle.deviceId != d) throw IdentityMismatchException()
            crypto.startSession(uid, bundle)
        }
        val plain = json.encodeToString(SealedContent.serializer(), content.copy(ver = Fonctions.VERSION)).toByteArray()
        val signal = try {
            crypto.encrypt(uid, plain, d)
        } finally {
            plain.fill(0)
        }
        val inner = EnvelopeCodec.encode(EnvelopeCodec.Inner(me(), myDevice(), signal.type, signal.body))
        if (hpkeOverhead < 0) hpkeOverhead = crypto.sealTo(ik, ByteArray(16)).size - 16
        val target = EnvelopeCodec.innerTarget(inner.size, hpkeOverhead)
        require(target > 0) { Tr.s(R.string.message_trop_long) }
        crypto.sealTo(ik, EnvelopeCodec.padExact(inner, target))
    }

    // ================================================================== Synchronisation (principal → liés)

    private fun buildSync(): SyncPayload {
        val st = account.state.value
        val contacts = vault.contacts.value
            .filter { it.status == Contact.ACTIVE }
            .take(MAX_SYNC_CONTACTS)
            .map { SyncContact(it.uid, it.handle, it.ik, it.ak, it.verified, it.blocked, it.muted) }
        return SyncPayload(
            h = st.handle, ak = b64.encodeToString(myAccessKey() ?: ByteArray(0)), c = contacts,
            names = store.names.value.mapKeys { it.key.toString() }, rv = st.readStatusVisible,
        )
    }

    private fun applySync(p: SyncPayload) {
        runCatching { b64d.decode(p.ak) }.getOrNull()?.takeIf { it.size == 32 }?.let { mailboxKeys.put(Messenger.ACCESS_KEY, it) }
        account.update { it.copy(handle = p.h, readStatusVisible = p.rv) }
        store.setNames(p.names.mapNotNull { (k, v) -> k.toIntOrNull()?.let { it to v.take(40) } }.toMap())
        val keep = HashSet<String>()
        for (sc in p.c) {
            val ik = runCatching { b64d.decode(sc.ik) }.getOrNull()?.takeIf { it.size == 33 } ?: continue
            keep += sc.uid
            if (!eq(crypto.peerIdentity(sc.uid), ik)) crypto.trustPeerIdentity(sc.uid, ik)
            val existing = vault.contact(sc.uid)
            vault.upsertContact(
                Contact(
                    uid = sc.uid, handle = sc.handle, ik = sc.ik, ak = sc.ak, status = Contact.ACTIVE,
                    verified = sc.verified, keyChanged = false, muted = sc.muted, blocked = sc.blocked,
                    addedAt = existing?.addedAt ?: System.currentTimeMillis(),
                ),
            )
        }
        vault.contacts.value.filter { it.uid !in keep }.forEach { vault.removeContact(it.uid) }
    }

    /**
     * Appareil principal : renvoie contacts / pseudo / clé d'accès à mes appareils liés si quelque chose
     * a changé depuis le dernier envoi (appelé régulièrement quand l'appli est ouverte).
     */
    suspend fun syncIfChanged() {
        if (!isPrimary || !dt.available || me().isBlank()) return
        val mine = runCatching { verifiedDevices(me()) }.getOrNull() ?: return
        if (mine.isEmpty()) return
        val myAk = myAccessKey() ?: return
        val text = json.encodeToString(SyncPayload.serializer(), buildSync())
        val hash = sha256((text + mine.keys.sorted()).toByteArray()).joinToString("") { "%02x".format(it) }
        if (hash == store.lastSyncHash) return
        var ok = true
        for ((d, ik) in mine) {
            val content = SealedContent(Ids.random(), SealedContent.SYNC, text = text, sentAt = System.currentTimeMillis())
            runCatching { sendCopy(me(), d, ik, myAk, content, sha256(Ids.secret32())) }.onFailure { ok = false }
        }
        if (ok) store.lastSyncHash = hash
    }

    // ================================================================== Ma liste (appareil principal)

    private suspend fun publishOwnList(devices: Map<Int, ByteArray>) {
        val uid = me()
        val remote = dt.fetchList(uid).getOrThrow()
        val previous = remote?.let { DeviceList.parse(it.list) }
        val addedAt = previous?.d?.associate { it.i to it.a } ?: emptyMap()
        // Jamais sous le plancher serveur (liste supprimée puis recréée : v = plancher + 1, audit X13).
        val v = maxOf(remote?.version ?: 0L, dt.versionFloor() ?: 0L) + 1
        val now = System.currentTimeMillis()
        val body = DeviceList.encode(uid, v, now, devices, addedAt)
        val sig = crypto.sign(DeviceList.signedMessage(body))
        dt.putList(body, sig, v, remote == null).getOrThrow()
        store.saveKnown(uid, KnownList(v, devices.mapValues { b64.encodeToString(it.value) }, now), own = true)
        cache.remove(uid)
        store.lastSyncHash = null
    }

    /** Révoque un appareil lié : nouvelle liste signée sans lui, paquet et boîte effacés. */
    suspend fun revoke(id: Int): Result<Unit> = runCatching {
        require(isPrimary) { Tr.s(R.string.seul_appareil_principal_peut_revoquer) }
        mutex.withLock {
            val current = verifiedDevices(me(), force = true)
            publishOwnList(current - id)
            runCatching { dt.deleteDeviceBundle(id) }
            dt.clearBox(id)
            store.setNames(store.names.value - id)
            store.addAlert(Tr.s(R.string.appareil_revoque_il_ne_recoit, id))
        }
    }

    fun choosePrimary() = store.setRole(DeviceRole.PRIMARY)

    // ================================================================== Liaison : appareil principal

    class LinkOffer internal constructor(val qr: String, internal val privateKey: ECPrivateKey, internal val secret: ByteArray)
    class PendingDevice internal constructor(val name: String, internal val identity: ByteArray, internal val expectedCode: String)

    suspend fun startLink(): Result<LinkOffer> = runCatching {
        require(isPrimary) { Tr.s(R.string.lie_appareils_depuis_telephone_principal) }
        require(dt.available) { Tr.s(R.string.indisponible_mode_demo_hors_ligne) }
        val current = runCatching { verifiedDevices(me(), force = true) }.getOrDefault(emptyMap())
        require(DeviceList.freeId(current.keys) != null) { Tr.s(R.string.n4_appareils_lies_au_plus_2) }
        val pair = ECKeyPair.generate()
        val pub = pair.publicKey.serialize()
        val secret = Ids.secret32()
        dt.createLink(pub).getOrThrow()
        LinkOffer(LinkProtocol.formatQr(me(), pub, secret), pair.privateKey, secret)
    }

    /** Attend la réponse du nouvel appareil (10 min au plus) et vérifie qu'il connaît le secret du QR. */
    suspend fun awaitResponse(offer: LinkOffer): Result<PendingDevice> = runCatching {
        val doc = withTimeoutOrNull(LinkProtocol.VALIDITY_MS) { dt.watchLink().first { it == null || it.response != null } }
            ?: throw IllegalStateException(Tr.s(R.string.liaison_expiree_recommence))
        val sealed = doc.response ?: throw IllegalStateException(Tr.s(R.string.liaison_annulee_ou_expiree))
        val plain = try {
            offer.privateKey.open(sealed, LinkProtocol.HPKE_INFO, me().toByteArray())
        } catch (e: Exception) {
            throw IllegalStateException(Tr.s(R.string.reponse_illisible_liaison_refusee))
        }
        val r = json.decodeFromString(LinkProtocol.Response.serializer(), plain.toString(Charsets.UTF_8))
        if (!eq(LinkProtocol.unb64(r.s), offer.secret)) throw IllegalStateException(Tr.s(R.string.reponse_sans_secret_qr_liaison))
        val ik = LinkProtocol.unb64(r.ik)?.takeIf { it.size == 33 } ?: throw IllegalStateException(Tr.s(R.string.cle_nouvel_appareil_invalide))
        PendingDevice(r.n.take(40).ifBlank { Tr.s(R.string.appareil) }, ik, LinkProtocol.code(offer.secret, ik))
    }

    /** Vérifie le code tapé ; ajoute l'appareil à la liste signée et lui remet contacts et clés (scellés). */
    suspend fun confirmLink(offer: LinkOffer, pending: PendingDevice, typedCode: String): Result<Int> = runCatching {
        require(LinkProtocol.codeMatches(pending.expectedCode, typedCode)) { Tr.s(R.string.code_incorrect) }
        mutex.withLock {
            val current = verifiedDevices(me(), force = true)
            val id = DeviceList.freeId(current.keys) ?: throw IllegalStateException(Tr.s(R.string.n4_appareils_lies_au_plus_3))
            publishOwnList(current + (id to pending.identity))
            store.setNames(store.names.value + (id to pending.name))
            val answer = LinkProtocol.Answer(
                s = LinkProtocol.b64(offer.secret), d = id, u = me(),
                aik = LinkProtocol.b64(crypto.publicBundle().identityKey), sync = buildSync(),
            )
            val plain = json.encodeToString(LinkProtocol.Answer.serializer(), answer).toByteArray()
            try {
                dt.answerLink(crypto.sealTo(pending.identity, plain)).getOrThrow()
            } finally {
                plain.fill(0)
            }
            store.addAlert(Tr.s(R.string.appareil_lie_aucun_message_passe, pending.name, id))
            id
        }
    }

    suspend fun cancelLink() = dt.deleteLink()

    // ================================================================== Liaison : nouvel appareil

    val isPending: Boolean get() = store.role.value == DeviceRole.PENDING

    fun markPending() = store.setRole(DeviceRole.PENDING)

    class JoinState internal constructor(val code: String, internal val secret: ByteArray)

    /** Scanne le QR de l'appareil principal : identité propre, réponse scellée, code à afficher. */
    suspend fun join(qrText: String): Result<JoinState> = runCatching {
        val qr = LinkProtocol.parseQr(qrText) ?: throw IllegalArgumentException(Tr.s(R.string.ce_est_pas_qr_liaison))
        require(qr.uid == me()) { Tr.s(R.string.ce_qr_vient_autre_compte) }
        val doc = dt.getLink().getOrThrow() ?: throw IllegalStateException(Tr.s(R.string.liaison_expiree_affiche_nouveau_qr))
        require(eq(doc.ephemeral, qr.ephemeral)) { Tr.s(R.string.cle_serveur_ne_correspond_pas) }
        require(doc.response == null) { Tr.s(R.string.ce_qr_deja_servi_affiche) }
        crypto.ensureIdentity()
        val myIk = crypto.publicBundle().identityKey
        val response = LinkProtocol.Response(LinkProtocol.b64(qr.secret), LinkProtocol.b64(myIk), deviceName())
        val plain = json.encodeToString(LinkProtocol.Response.serializer(), response).toByteArray()
        val sealed = try {
            ECPublicKey(qr.ephemeral).seal(plain, LinkProtocol.HPKE_INFO, me().toByteArray())
        } finally {
            plain.fill(0)
        }
        dt.respondLink(sealed).getOrThrow()
        JoinState(LinkProtocol.code(qr.secret, myIk), qr.secret)
    }

    /** Attend la confirmation de l'appareil principal, vérifie tout, puis met cet appareil en service. */
    suspend fun awaitAnswer(state: JoinState): Result<Int> = runCatching {
        val doc = withTimeoutOrNull(LinkProtocol.VALIDITY_MS) { dt.watchLink().first { it == null || it.answer != null } }
            ?: throw IllegalStateException(Tr.s(R.string.liaison_expiree_recommence))
        val sealed = doc.answer ?: throw IllegalStateException(Tr.s(R.string.liaison_annulee_ou_expiree))
        val plain = try {
            crypto.openSealed(sealed)
        } catch (e: Exception) {
            throw IllegalStateException(Tr.s(R.string.reponse_illisible_liaison_refusee))
        }
        val a = try {
            json.decodeFromString(LinkProtocol.Answer.serializer(), plain.toString(Charsets.UTF_8))
        } finally {
            plain.fill(0)
        }
        require(eq(LinkProtocol.unb64(a.s), state.secret) && a.u == me() && a.d in DeviceList.LINKED_IDS) { Tr.s(R.string.reponse_non_liee_ce_qr) }
        val aik = LinkProtocol.unb64(a.aik)?.takeIf { it.size == 33 } ?: throw IllegalStateException(Tr.s(R.string.cle_compte_invalide))
        val published = transport.fetchIdentityKey(me()) ?: throw IllegalStateException(Tr.s(R.string.reseau_indisponible_reessaie))
        require(eq(published, aik)) { Tr.s(R.string.cle_compte_ne_correspond_pas) }
        val myIk = crypto.publicBundle().identityKey
        val remote = dt.fetchList(me()).getOrThrow() ?: throw IllegalStateException(Tr.s(R.string.liste_appareils_absente))
        val v = DeviceList.verify(me(), remote.list, remote.signature, remote.version, aik, 0, crypto::verify)
        require(v is DeviceList.Verdict.Valid && eq(v.devices[a.d], myIk)) { Tr.s(R.string.cet_appareil_est_pas_dans) }
        store.accountIdentity = b64.encodeToString(aik)
        store.setRole(DeviceRole.LINKED, a.d)
        store.saveKnown(me(), KnownList(v.body.v, v.devices.mapValues { b64.encodeToString(it.value) }, System.currentTimeMillis()), own = true)
        applySync(a.sync)
        dt.putDeviceBundle(a.d, crypto.publicBundle()).getOrThrow()
        dt.deleteLink()
        store.addAlert(Tr.s(R.string.cet_appareil_est_lie_compte, a.d))
        a.d
    }

    private fun deviceName(): String = "${Build.MANUFACTURER} ${Build.MODEL}".trim().take(40)

    // ================================================================== Surveillance de MA liste

    /**
     * Suit devs/{moi} tant que l'appli est ouverte : nouvel appareil → alerte ; liste non signée ou
     * rejouée → alerte (et l'appareil principal republie sa liste) ; cet appareil lié retiré → effacement.
     */
    suspend fun watchOwnList() {
        if (!dt.available || me().isBlank()) return
        if (store.role.value == DeviceRole.UNSET) store.setRole(DeviceRole.PRIMARY)
        dt.watchList(me()).collect { remote ->
            if (remote == null) return@collect
            val aik = accountIdentity(me()) ?: return@collect
            val known = store.ownKnown()
            when (val v = DeviceList.verify(me(), remote.list, remote.signature, remote.version, aik, known?.v ?: 0, crypto::verify)) {
                is DeviceList.Verdict.Valid -> {
                    record(me(), v, known, own = true)
                    cache.remove(me())
                    if (isLinked) {
                        val mine = runCatching { crypto.publicBundle().identityKey }.getOrNull()
                        if (!eq(v.devices[myDevice()], mine)) _revoked.value = true
                    }
                }
                is DeviceList.Verdict.Rollback -> refused(me(), true, Tr.s(R.string.ancienne_liste_appareils_ete_rejouee))
                else -> {
                    // Nouveau téléphone principal (nouvelle clé) : l'ancienne liste, signée par l'ancienne
                    // clé, est simplement remplacée par une liste vide. Sinon : falsification → alerte.
                    if (!(isPrimary && known == null)) refused(me(), true, Tr.s(R.string.liste_appareils_modifiee_sans_signature))
                    if (isPrimary) mutex.withLock { runCatching { publishOwnList(decode(known)) } }
                }
            }
        }
    }

    fun wipe() {
        cache.clear()
        store.wipe()
        _revoked.value = false
    }

    private companion object {
        const val CACHE_MS = 2 * 60_000L
        const val BOX_PRIMARY = "items"
        const val MAX_SYNC_CONTACTS = 200
    }
}
