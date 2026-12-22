package com.spiritua.tessera.moderation

import com.spiritua.tessera.R
import com.spiritua.tessera.i18n.Tr
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Rescellement des preuves d'un signalement pour la clé publique de MODÉRATION (X25519, 32 octets).
 * Format volontairement simple et standard, pour que l'outil hors ligne de Boris l'ouvre avec
 * n'importe quelle bibliothèque (tools/moderation/ouvrir_signalement.py, « cryptography ») :
 *
 *   sortie = "TSV1" ‖ k (8) ‖ eph (32) ‖ nonce (12) ‖ AES-256-GCM(clé, nonce, clair, aad)
 *   k      = 8 premiers octets de SHA-256(clé publique de modération)   (repère de rotation)
 *   clé    = HKDF-SHA256(ikm = X25519(eph, modération), sel = eph ‖ modération,
 *                        info = "tessera/moderation/v1", 32 octets)
 *   aad    = "TSV1" ‖ k ‖ eph
 *   clair  = JSON des preuves ‖ 0x80 ‖ 0x00… : la sortie tombe EXACTEMENT sur une des tailles
 *            autorisées par les règles (16, 64, 256 ou 768 Kio) : la taille ne trahit presque rien.
 *
 * L'accord X25519 est injecté ([Agreement]) : libsignal sur Android, JDK (XDH) dans les tests JVM.
 */
class EvidenceSealer(private val agreement: Agreement) {

    interface Agreement {
        /** Paire éphémère : (privée opaque, publique brute de 32 octets). */
        fun generate(): Pair<Any, ByteArray>
        /** Secret partagé X25519 (32 octets) entre la privée éphémère et une publique brute. */
        fun agree(privateKey: Any, peerPublic: ByteArray): ByteArray
    }

    fun seal(moderationPublic: ByteArray, plain: ByteArray, sizes: IntArray = SIZES): ByteArray {
        require(moderationPublic.size == 32) { "clé de modération : 32 octets" }
        val target = sizes.firstOrNull { it - OVERHEAD >= plain.size + 1 } ?: throw IllegalArgumentException(Tr.s(R.string.preuves_trop_volumineuses))
        val padded = ByteArray(target - OVERHEAD)
        plain.copyInto(padded)
        padded[plain.size] = 0x80.toByte()
        val (priv, eph) = agreement.generate()
        require(eph.size == 32)
        val shared = agreement.agree(priv, moderationPublic)
        val kid = keyId(moderationPublic)
        val key = hkdf(shared, eph + moderationPublic, INFO.toByteArray(Charsets.UTF_8), 32)
        shared.fill(0)
        val nonce = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val header = MAGIC + kid + eph
        val ct = try {
            Cipher.getInstance("AES/GCM/NoPadding").run {
                init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
                updateAAD(header)
                doFinal(padded)
            }
        } finally {
            key.fill(0)
            padded.fill(0)
        }
        val out = header + nonce + ct
        check(out.size == target) { "taille inattendue" }
        return out
    }

    /** Ouverture (outil de modération ; sert aux tests). [moderationPrivate] : privée opaque. */
    fun open(moderationPrivate: Any, moderationPublic: ByteArray, sealed: ByteArray): ByteArray {
        require(sealed.size > OVERHEAD && sealed.copyOfRange(0, 4).contentEquals(MAGIC)) { "format inconnu" }
        val kid = sealed.copyOfRange(4, 12)
        require(kid.contentEquals(keyId(moderationPublic))) { "autre clé de modération" }
        val eph = sealed.copyOfRange(12, 44)
        val nonce = sealed.copyOfRange(44, 56)
        val shared = agreement.agree(moderationPrivate, eph)
        val key = hkdf(shared, eph + moderationPublic, INFO.toByteArray(Charsets.UTF_8), 32)
        val padded = Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            updateAAD(sealed.copyOfRange(0, 44))
            doFinal(sealed, 56, sealed.size - 56)
        }
        var i = padded.size - 1
        while (i >= 0 && padded[i] == 0.toByte()) i--
        require(i >= 0 && padded[i] == 0x80.toByte()) { "remplissage invalide" }
        return padded.copyOfRange(0, i)
    }

    companion object {
        val MAGIC = "TSV1".toByteArray(Charsets.US_ASCII)
        const val INFO = "tessera/moderation/v1"
        /** En-tête (4 + 8 + 32 + 12) + étiquette GCM (16). */
        const val OVERHEAD = 4 + 8 + 32 + 12 + 16
        /** Tailles autorisées par les règles (reports.ev). */
        val SIZES = intArrayOf(16_384, 65_536, 262_144, 786_432)

        fun keyId(moderationPublic: ByteArray): ByteArray =
            MessageDigest.getInstance("SHA-256").digest(moderationPublic).copyOfRange(0, 8)

        /** HKDF-SHA256 (RFC 5869), extraction + expansion. */
        fun hkdf(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(salt, "HmacSHA256"))
            val prk = mac.doFinal(ikm)
            mac.init(SecretKeySpec(prk, "HmacSHA256"))
            val out = ByteArray(length)
            var t = ByteArray(0)
            var pos = 0
            var counter = 1
            while (pos < length) {
                mac.update(t)
                mac.update(info)
                mac.update(counter.toByte())
                t = mac.doFinal()
                val n = minOf(t.size, length - pos)
                t.copyInto(out, pos, 0, n)
                pos += n
                counter++
            }
            prk.fill(0)
            return out
        }
    }
}
