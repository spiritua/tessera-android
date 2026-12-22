package com.spiritua.tessera.security

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Clé maîtresse AES-256-GCM conservée dans l'Android Keystore (puce StrongBox si disponible).
 * Elle ne quitte jamais le matériel sécurisé : elle chiffre les fichiers locaux (magasin de clés
 * Signal, empreinte du code secret, réglages sensibles).
 */
object KeystoreVault {
    private const val PROVIDER = "AndroidKeyStore"
    private const val ALIAS = "tessera.master.v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128

    @Volatile var isStrongBoxBacked: Boolean = false
        private set

    private fun keyStore(): KeyStore = KeyStore.getInstance(PROVIDER).apply { load(null) }

    @Synchronized
    private fun masterKey(): SecretKey {
        val ks = keyStore()
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return generate(strongBox = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)
    }

    private fun generate(strongBox: Boolean): SecretKey {
        val builder = KeyGenParameterSpec.Builder(
            ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
        if (strongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            builder.setIsStrongBoxBacked(true)
        }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        return try {
            generator.init(builder.build())
            generator.generateKey().also { isStrongBoxBacked = strongBox }
        } catch (e: Exception) {
            // StrongBoxUnavailableException (API 28+) ou autre : repli sur le Keystore matériel classique (TEE).
            if (strongBox) generate(strongBox = false) else throw e
        }
    }

    /** Chiffre [plain] : sortie = IV (12 octets) || chiffré+tag. [aad] lie le chiffré à son usage. */
    fun encrypt(plain: ByteArray, aad: ByteArray? = null): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, masterKey())
        if (aad != null) cipher.updateAAD(aad)
        val ct = cipher.doFinal(plain)
        return cipher.iv + ct
    }

    fun decrypt(blob: ByteArray, aad: ByteArray? = null): ByteArray {
        require(blob.size > IV_BYTES) { "données chiffrées trop courtes" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            masterKey(),
            GCMParameterSpec(TAG_BITS, blob, 0, IV_BYTES),
        )
        if (aad != null) cipher.updateAAD(aad)
        return cipher.doFinal(blob, IV_BYTES, blob.size - IV_BYTES)
    }

    /** Efface la clé maîtresse (réinitialisation complète du compte sur ce téléphone). */
    fun destroy() {
        runCatching { keyStore().deleteEntry(ALIAS) }
    }
}
