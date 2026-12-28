package com.spiritua.tessera.transport

import com.spiritua.tessera.R
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.crypto.CryptoEngine
import com.spiritua.tessera.domain.ShareGrant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/** Élément de la boîte aux lettres tel que le serveur le connaît : un blob scellé et un état. */
data class InboxItem(
    val id: String,
    val envelope: ByteArray,
    val sentAt: Long,
    val state: String,
    /** Demande par QR à usage unique : jeton prouvé (champ q) et emplacement (s) ; null sinon. */
    val qrToken: String? = null,
) {
    override fun equals(other: Any?): Boolean = other is InboxItem && id == other.id && state == other.state
    override fun hashCode(): Int = id.hashCode() * 31 + state.hashCode()
}

/** Bilan d'une purge physique des documents expirés (nombre de documents supprimés). */
data class PurgeReport(val inbox: Int = 0, val requests: Int = 0, val blobs: Int = 0, val grants: Int = 0) {
    val total: Int get() = inbox + requests + blobs + grants
}

/** État d'un message envoyé, suivi par l'expéditeur grâce à son identifiant secret (capacité). */
data class SentState(val state: String, val ack: ByteArray?) {
    override fun equals(other: Any?): Boolean = other is SentState && state == other.state && ack.contentEquals(other.ack)
    override fun hashCode(): Int = state.hashCode()
}

/** Bilan de la suppression du compte côté serveur (nombre de documents supprimés). */
data class AccountDeletionReport(
    val inbox: Int = 0,
    val requests: Int = 0,
    val prekeys: Int = 0,
    val blobs: Int = 0,
    val grants: Int = 0,
    /** Faux si le compteur anti-abus était encore actif (les règles refusent alors sa suppression). */
    val counterDeleted: Boolean = true,
)

/** Unités de quota déjà dépensées par le compte, dans les fenêtres en cours de 10 min et de 24 h (règles rate/{uid}). */
data class UnitesUtilisees(val dixMinutes: Long, val jour: Long) {
    /** Après une dépense de [cout], reste-t-il au moins la moitié du quota pour écrire ? */
    fun resteAssez(cout: Int): Boolean = dixMinutes + cout <= MAX_10_MIN / 2 && jour + cout <= MAX_JOUR / 2

    companion object {
        const val MAX_10_MIN = 60L
        const val MAX_JOUR = 600L
    }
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
    /**
     * E-mail de réinitialisation du mot de passe. Ne révèle jamais si le compte existe :
     * renvoie false seulement pour une erreur réseau ou une adresse mal formée.
     */
    suspend fun sendPasswordReset(email: String): Boolean
    suspend fun signOut()

    /** Quota déjà dépensé, lu sur le serveur ; null si c'est impossible (hors ligne). */
    suspend fun unitesUtilisees(): UnitesUtilisees? = UnitesUtilisees(0, 0)

    /** Connexion avec le jeton d'identité Google obtenu par Credential Manager (compte créé au besoin). */
    suspend fun signInWithGoogle(idToken: String): AuthOutcome =
        AuthOutcome.Failure(Tr.s(R.string.connexion_google_indisponible_mode_demo))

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
    /** Clé d'identité publiée par un compte (keys/{uid}.ik), sans consommer de prékey ; null si absente. */
    suspend fun fetchIdentityKey(uid: String): ByteArray?
    /** Vrai seulement si le SERVEUR confirme que ce compte n'a aucune clé publiée ; faux hors ligne. */
    suspend fun compteSansCles(uid: String): Boolean = false

    // --- Demandes de contact (req/{uid}/items) : enveloppes scellées de 1 ou 4 Kio ---
    suspend fun sendContactRequest(toUid: String, envelope: ByteArray): Result<Unit>
    /** Mes demandes reçues, en direct (liste bornée à 50 par les règles). */
    fun contactRequests(): Flow<List<InboxItem>>
    suspend fun deleteContactRequest(requestId: String): Result<Unit>

    // --- QR à usage unique (qrt/{uid}/t/{emplacement}, docs/SECURITE.md § 16) ---
    /** Emplacement de jeton de CE téléphone (0 = principal ; appareils liés : 1 ou 2). */
    fun qrSlot(): Int = 0
    /**
     * Publie l'empreinte [tokenHash] dans l'emplacement [slot] (remplace, donc révoque, le jeton précédent),
     * valable 5 min (heure serveur), contre une unité de quota. Rend l'heure locale d'expiration.
     */
    suspend fun publishQrToken(slot: Int, tokenHash: String): Result<Long> =
        Result.failure(UnsupportedOperationException(Tr.s(R.string.qr_indisponible_hors_ligne)))
    /** Vrai tant que le jeton [tokenHash] est en place ; faux dès qu'il est consommé, remplacé ou supprimé. */
    fun watchQrToken(slot: Int, tokenHash: String): Flow<Boolean> = kotlinx.coroutines.flow.flowOf(true)
    /** Retire mon jeton de l'emplacement [slot] (écran quitté) ; sans effet s'il n'y est plus. */
    suspend fun revokeQrToken(slot: Int, tokenHash: String): Result<Unit> = Result.success(Unit)
    /**
     * Demande par QR : dépose req/{toUid}/items/{SHA-256(jeton)} ET consomme qrt/{toUid}/t/{slot} dans le
     * même lot (une seule demande par jeton, même en parallèle ; refus si expiré ou déjà utilisé).
     */
    suspend fun sendQrContactRequest(toUid: String, envelope: ByteArray, slot: Int, token: String): Result<Unit> =
        Result.failure(UnsupportedOperationException(Tr.s(R.string.qr_indisponible_hors_ligne)))

    // --- Boîte aux lettres ---
    /** Crée/maj la boîte : empreinte SHA-256 de la clé d'accès donnée aux contacts, statut « lu » visible. */
    suspend fun configureMailbox(accessKeyHash: ByteArray, readVisible: Boolean): Result<Unit>
    suspend fun send(toUid: String, accessKey: ByteArray, envelope: ByteArray, retractHash: ByteArray): Result<String>
    fun inbox(): Flow<List<InboxItem>>

    /** Boîte lue MAINTENANT sur le serveur (réveil en arrière-plan) : jamais la copie locale, qui ignore les nouveautés. */
    suspend fun inboxServeur(): List<InboxItem> = inbox().first()
    /** À n'appeler que si le statut « lu » est visible (RetractionRule.mayPublishOpened). */
    suspend fun markOpened(messageId: String): Result<Unit>
    suspend fun requestRetraction(toUid: String, messageId: String, retractSecret: ByteArray): Result<Unit>
    suspend fun answerRetraction(messageId: String, accepted: Boolean, signature: ByteArray): Result<Unit>
    suspend fun deleteFromInbox(messageId: String): Result<Unit>
    /** Suit en direct un message envoyé (ouvert, retrait accepté ou refusé) ; null s'il n'existe plus. */
    fun watchSent(toUid: String, messageId: String): Flow<SentState?>

    // --- Pièces jointes chiffrées ---
    /**
     * Dépose un blob chiffré en morceaux ; [onProgress] (morceaux envoyés, total).
     * [readers] : uid des destinataires autorisés à lire les morceaux (règles : lecteurs déclarés,
     * empreintes SHA-256(uid + "/" + bid), audit X03). L'expéditeur (propriétaire) lit toujours.
     */
    suspend fun uploadBlob(ciphertext: ByteArray, onProgress: (Int, Int) -> Unit = { _, _ -> }, readers: List<String> = emptyList()): Result<String>
    suspend fun downloadBlob(blobId: String): Result<ByteArray>
    /** Ajoute un lecteur à un blob dont je suis propriétaire (partage avec consentement : destinataire final). */
    suspend fun addBlobReader(blobId: String, uid: String): Result<Unit> = Result.success(Unit)

    // --- Partage avec consentement, signalement ---
    suspend fun publishGrant(grant: ShareGrant): Result<Unit>
    suspend fun consumeGrant(grantId: String, messageId: String): Result<Unit>
    suspend fun report(targetUid: String, reason: String, evidence: ByteArray?): Result<Unit>

    // --- Suppression du compte (exigence Google Play) ---
    /** Fournisseur de connexion du compte : "password", "google.com", ou null (démo, déconnecté). */
    fun signInProvider(): String? = null
    /** Réauthentification avant une opération sensible (Firebase exige une connexion récente). */
    suspend fun reauthenticatePassword(password: String): Result<Unit> = Result.success(Unit)
    suspend fun reauthenticateGoogle(idToken: String): Result<Unit> = Result.success(Unit)
    /**
     * Supprime du serveur tout ce que les règles permettent au titulaire : boîte et demandes reçues,
     * prékeys, profil, pseudo, clés, réglages de boîte, pièces jointes et autorisations notées
     * dans [PurgeLedger], compteur anti-abus s'il est neutre. Idempotent (peut être relancé).
     */
    suspend fun deleteAccountData(): Result<AccountDeletionReport> = Result.success(AccountDeletionReport())
    /** Supprime le compte de connexion (FirebaseUser.delete()), après [deleteAccountData]. */
    suspend fun deleteAuthAccount(): Result<Unit> = Result.success(Unit)

    // --- Purge (sans TTL serveur : ce sont les propriétaires qui suppriment) ---
    /**
     * Supprime physiquement les documents expirés dont ce compte est propriétaire selon les règles :
     * sa boîte, ses demandes, ses pièces jointes, ses autorisations. Au plus une purge par
     * [minIntervalMs]. Ne lève pas d'exception : les échecs sont retentés à la purge suivante.
     */
    suspend fun purgeServer(minIntervalMs: Long = 0L): PurgeReport
}
