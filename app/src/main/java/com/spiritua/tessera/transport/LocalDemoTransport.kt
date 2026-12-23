package com.spiritua.tessera.transport

import com.spiritua.tessera.R
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.crypto.CryptoEngine
import com.spiritua.tessera.domain.Expiry
import com.spiritua.tessera.domain.RetractionRule
import com.spiritua.tessera.domain.ShareGrant
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * Faux transport local (mode démo hors ligne) : même contrat que le serveur, tout reste en mémoire
 * sur le téléphone. Il applique les mêmes règles que firestore.rules pour les délais (retrait 5 min,
 * 24 h, autorisation 10 min usage unique) afin que l'interface se comporte comme en vrai.
 */
class LocalDemoTransport : Transport {
    override val isRemote = false
    override val label: String get() = Tr.s(R.string.mode_demo_hors_ligne)

    private var uid: String? = null
    private val handles = HashMap<String, String>()
    private val keys = HashMap<String, CryptoEngine.PublicBundle>()
    private val blobs = HashMap<String, ByteArray>()
    private val grants = HashMap<String, ShareGrant>()
    private val usedGrants = HashSet<String>()
    private val inboxFlow = MutableStateFlow<List<InboxItem>>(emptyList())

    override suspend fun signUp(email: String, password: String): AuthOutcome {
        delay(400)
        if (!com.spiritua.tessera.security.InputRules.checkEmail(email).ok) return AuthOutcome.Failure(Tr.s(R.string.adresse_e_mail_invalide))
        if (password.length < 10) return AuthOutcome.Failure(Tr.s(R.string.mot_passe_trop_court_10))
        uid = "demo" + email.hashCode().toUInt().toString(16)
        return AuthOutcome.Ok(uid!!, emailVerified = true)
    }

    override suspend fun signIn(email: String, password: String): AuthOutcome = signUp(email, password)

    override suspend fun sendVerificationEmail(): Boolean = true
    override suspend fun refreshEmailVerified(): Boolean = true
    override suspend fun sendPasswordReset(email: String): Boolean = com.spiritua.tessera.security.InputRules.checkEmail(email).ok
    override fun currentUid(): String? = uid
    override suspend fun signOut() { uid = null }

    override suspend fun claimHandle(handle: String): Result<Unit> {
        if (!Schema.HANDLE_REGEX.matches(handle)) return Result.failure(IllegalArgumentException(Tr.s(R.string.pseudo_invalide)))
        val me = uid ?: return Result.failure(IllegalStateException(Tr.s(R.string.non_connecte)))
        val owner = handles[handle]
        if (owner != null && owner != me) return Result.failure(IllegalStateException(Tr.s(R.string.pseudo_deja_pris)))
        handles[handle] = me
        return Result.success(Unit)
    }

    override suspend fun lookupHandle(handle: String): String? = handles[handle]

    override suspend fun publishKeys(bundle: CryptoEngine.PublicBundle): Result<Unit> {
        if (!bundle.isAcceptable()) return Result.failure(IllegalArgumentException(Tr.s(R.string.paquet_incomplet_kyber_obligatoire)))
        val me = uid ?: return Result.failure(IllegalStateException(Tr.s(R.string.non_connecte)))
        keys[me] = bundle
        return Result.success(Unit)
    }

    override suspend fun fetchKeys(uid: String): CryptoEngine.PublicBundle? = keys[uid]?.takeIf { it.isAcceptable() }

    override suspend fun publishOneTimeKeys(keys: CryptoEngine.OneTimeKeys): Result<Unit> = Result.success(Unit)

    override suspend fun fetchIdentityKey(uid: String): ByteArray? = keys[uid]?.identityKey?.copyOf()

    // Mode démo : un seul compte sur le téléphone, personne à qui envoyer de demande.
    override suspend fun sendContactRequest(toUid: String, envelope: ByteArray): Result<Unit> =
        Result.failure(IllegalStateException(Tr.s(R.string.mode_demo_hors_ligne_ajout)))

    override fun contactRequests(): Flow<List<InboxItem>> = flowOf(emptyList())

    override suspend fun deleteContactRequest(requestId: String): Result<Unit> = Result.success(Unit)

    // QR à usage unique en démo : affiché et renouvelé localement, personne ne peut le consommer.
    override suspend fun publishQrToken(slot: Int, tokenHash: String): Result<Long> =
        Result.success(System.currentTimeMillis() + 5 * 60_000L)

    override suspend fun sendQrContactRequest(toUid: String, envelope: ByteArray, slot: Int, token: String): Result<Unit> =
        Result.failure(IllegalStateException(Tr.s(R.string.mode_demo_hors_ligne_ajout)))

    override suspend fun configureMailbox(accessKeyHash: ByteArray, readVisible: Boolean) = Result.success(Unit)

    override suspend fun send(toUid: String, accessKey: ByteArray, envelope: ByteArray, retractHash: ByteArray): Result<String> {
        if (envelope.size !in Schema.ENVELOPE_SIZES) return Result.failure(IllegalArgumentException(Tr.s(R.string.taille_enveloppe_refusee)))
        val id = Ids.random()
        if (toUid == uid) {
            inboxFlow.value = inboxFlow.value + InboxItem(id, envelope, System.currentTimeMillis(), Schema.State.SEALED)
        }
        return Result.success(id)
    }

    override fun inbox(): Flow<List<InboxItem>> = inboxFlow.asStateFlow()

    private fun updateState(id: String, state: String) {
        inboxFlow.value = inboxFlow.value.map { if (it.id == id) it.copy(state = state) else it }
    }

    override suspend fun markOpened(messageId: String): Result<Unit> {
        updateState(messageId, Schema.State.OPENED)
        return Result.success(Unit)
    }

    override suspend fun requestRetraction(toUid: String, messageId: String, retractSecret: ByteArray): Result<Unit> {
        val item = inboxFlow.value.firstOrNull { it.id == messageId } ?: return Result.success(Unit)
        val verdict = RetractionRule.recipientDecision(item.sentAt, System.currentTimeMillis(), item.state == Schema.State.OPENED)
        updateState(messageId, if (verdict == RetractionRule.Verdict.ALLOWED) Schema.State.RETRACTED else Schema.State.RETRACT_REFUSED)
        return Result.success(Unit)
    }

    override suspend fun answerRetraction(messageId: String, accepted: Boolean, signature: ByteArray): Result<Unit> {
        updateState(messageId, if (accepted) Schema.State.RETRACTED else Schema.State.RETRACT_REFUSED)
        return Result.success(Unit)
    }

    override suspend fun deleteFromInbox(messageId: String): Result<Unit> {
        inboxFlow.value = inboxFlow.value.filterNot { it.id == messageId }
        return Result.success(Unit)
    }

    override fun watchSent(toUid: String, messageId: String): Flow<SentState?> =
        inboxFlow.map { list -> list.firstOrNull { it.id == messageId }?.let { SentState(it.state, null) } }

    override suspend fun uploadBlob(ciphertext: ByteArray, onProgress: (Int, Int) -> Unit, readers: List<String>): Result<String> {
        if (ciphertext.size > Schema.CHUNK_SIZE * Schema.MAX_CHUNKS) return Result.failure(IllegalArgumentException(Tr.s(R.string.fichier_trop_gros_16_mio_2)))
        val id = Ids.random()
        blobs[id] = ciphertext.copyOf()
        return Result.success(id)
    }

    override suspend fun downloadBlob(blobId: String): Result<ByteArray> =
        blobs[blobId]?.let { Result.success(it.copyOf()) } ?: Result.failure(NoSuchElementException(Tr.s(R.string.blob_efface)))

    override suspend fun publishGrant(grant: ShareGrant): Result<Unit> {
        grants[grant.grantId] = grant
        return Result.success(Unit)
    }

    override suspend fun consumeGrant(grantId: String, messageId: String): Result<Unit> {
        val g = grants[grantId] ?: return Result.failure(NoSuchElementException(Tr.s(R.string.autorisation_inconnue)))
        if (grantId in usedGrants) return Result.failure(IllegalStateException(Tr.s(R.string.autorisation_deja_utilisee)))
        if (System.currentTimeMillis() >= g.expiresAt) return Result.failure(IllegalStateException(Tr.s(R.string.autorisation_expiree)))
        usedGrants += grantId
        return Result.success(Unit)
    }

    override suspend fun report(targetUid: String, reason: String, evidence: ByteArray?): Result<Unit> =
        if (reason in Schema.REPORT_REASONS) Result.success(Unit) else Result.failure(IllegalArgumentException(Tr.s(R.string.raison_inconnue)))

    override suspend fun purgeServer(minIntervalMs: Long): PurgeReport {
        val before = inboxFlow.value.size
        purgeExpired()
        return PurgeReport(inbox = before - inboxFlow.value.size)
    }

    /** Purge des éléments de plus de 24 h (équivalent local de la purge serveur). */
    fun purgeExpired(now: Long = System.currentTimeMillis()) {
        inboxFlow.value = inboxFlow.value.filterNot { Expiry.isExpired(it.sentAt, now) }
    }
}
