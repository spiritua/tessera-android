package com.spiritua.tessera.crypto

import java.security.SecureRandom

/**
 * Partage de secret de Shamir sur GF(256) (polynôme 0x11B, comme AES) — « coffre à plusieurs clés ».
 *
 * Chaque octet du secret est le terme constant d'un polynôme aléatoire de degré k-1 ;
 * la part du membre x (1..n) est l'évaluation de ces polynômes en x.
 * Avec k parts, l'interpolation de Lagrange en 0 redonne le secret ; avec k-1 parts, le résultat
 * est indistinguable d'un octet aléatoire. Code pur Kotlin (testé en JVM).
 */
object Shamir {

    /** Une part : abscisse [x] (1..255) et ordonnées, une par octet du secret. */
    class Share(val x: Int, val y: ByteArray) {
        init {
            require(x in 1..255) { "abscisse hors limites" }
        }

        fun encode(): ByteArray = byteArrayOf(x.toByte()) + y

        companion object {
            fun decode(bytes: ByteArray): Share {
                require(bytes.size >= 2) { "part trop courte" }
                return Share(bytes[0].toInt() and 0xFF, bytes.copyOfRange(1, bytes.size))
            }
        }
    }

    private val EXP = IntArray(512)
    private val LOG = IntArray(256)

    init {
        // Générateur 3 pour le polynôme 0x11B.
        var x = 1
        for (i in 0 until 255) {
            EXP[i] = x
            LOG[x] = i
            x = x xor (x shl 1) xor (if (x and 0x80 != 0) 0x11B else 0)
            x = x and 0xFF
        }
        for (i in 255 until 512) EXP[i] = EXP[i - 255]
    }

    internal fun mul(a: Int, b: Int): Int =
        if (a == 0 || b == 0) 0 else EXP[LOG[a] + LOG[b]]

    internal fun div(a: Int, b: Int): Int {
        require(b != 0) { "division par zéro dans GF(256)" }
        return if (a == 0) 0 else EXP[LOG[a] + 255 - LOG[b]]
    }

    /**
     * Découpe [secret] en [n] parts dont [k] suffisent.
     * @throws IllegalArgumentException si 2 <= k <= n <= 255 n'est pas respecté.
     */
    fun split(secret: ByteArray, n: Int, k: Int, random: SecureRandom = SecureRandom()): List<Share> {
        require(secret.isNotEmpty()) { "secret vide" }
        require(k in 2..n && n <= 255) { "paramètres invalides : k=$k n=$n" }
        val ys = Array(n) { ByteArray(secret.size) }
        val coeffs = IntArray(k)
        val rnd = ByteArray(k - 1)
        for (byteIndex in secret.indices) {
            coeffs[0] = secret[byteIndex].toInt() and 0xFF
            random.nextBytes(rnd)
            for (j in 1 until k) coeffs[j] = rnd[j - 1].toInt() and 0xFF
            for (shareIndex in 0 until n) {
                val x = shareIndex + 1
                // Horner : a0 + x(a1 + x(a2 + ...))
                var acc = 0
                for (j in k - 1 downTo 0) acc = mul(acc, x) xor coeffs[j]
                ys[shareIndex][byteIndex] = acc.toByte()
            }
        }
        rnd.fill(0)
        coeffs.fill(0)
        return List(n) { Share(it + 1, ys[it]) }
    }

    /** Reconstitue le secret à partir d'au moins k parts distinctes (interpolation de Lagrange en 0). */
    fun combine(shares: List<Share>): ByteArray {
        require(shares.size >= 2) { "il faut au moins 2 parts" }
        val len = shares[0].y.size
        require(shares.all { it.y.size == len }) { "parts de longueurs différentes" }
        require(shares.map { it.x }.toSet().size == shares.size) { "parts en double" }
        val out = ByteArray(len)
        for (byteIndex in 0 until len) {
            var acc = 0
            for (i in shares.indices) {
                val xi = shares[i].x
                var num = 1
                var den = 1
                for (j in shares.indices) {
                    if (i == j) continue
                    val xj = shares[j].x
                    num = mul(num, xj)          // (0 - xj) = xj dans GF(2^8)
                    den = mul(den, xi xor xj)   // (xi - xj) = xi xor xj
                }
                val yi = shares[i].y[byteIndex].toInt() and 0xFF
                acc = acc xor mul(yi, div(num, den))
            }
            out[byteIndex] = acc.toByte()
        }
        return out
    }
}
