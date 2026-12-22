package com.spiritua.tessera.crypto

/**
 * Couche de chiffrement de bout en bout. Implémentation réelle : [com.spiritua.tessera.crypto.signal.SignalCryptoEngine]
 * (protocole Signal : PQXDH avec Kyber-1024 + Double Ratchet, via libsignal).
 */
interface CryptoEngine {

    /** Paquet public publié sur le serveur pour que les autres puissent ouvrir une session avec nous. */
    data class PublicBundle(
        val registrationId: Int,
        val deviceId: Int,
        val identityKey: ByteArray,
        val signedPreKeyId: Int,
        val signedPreKey: ByteArray,
        val signedPreKeySignature: ByteArray,
        val kyberPreKeyId: Int,
        val kyberPreKey: ByteArray,
        val kyberPreKeySignature: ByteArray,
        /** Pré-clé à usage unique (facultative : -1 si absente). */
        val preKeyId: Int = -1,
        val preKey: ByteArray? = null,
    ) {
        /**
         * Refus de tout paquet incomplet : pas de session sans prékey Kyber (PQXDH obligatoire)
         * ni sans signatures de 64 octets.
         */
        fun isAcceptable(): Boolean =
            identityKey.size == 33 &&
                signedPreKey.size == 33 && signedPreKeySignature.size == 64 &&
                (kyberPreKey.size == 1568 || kyberPreKey.size == 1569) && kyberPreKeySignature.size == 64 &&
                registrationId in 1..16380 &&
                (preKey == null || preKey.size == 33)
    }

    /** Prékeys à usage unique à déposer sur le serveur (keys/{uid}/otpk et /otpq, kid 0..999). */
    data class OneTimeKeys(
        val ecKeys: List<Pair<Int, ByteArray>>,
        val kyberKeys: List<Triple<Int, ByteArray, ByteArray>>,
    )

    /** Message chiffré : [type] 2 = message Signal, 3 = message d'ouverture de session (PreKey). */
    data class Envelope(val type: Int, val body: ByteArray)

    /** Crée (une seule fois) l'identité locale, les pré-clés signées et Kyber. Idempotent. */
    fun ensureIdentity()

    fun hasIdentity(): Boolean

    /** Paquet public courant (après [ensureIdentity]). */
    fun publicBundle(): PublicBundle

    /** Génère [count] prékeys X25519 et Kyber à usage unique (gardées en local, publiques renvoyées). */
    fun generateOneTimePreKeys(count: Int): OneTimeKeys

    /** Empreinte lisible de notre clé d'identité (vérification en face à face). */
    fun fingerprint(): String

    fun hasSession(peerId: String, deviceId: Int = 1): Boolean

    /** Ouvre une session avec un contact à partir de son paquet public (PQXDH). */
    fun startSession(peerId: String, bundle: PublicBundle)

    /** Chiffre (après remplissage) un contenu pour [peerId]. */
    fun encrypt(peerId: String, plaintext: ByteArray, deviceId: Int = 1): Envelope

    /** Déchiffre puis retire le remplissage. */
    fun decrypt(peerId: String, envelope: Envelope, deviceId: Int = 1): ByteArray

    /**
     * « Expéditeur scellé » : chiffre [plain] pour la clé d'identité du destinataire (HPKE, RFC 9180),
     * pour que le serveur ne voie jamais qui écrit à qui.
     */
    fun sealTo(recipientIdentityKey: ByteArray, plain: ByteArray): ByteArray

    /** Ouvre une enveloppe scellée pour notre clé d'identité. */
    fun openSealed(sealed: ByteArray): ByteArray

    /** Signe avec la clé d'identité (autorisations de partage, décisions de retrait). */
    fun sign(message: ByteArray): ByteArray

    fun verify(identityKey: ByteArray, message: ByteArray, signature: ByteArray): Boolean

    // --- Contacts : épinglage de la clé d'identité, numéro de sécurité ---

    /** Clé d'identité épinglée (première utilisation ou vérifiée) d'un contact ; null si inconnue. */
    fun peerIdentity(peerId: String): ByteArray?

    /** Vrai si la clé d'identité du contact a changé depuis la dernière confirmation. */
    fun peerIdentityChanged(peerId: String): Boolean

    /**
     * Confirme une clé d'identité pour un contact (QR en face à face, ou acceptation d'un changement) :
     * elle remplace l'ancienne, l'alerte est levée et l'ancienne session est oubliée.
     */
    fun trustPeerIdentity(peerId: String, identityKey: ByteArray)

    /** Clé d'identité annoncée par un message d'ouverture de session (PreKey), avant tout déchiffrement. */
    fun preKeyMessageIdentity(body: ByteArray): ByteArray

    /** Numéro de sécurité à 60 chiffres (format Signal, 12 groupes de 5), identique des deux côtés. */
    fun safetyNumber(myId: String, peerId: String, peerIdentityKey: ByteArray): String

    /** Efface toutes les clés locales. */
    fun wipe()

    // --- Appareils liés (docs/SECURITE.md § 13) ---

    /** Clé d'identité enregistrée pour l'appareil [deviceId] d'un compte (session existante) ; null si inconnue. */
    fun deviceIdentity(peerId: String, deviceId: Int): ByteArray? = if (deviceId == 1) peerIdentity(peerId) else null

    /** Oublie la session et la clé d'un appareil lié (révoqué, ou identifiant réattribué à un autre appareil). */
    fun resetDevice(peerId: String, deviceId: Int) {}
}
