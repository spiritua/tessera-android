package com.spiritua.tessera.transport

import com.spiritua.tessera.crypto.CryptoEngine
import com.spiritua.tessera.domain.ShareGrant
import kotlinx.coroutines.flow.Flow

/** Élément de la boîte aux lettres tel que le serveur le connaît : un blob scellé et un état. */
data class InboxItem(
    val id: String,
    val envelope: ByteArray,
    val sentAt: Long,
    val state: String,
) {
    override fun equals(other: Any?): Boolean = other is InboxItem && id == other.id && state == other.state
    override fun hashCode(): Int = id.hashCode() * 31 + state.hashCode()
}

/** Bilan d'une purge physique des documents expirés (nombre de documents supprimés). */
data class PurgeReport(val inbox: Int = 0, val requests: Int = 0, val blobs: Int = 0, val grants: Int = 0) {
    val total: Int get() = inbox + requests + blobs + grants
}

sealed interface AuthOutcome {
    data class Ok(val uid: String, val emailVerified: Boolean) : AuthOutcome
    data class Failure(val message: String) : AuthOutcome
}

/**
 * Transport « serveur aveugle » : ne voit passer que des blobs chiffrés.
 * Implémentations : [com.spiritua.tessera.transport.firebase.FirebaseTransport] (réel) et
 * [LocalDemoTransport] (mode démo hors ligne, aucune donnée ne quitte le téléphone).
 */
interface Transport {
    /** Vrai si un vrai serveur est branché. */
    val isRemote: Boolean
    val label: String

    // --- Compte ---
    suspend fun signUp(email: String, password: String): AuthOutcome
    suspend fun signIn(email: String, password: String): AuthOutcome
    suspend fun sendVerificationEmail(): Boolean
    /** Recharge le compte et renvoie true si l'e-mail est vérifié (jeton rafraîchi). */
    suspend fun refreshEmailVerified(): Boolean
    fun currentUid(): String?
    suspend fun signOut()

    /** Connexion avec le jeton d'identité Google obtenu par Credential Manager (compte créé au besoin). */
    suspend fun signInWithGoogle(idToken: String): AuthOutcome =
        AuthOutcome.Failure("Connexion Google indisponible en mode démo hors ligne.")

    /**
     * @pseudo de mon profil serveur ; succès avec null si le profil n'existe pas encore
     * (première connexion Google : choix du pseudo). Échec = réseau ou refus, à ne pas confondre.
     */
    suspend fun myHandle(): Result<String?> = Result.success(null)

    // --- Profil, pseudo, clés ---
    /** Réserve @pseudo et crée le profil (déclaration 15 ans et plus). */
    suspend fun claimHandle(handle: String): Result<Unit>
    suspend fun lookupHandle(handle: String): String?
    suspend fun publishKeys(bundle: CryptoEngine.PublicBundle): Result<Unit>
    /** Paquet public d'un contact (avec une prékey X25519 et une Kyber à usage unique si disponibles) ; null si incomplet. */
    suspend fun fetchKeys(uid: String): CryptoEngine.PublicBundle?
    suspend fun publishOneTimeKeys(keys: CryptoEngine.OneTimeKeys): Result<Unit>

    // --- Boîte aux lettres ---
    /** Crée/maj la boîte : empreinte SHA-256 de la clé d'accès donnée aux contacts, statut « lu » visible. */
    suspend fun configureMailbox(accessKeyHash: ByteArray, readVisible: Boolean): Result<Unit>
    suspend fun send(toUid: String, accessKey: ByteArray, envelope: ByteArray, retractHash: ByteArray): Result<String>
    fun inbox(): Flow<List<InboxItem>>
    /** À n'appeler que si le statut « lu » est visible (RetractionRule.mayPublishOpened). */
    suspend fun markOpened(messageId: String): Result<Unit>
    suspend fun requestRetraction(toUid: String, messageId: String, retractSecret: ByteArray): Result<Unit>
    suspend fun answerRetraction(messageId: String, accepted: Boolean, signature: ByteArray): Result<Unit>
    suspend fun deleteFromInbox(messageId: String): Result<Unit>

    // --- Pièces jointes chiffrées ---
    suspend fun uploadBlob(ciphertext: ByteArray): Result<String>
    suspend fun downloadBlob(blobId: String): Result<ByteArray>

    // --- Partage avec consentement, signalement ---
    suspend fun publishGrant(grant: ShareGrant): Result<Unit>
    suspend fun consumeGrant(grantId: String, messageId: String): Result<Unit>
    suspend fun report(targetUid: String, reason: String, evidence: ByteArray?): Result<Unit>

    // --- Purge (sans TTL serveur : ce sont les propriétaires qui suppriment) ---
    /**
     * Supprime physiquement les documents expirés dont ce compte est propriétaire selon les règles :
     * sa boîte, ses demandes, ses pièces jointes, ses autorisations. Au plus une purge par
     * [minIntervalMs]. Ne lève pas d'exception : les échecs sont retentés à la purge suivante.
     */
    suspend fun purgeServer(minIntervalMs: Long = 0L): PurgeReport
}
