package com.spiritua.tessera.security

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Clé du coffre local (« couche 2 », AUD-04).
 *
 * Les magasins sensibles (clés Signal, messages, Cercles, clé de boîte, quarantaine) sont chiffrés
 * DEUX fois : par la clé matérielle sans authentification ([KeystoreVault], couche 1) puis, à
 * l'intérieur, par une clé de données aléatoire DK (AES-256-GCM, couche 2). DK n'existe sur le disque
 * qu'enveloppée :
 *  - par le CODE : KEK = HMAC_Keystore(PBKDF2(code, sel)) — le « poivre » HMAC vit dans le Keystore
 *    (non extractible, utilisable seulement téléphone déverrouillé si possible) : pas d'attaque hors
 *    ligne du code, même avec une copie des fichiers ;
 *  - par la BIOMÉTRIE : clé Keystore liée à l'authentification à chaque usage, invalidée à l'ajout
 *    d'une empreinte (voir [BiometricGate], BiometricPrompt.CryptoObject).
 *
 * Sans DK en mémoire, un magasin de couche 2 est illisible ([key] = null). DK reste en mémoire tant
 * que le processus vit (les envois en cours, un appel, la synchronisation en ont besoin) ; l'arrêt du
 * processus ou un redémarrage l'efface.
 *
 * Migration : les installations antérieures ont des magasins « couche 1 seulement ». Tant que
 * [legacyAllowed], ils restent lisibles ; au premier déverrouillage, DK est créée et chaque magasin
 * est réécrit en couche 2 ; le marqueur de migration interdit ensuite tout retour à l'ancien format.
 */
class VaultKeys(private val store: EncryptedFileStore, private val pepper: (ByteArray) -> ByteArray) : SecondLayer {
    @Volatile private var dk: ByteArray? = null
    /** DK obtenue par la biométrie avant le code (comparée à celle du code au déverrouillage). */
    @Volatile private var bioCandidate: ByteArray? = null

    override fun key(): ByteArray? = dk
    override fun legacyAllowed(): Boolean = store.getString(K_MIGRATED) != "1"

    val isUnlocked: Boolean get() = dk != null
    val hasPinWrap: Boolean get() = store.contains(K_WRAP_PIN)
    val hasBioWrap: Boolean get() = store.contains(K_WRAP_BIO)

    /** Sel du code pour la dérivation de KEK (créé une fois). */
    fun wrapSalt(): ByteArray = store.get(K_WSALT) ?: ByteArray(16).also { SecureRandom().nextBytes(it); store.put(K_WSALT, it) }

    private fun kek(stretched: ByteArray): ByteArray = pepper(DOMAIN_KEK + stretched)

    /** Nouvelle DK (création du code, ou migration d'une installation antérieure), enveloppée par le code. */
    fun createWithPin(stretched: ByteArray) {
        val fresh = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val k = kek(stretched)
        try {
            store.put(K_WRAP_PIN, seal(k, fresh, AAD_PIN))
        } finally {
            k.fill(0)
        }
        store.remove(K_WRAP_BIO) // ancienne enveloppe biométrique (autre DK) : à refaire
        dk = fresh
    }

    /** Déverrouille avec le code (étiré par PBKDF2) ; faux si le code est faux (étiquette GCM invalide). */
    fun unlockWithPin(stretched: ByteArray): Boolean {
        val wrapped = store.get(K_WRAP_PIN) ?: return false
        val k = kek(stretched)
        return try {
            dk = open(k, wrapped, AAD_PIN)
            true
        } catch (e: Exception) {
            false
        } finally {
            k.fill(0)
        }
    }

    /** Ré-enveloppe la DK actuelle avec un nouveau code (changement de code). */
    fun rewrapPin(stretched: ByteArray) {
        val cur = dk ?: throw IllegalStateException("coffre verrouillé")
        val k = kek(stretched)
        try { store.put(K_WRAP_PIN, seal(k, cur, AAD_PIN)) } finally { k.fill(0) }
    }

    /** Fin de migration : les magasins sont en couche 2, l'ancien format est désormais refusé. */
    fun markMigrated() = store.putString(K_MIGRATED, "1")

    // ---------------------------------------------------------------- Biométrie (CryptoObject)

    /** IV et chiffré de DK par la clé biométrique (null si non inscrite). */
    fun bioWrap(): Pair<ByteArray, ByteArray>? {
        val b = store.get(K_WRAP_BIO) ?: return null
        if (b.size <= IV) return null
        return b.copyOfRange(0, IV) to b.copyOfRange(IV, b.size)
    }

    fun saveBioWrap(iv: ByteArray, ct: ByteArray) = store.put(K_WRAP_BIO, iv + ct)

    fun dropBio() {
        store.remove(K_WRAP_BIO)
        bioCandidate?.fill(0)
        bioCandidate = null
    }

    /**
     * DK déchiffrée par la clé biométrique (preuve matérielle d'une vraie authentification).
     * Si le coffre est déjà ouvert, elle doit être identique ; sinon elle est gardée pour comparaison.
     */
    fun acceptBio(candidate: ByteArray): Boolean {
        val cur = dk
        return if (cur != null) {
            MessageDigest.isEqual(cur, candidate).also { candidate.fill(0) }
        } else {
            bioCandidate = candidate
            true
        }
    }

    /** Après le code : la biométrie passée avant correspond-elle à la même DK ? (consomme le candidat) */
    fun bioMatchesPending(): Boolean {
        val cur = dk ?: return false
        val c = bioCandidate ?: return false
        bioCandidate = null
        return MessageDigest.isEqual(cur, c).also { c.fill(0) }
    }

    fun hasBioPending(): Boolean = bioCandidate != null

    /** Oubli total (effacement du compte). */
    fun forget() {
        dk?.fill(0); dk = null
        bioCandidate?.fill(0); bioCandidate = null
    }

    companion object {
        private const val K_WRAP_PIN = "dk.pin"
        private const val K_WRAP_BIO = "dk.bio"
        private const val K_WSALT = "dk.salt"
        private const val K_MIGRATED = "dk.migrated"
        private const val IV = 12
        private val DOMAIN_KEK = "tessera/coffre/kek/v1\n".toByteArray()
        private val AAD_PIN = "tessera/coffre/dk-pin/v1".toByteArray()
        private val random = SecureRandom()

        /** AES-256-GCM : nonce (12) ‖ chiffré+étiquette. */
        fun seal(key: ByteArray, plain: ByteArray, aad: ByteArray): ByteArray {
            val nonce = ByteArray(IV).also { random.nextBytes(it) }
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            c.updateAAD(aad)
            return nonce + c.doFinal(plain)
        }

        fun open(key: ByteArray, blob: ByteArray, aad: ByteArray): ByteArray {
            require(blob.size > IV + 16) { "chiffré trop court" }
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, blob, 0, IV))
            c.updateAAD(aad)
            return c.doFinal(blob, IV, blob.size - IV)
        }
    }
}

/** Seconde couche d'un [EncryptedFileStore] : clé de données (null = coffre verrouillé). */
interface SecondLayer {
    fun key(): ByteArray?
    /** Ancien format (couche 1 seule) encore accepté ? (faux après la migration : pas de retour arrière) */
    fun legacyAllowed(): Boolean
}

/** Magasin sensible lu alors que le coffre est verrouillé (aucune DK en mémoire). */
class VaultLockedException : IllegalStateException("coffre local verrouillé")
