package com.spiritua.tessera.crypto

import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Chiffrement des blobs (photos, vidéos, vocaux, fichiers) en AES-256-GCM avec une clé NEUVE par message.
 *
 * La clé et le nonce ne voyagent que dans le contenu scellé par le protocole Signal ; le serveur ne
 * stocke que le blob chiffré. Les données associées (AAD) lient le blob à l'identifiant du message :
 * un blob déplacé vers un autre message ne se déchiffre pas.
 */
object MediaCipher {
    const val KEY_BYTES = 32
    const val NONCE_BYTES = 12
    private const val TAG_BITS = 128
    private val random = SecureRandom()

    class Sealed(val key: ByteArray, val nonce: ByteArray, val ciphertext: ByteArray) {
        /** Efface la clé de la mémoire quand elle n'est plus utile. */
        fun wipeKey() = key.fill(0)
    }

    fun newKey(): ByteArray = ByteArray(KEY_BYTES).also { random.nextBytes(it) }

    fun encrypt(plain: ByteArray, aad: ByteArray = ByteArray(0), key: ByteArray = newKey()): Sealed {
        require(key.size == KEY_BYTES) { "clé AES-256 attendue" }
        val nonce = ByteArray(NONCE_BYTES).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
        if (aad.isNotEmpty()) cipher.updateAAD(aad)
        return Sealed(key, nonce, cipher.doFinal(plain))
    }

    /** @throws AEADBadTagException si le blob a été altéré, ou si la clé / l'AAD ne correspondent pas. */
    @Throws(AEADBadTagException::class)
    fun decrypt(ciphertext: ByteArray, key: ByteArray, nonce: ByteArray, aad: ByteArray = ByteArray(0)): ByteArray {
        require(key.size == KEY_BYTES && nonce.size == NONCE_BYTES) { "clé ou nonce invalide" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
        if (aad.isNotEmpty()) cipher.updateAAD(aad)
        return cipher.doFinal(ciphertext)
    }
}
