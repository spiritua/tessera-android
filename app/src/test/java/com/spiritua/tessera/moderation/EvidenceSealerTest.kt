package com.spiritua.tessera.moderation

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.spec.X509EncodedKeySpec
import javax.crypto.AEADBadTagException
import javax.crypto.KeyAgreement

/** Accord X25519 du JDK (le téléphone utilise libsignal ; même courbe, même format brut). SunEC est nommé : Robolectric ajoute ses propres fournisseurs à la JVM. */
object JdkAgreement : EvidenceSealer.Agreement {
    private val prefix = byteArrayOf(0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x6e, 0x03, 0x21, 0x00)
    fun raw(pub: java.security.PublicKey): ByteArray = pub.encoded.copyOfRange(pub.encoded.size - 32, pub.encoded.size)
    override fun generate(): Pair<Any, ByteArray> {
        val kp = KeyPairGenerator.getInstance("X25519", "SunEC").generateKeyPair()
        return kp.private to raw(kp.public)
    }
    override fun agree(privateKey: Any, peerPublic: ByteArray): ByteArray {
        val pub = KeyFactory.getInstance("X25519", "SunEC").generatePublic(X509EncodedKeySpec(prefix + peerPublic))
        return KeyAgreement.getInstance("X25519", "SunEC").run { init(privateKey as PrivateKey); doPhase(pub, true); generateSecret() }
    }
}

class EvidenceSealerTest {
    private val sealer = EvidenceSealer(JdkAgreement)
    private val mod = KeyPairGenerator.getInstance("X25519", "SunEC").generateKeyPair()
    private val modPub = JdkAgreement.raw(mod.public)

    @Test fun roundTripAndFixedSizes() {
        val plain = "{\"preuves\":\"message de harcèlement\"}".toByteArray()
        val sealed = sealer.seal(modPub, plain)
        assertEquals(16_384, sealed.size)
        assertArrayEquals(plain, sealer.open(mod.private, modPub, sealed))
        assertEquals(65_536, sealer.seal(modPub, ByteArray(20_000) { 1 }).size)
        assertEquals(786_432, sealer.seal(modPub, ByteArray(700_000) { 1 }).size)
    }

    @Test fun keyIdIsCarried() {
        val sealed = sealer.seal(modPub, byteArrayOf(1, 2, 3))
        assertArrayEquals(EvidenceSealer.keyId(modPub), sealed.copyOfRange(4, 12))
        assertTrue(sealed.copyOfRange(0, 4).contentEquals("TSV1".toByteArray()))
    }

    @Test(expected = AEADBadTagException::class)
    fun tamperingIsDetected() {
        val sealed = sealer.seal(modPub, byteArrayOf(1, 2, 3))
        sealed[100] = (sealed[100].toInt() xor 1).toByte()
        sealer.open(mod.private, modPub, sealed)
    }

    @Test(expected = IllegalArgumentException::class)
    fun tooLargeIsRefused() {
        sealer.seal(modPub, ByteArray(800_000))
    }

    @Test fun hkdfMatchesRfc5869Case1() {
        val ikm = ByteArray(22) { 0x0b }
        val salt = ByteArray(13) { it.toByte() }
        val info = ByteArray(10) { (0xf0 + it).toByte() }
        val okm = EvidenceSealer.hkdf(ikm, salt, info, 42)
        val expected = "3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865"
        assertEquals(expected, okm.joinToString("") { "%02x".format(it) })
    }
}
