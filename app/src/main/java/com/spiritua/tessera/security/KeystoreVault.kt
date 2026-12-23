package com.spiritua.tessera.security

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import android.app.KeyguardManager
import android.content.Context
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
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

    // ------------------------------------------------------------------ Poivre du code (AUD-04)

    private const val PEPPER_ALIAS = "tessera.pepper.v1"
    private const val BIO_ALIAS = "tessera.bio.v1"

    /**
     * HMAC-SHA256 par une clé Keystore non extractible : mélangé à la dérivation du code, il rend
     * impossible toute recherche du code hors du téléphone (copie des fichiers, sauvegarde volée).
     * Utilisable seulement téléphone déverrouillé (Android 9+, si un verrouillage d'écran existe).
     */
    fun pepper(context: Context, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(pepperKey(context))
        return mac.doFinal(data)
    }

    @Synchronized
    private fun pepperKey(context: Context): SecretKey {
        (keyStore().getKey(PEPPER_ALIAS, null) as? SecretKey)?.let { return it }
        val secure = runCatching { context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true }.getOrDefault(false)
        fun gen(strongBox: Boolean, unlocked: Boolean): SecretKey {
            val b = KeyGenParameterSpec.Builder(PEPPER_ALIAS, KeyProperties.PURPOSE_SIGN)
                .setDigests(KeyProperties.DIGEST_SHA256)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                if (strongBox) b.setIsStrongBoxBacked(true)
                if (unlocked) b.setUnlockedDeviceRequired(true)
            }
            val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, PROVIDER)
            g.init(b.build())
            return g.generateKey()
        }
        val sb = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
        return runCatching { gen(sb, secure) }
            .recoverCatching { gen(false, secure) }
            .recoverCatching { gen(false, false) }
            .getOrThrow()
    }

    // ------------------------------------------------------------------ Biométrie (AUD-16)

    /**
     * Clé AES liée à la biométrie forte À CHAQUE USAGE (aucune durée de validité), invalidée dès
     * qu'une empreinte ou un visage est ajouté. Elle n'enveloppe que la clé du coffre local : la
     * biométrie déverrouille réellement une clé, elle n'est plus un simple événement d'interface.
     */
    @Suppress("DEPRECATION")
    @Synchronized
    fun bioKey(create: Boolean): SecretKey? {
        (keyStore().getKey(BIO_ALIAS, null) as? SecretKey)?.let { return it }
        if (!create) return null
        val b = KeyGenParameterSpec.Builder(BIO_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            b.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
        } else {
            b.setUserAuthenticationValidityDurationSeconds(-1)
        }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        g.init(b.build())
        return g.generateKey()
    }

    fun deleteBioKey() {
        runCatching { keyStore().deleteEntry(BIO_ALIAS) }
    }

    /** Efface la clé maîtresse (réinitialisation complète du compte sur ce téléphone). */
    fun destroy() {
        runCatching { keyStore().deleteEntry(ALIAS) }
        runCatching { keyStore().deleteEntry(PEPPER_ALIAS) }
        runCatching { keyStore().deleteEntry(BIO_ALIAS) }
    }
}
