package com.spiritua.tessera.transport

import java.security.SecureRandom
import java.util.Base64

/** Identifiants aléatoires non devinables (128 bits, base64url : 22 caractères), servant de capacités. */
object Ids {
    private val random = SecureRandom()

    fun random(): String {
        val b = ByteArray(16)
        random.nextBytes(b)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b)
    }

    fun secret32(): ByteArray = ByteArray(32).also { random.nextBytes(it) }

    /** Conforme à idAlea() des règles : ^[A-Za-z0-9_-]{22,40}$ */
    fun isValid(id: String): Boolean = Regex("^[A-Za-z0-9_-]{22,40}$").matches(id)
}
