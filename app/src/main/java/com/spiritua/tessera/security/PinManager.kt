package com.spiritua.tessera.security

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Code secret (6 chiffres minimum). Seule une empreinte PBKDF2-HMAC-SHA256 salée est gardée,
 * elle-même chiffrée par la clé matérielle (via [EncryptedFileStore]).
 * Après 5 erreurs, attente croissante (30 s, 60 s, 120 s…).
 */
class PinManager(private val store: EncryptedFileStore, private val clock: () -> Long = System::currentTimeMillis) {

    val isSet: Boolean get() = store.contains(K_HASH)

    fun setPin(pin: String) {
        require(isValid(pin)) { "code invalide" }
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        store.put(K_SALT, salt)
        store.put(K_HASH, derive(pin, salt))
        store.putInt(K_FAILS, 0)
        store.remove(K_LOCKED_UNTIL)
    }

    /** Oublie le code (effacement local total). */
    fun clear() = store.wipe()

    sealed interface Result {
        data object Ok : Result
        data class Wrong(val attemptsBeforeWait: Int) : Result
        data class Wait(val seconds: Int) : Result
    }

    fun verify(pin: String): Result {
        val now = clock()
        val lockedUntil = store.getString(K_LOCKED_UNTIL)?.toLongOrNull() ?: 0L
        if (now < lockedUntil) return Result.Wait(((lockedUntil - now + 999) / 1000).toInt())
        val salt = store.get(K_SALT) ?: return Result.Wrong(MAX_FREE)
        val expected = store.get(K_HASH) ?: return Result.Wrong(MAX_FREE)
        val ok = MessageDigest.isEqual(derive(pin, salt), expected)
        if (ok) {
            store.putInt(K_FAILS, 0)
            store.remove(K_LOCKED_UNTIL)
            return Result.Ok
        }
        val fails = (store.getInt(K_FAILS) ?: 0) + 1
        store.putInt(K_FAILS, fails)
        return if (fails >= MAX_FREE) {
            val waitS = 30 shl (fails - MAX_FREE).coerceAtMost(6)
            store.putString(K_LOCKED_UNTIL, (now + waitS * 1000L).toString())
            Result.Wait(waitS)
        } else {
            Result.Wrong(MAX_FREE - fails)
        }
    }

    private fun derive(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, ITERATIONS, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    companion object {
        const val MIN_LENGTH = 6
        private const val MAX_FREE = 5
        private const val ITERATIONS = 120_000
        private const val K_SALT = "pin.salt"
        private const val K_HASH = "pin.hash"
        private const val K_FAILS = "pin.fails"
        private const val K_LOCKED_UNTIL = "pin.lockedUntil"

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
