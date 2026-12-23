package com.spiritua.tessera.security

import java.security.MessageDigest
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Code secret (6 chiffres minimum), AUD-04.
 *
 * - Le code n'est plus vérifié par une empreinte stockée : il OUVRE la clé du coffre local
 *   ([VaultKeys], KEK = HMAC_Keystore(PBKDF2(code))). Un code faux échoue au déchiffrement. Pas
 *   d'empreinte à attaquer hors ligne, et chaque essai passe par le Keystore du téléphone.
 * - Attente sur horloge monotone ([PinLockout]) : changer l'heure ne sert à rien.
 * - Installations antérieures : l'ancienne empreinte (PBKDF2 salé) est vérifiée une dernière fois,
 *   puis remplacée par l'enveloppe de la clé du coffre ([migrate] réécrit ensuite les magasins).
 */
class PinManager(
    private val store: EncryptedFileStore,
    val keys: VaultKeys,
    elapsed: () -> Long,
    bootId: () -> String,
) {
    private val lockout = PinLockout(
        load = { PinLockout.decode(store.getString(K_LOCKOUT)) },
        save = { store.putString(K_LOCKOUT, PinLockout.encode(it)) },
        elapsed = elapsed,
        bootId = bootId,
    )

    /** Réécrit les magasins sensibles en couche 2 (branché par AppContainer). */
    @Volatile var migrate: () -> Unit = {}

    val isSet: Boolean get() = keys.hasPinWrap || store.contains(K_HASH)

    /** Création du code : nouvelle clé du coffre, enveloppée par le code ; magasins réécrits. */
    fun setPin(pin: String) {
        require(isValid(pin)) { "code invalide" }
        keys.createWithPin(stretch(pin, keys.wrapSalt()))
        store.remove(K_HASH)
        store.remove(K_SALT)
        lockout.onSuccess()
        migrate()
        keys.markMigrated()
    }

    /** Oublie le code (effacement local total). */
    fun clear() {
        keys.forget()
        runCatching { KeystoreVault.deleteBioKey() }
        store.wipe()
    }

    sealed interface Result {
        data object Ok : Result
        data class Wrong(val attemptsBeforeWait: Int) : Result
        data class Wait(val seconds: Int) : Result
        /** Trop d'échecs avec l'effacement activé : l'appelant efface tout. */
        data object WipeRequired : Result
    }

    /**
     * @param wipeAfter seuil d'effacement choisi par l'utilisateur (0 = jamais).
     */
    fun verify(pin: String, wipeAfter: Int = 0): Result {
        val remaining = lockout.remainingMs()
        if (remaining > 0) return Result.Wait(((remaining + 999) / 1000).toInt())
        lockout.beginAttempt() // compté AVANT le calcul : tuer l'appli ne remet rien à zéro
        val ok = if (keys.hasPinWrap) {
            keys.unlockWithPin(stretch(pin, keys.wrapSalt()))
        } else {
            verifyLegacy(pin)
        }
        if (ok) {
            lockout.onSuccess()
            // Migration interrompue (appli tuée entre la création de la clé et la réécriture) : on la termine.
            if (keys.legacyAllowed()) { migrate(); keys.markMigrated() }
            return Result.Ok
        }
        if (lockout.shouldWipe(wipeAfter)) return Result.WipeRequired
        val wait = lockout.onFailure()
        return if (wait > 0) Result.Wait(((wait + 999) / 1000).toInt()) else Result.Wrong(lockout.freeLeft())
    }

    /** Ancienne empreinte : vérifiée, puis migration vers l'enveloppe de clé (une seule fois). */
    private fun verifyLegacy(pin: String): Boolean {
        val salt = store.get(K_SALT) ?: return false
        val expected = store.get(K_HASH) ?: return false
        if (!MessageDigest.isEqual(stretch(pin, salt), expected)) return false
        keys.createWithPin(stretch(pin, keys.wrapSalt()))
        migrate()
        keys.markMigrated()
        store.remove(K_HASH)
        store.remove(K_SALT)
        return true
    }

    fun fails(): Int = lockout.fails()

    private fun stretch(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, ITERATIONS, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    companion object {
        const val MIN_LENGTH = 6
        private const val ITERATIONS = 120_000
        private const val K_SALT = "pin.salt"
        private const val K_HASH = "pin.hash"
        private const val K_LOCKOUT = "pin.lockout"

        fun isValid(pin: String): Boolean = pin.length >= MIN_LENGTH && pin.all { it.isDigit() }

        /** Refuse les codes triviaux (000000, 123456…). */
        fun isWeak(pin: String): Boolean {
            if (pin.toSet().size == 1) return true
            val asc = "01234567890123456789"
            val desc = asc.reversed()
            return asc.contains(pin) || desc.contains(pin)
        }
    }
}
