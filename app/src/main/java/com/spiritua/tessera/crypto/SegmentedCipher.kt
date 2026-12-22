package com.spiritua.tessera.crypto

import java.io.InputStream
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * AES-256-GCM « par segments » (vidéo scellée) : le clair est découpé en segments de [SEGMENT] octets,
 * chacun chiffré et authentifié séparément, pour pouvoir DÉCHIFFRER À LA VOLÉE n'importe quel endroit
 * (lecture, avance rapide) sans jamais reconstituer tout le clair en mémoire ni sur disque.
 *
 * Segment i : nonce = nonce de base XOR i (4 derniers octets, gros-boutiste) ;
 *             AAD   = aad ‖ i (4 octets) ‖ drapeau « dernier » (1 octet).
 * La taille du clair voyage dans le contenu scellé (Signal) : le nombre de segments en découle,
 * donc un segment retiré, ajouté, déplacé ou tronqué fait échouer l'authentification.
 * Clé neuve par message (jamais réutilisée), nonce de base aléatoire.
 */
object SegmentedCipher {
    const val SEGMENT = 64 * 1024
    const val TAG = 16
    const val CT_SEGMENT = SEGMENT + TAG
    private const val TAG_BITS = 128
    private val random = SecureRandom()

    fun segments(plainSize: Long): Int {
        require(plainSize >= 0)
        return maxOf(1L, (plainSize + SEGMENT - 1) / SEGMENT).toInt()
    }

    fun ciphertextSize(plainSize: Long): Long = plainSize + segments(plainSize).toLong() * TAG

    /** Taille du clair du segment [index]. */
    fun plainSegmentSize(index: Int, plainSize: Long): Int {
        val n = segments(plainSize)
        require(index in 0 until n)
        return if (index < n - 1) SEGMENT else (plainSize - (n - 1).toLong() * SEGMENT).toInt()
    }

    fun newNonce(): ByteArray = ByteArray(MediaCipher.NONCE_BYTES).also { random.nextBytes(it) }

    private fun nonceFor(base: ByteArray, index: Int): ByteArray {
        val n = base.copyOf()
        n[8] = (n[8].toInt() xor (index ushr 24)).toByte()
        n[9] = (n[9].toInt() xor (index ushr 16)).toByte()
        n[10] = (n[10].toInt() xor (index ushr 8)).toByte()
        n[11] = (n[11].toInt() xor index).toByte()
        return n
    }

    private fun aadFor(aad: ByteArray, index: Int, last: Boolean): ByteArray {
        val a = aad.copyOf(aad.size + 5)
        a[aad.size] = (index ushr 24).toByte()
        a[aad.size + 1] = (index ushr 16).toByte()
        a[aad.size + 2] = (index ushr 8).toByte()
        a[aad.size + 3] = index.toByte()
        a[aad.size + 4] = if (last) 1 else 0
        return a
    }

    /**
     * Chiffre [plainSize] octets lus dans [input] ; renvoie le chiffré complet (segments bout à bout).
     * Le tampon clair d'un segment est remis à zéro après usage.
     */
    fun encrypt(input: InputStream, plainSize: Long, key: ByteArray, baseNonce: ByteArray, aad: ByteArray): ByteArray {
        require(key.size == MediaCipher.KEY_BYTES && baseNonce.size == MediaCipher.NONCE_BYTES)
        val total = ciphertextSize(plainSize)
        require(total <= Int.MAX_VALUE)
        val out = ByteArray(total.toInt())
        val n = segments(plainSize)
        val buf = ByteArray(SEGMENT)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val spec = SecretKeySpec(key, "AES")
        var outPos = 0
        try {
            for (i in 0 until n) {
                val len = plainSegmentSize(i, plainSize)
                var read = 0
                while (read < len) {
                    val r = input.read(buf, read, len - read)
                    if (r < 0) throw IllegalStateException("Fichier plus court que prévu")
                    read += r
                }
                cipher.init(Cipher.ENCRYPT_MODE, spec, GCMParameterSpec(TAG_BITS, nonceFor(baseNonce, i)))
                cipher.updateAAD(aadFor(aad, i, i == n - 1))
                outPos += cipher.doFinal(buf, 0, len, out, outPos)
            }
            if (input.read() >= 0) throw IllegalStateException("Fichier plus long que prévu")
        } finally {
            buf.fill(0)
        }
        return out
    }

    /**
     * Déchiffre le segment [index] de [ciphertext] dans [out] (taille ≥ [SEGMENT]) ; renvoie sa longueur.
     * @throws AEADBadTagException si le segment est altéré, déplacé ou si la taille annoncée est fausse.
     */
    @Throws(AEADBadTagException::class)
    fun decryptSegment(
        ciphertext: ByteArray,
        index: Int,
        plainSize: Long,
        key: ByteArray,
        baseNonce: ByteArray,
        aad: ByteArray,
        out: ByteArray,
    ): Int {
        val n = segments(plainSize)
        require(ciphertext.size.toLong() == ciphertextSize(plainSize)) { "Taille de chiffré inattendue" }
        val len = plainSegmentSize(index, plainSize)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonceFor(baseNonce, index)))
        cipher.updateAAD(aadFor(aad, index, index == n - 1))
        return cipher.doFinal(ciphertext, index * CT_SEGMENT, len + TAG, out, 0)
    }
}

/**
 * Lecture à accès aléatoire d'un clair chiffré par [SegmentedCipher] : un seul segment clair
 * en mémoire à la fois, effacé à chaque changement de segment et à [close].
 */
class SegmentedReader(
    private val ciphertext: ByteArray,
    val plainSize: Long,
    key: ByteArray,
    nonce: ByteArray,
    aad: ByteArray,
) : AutoCloseable {
    private val key = key.copyOf()
    private val nonce = nonce.copyOf()
    private val aad = aad.copyOf()
    private val segment = ByteArray(SegmentedCipher.SEGMENT)
    private var current = -1
    private var currentLen = 0
    @Volatile private var closed = false

    init {
        require(ciphertext.size.toLong() == SegmentedCipher.ciphertextSize(plainSize)) { "Taille de chiffré inattendue" }
    }

    /** Copie jusqu'à [length] octets du clair à partir de [position] ; -1 en fin de flux. */
    @Synchronized
    fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
        check(!closed) { "Lecteur fermé" }
        if (position >= plainSize) return -1
        if (length == 0) return 0
        val index = (position / SegmentedCipher.SEGMENT).toInt()
        if (index != current) {
            segment.fill(0)
            current = -1
            currentLen = SegmentedCipher.decryptSegment(ciphertext, index, plainSize, key, nonce, aad, segment)
            current = index
        }
        val inSeg = (position - index.toLong() * SegmentedCipher.SEGMENT).toInt()
        val n = minOf(length, currentLen - inSeg)
        System.arraycopy(segment, inSeg, buffer, offset, n)
        return n
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        segment.fill(0)
        key.fill(0)
        nonce.fill(0)
        current = -1
    }
}
