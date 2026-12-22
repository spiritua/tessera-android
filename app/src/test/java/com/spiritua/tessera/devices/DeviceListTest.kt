package com.spiritua.tessera.devices

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.PublicKey
import java.security.Signature

/**
 * Liste d'appareils signée : on simule XEdDSA par Ed25519 (JDK) ; seule compte la logique de
 * vérification (signature, uid, version, anti-retour arrière, forme).
 */
class DeviceListTest {
    private val kp = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
    private val other = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
    /** « Clé d'identité » de 33 octets : 1 octet de type + 32 octets (on retrouve la clé JDK par table). */
    private val accountIk = ByteArray(33) { 5 }
    private val strangerIk = ByteArray(33) { 6 }
    private val keys = mapOf(accountIk.toList() to kp.public, strangerIk.toList() to other.public)

    private fun sign(priv: PrivateKey, msg: ByteArray): ByteArray =
        Signature.getInstance("Ed25519").run { initSign(priv); update(msg); sign() }

    private val verifier: (ByteArray, ByteArray, ByteArray) -> Boolean = { ik, msg, sig ->
        val pub: PublicKey = keys[ik.toList()] ?: error("clé inconnue")
        Signature.getInstance("Ed25519").run { initVerify(pub); update(msg); verify(sig) }
    }

    private val tablet = ByteArray(33) { 9 }
    private fun list(v: Long, devices: Map<Int, ByteArray> = mapOf(2 to tablet), uid: String = "alice000001") =
        DeviceList.encode(uid, v, 1_000L, devices)

    @Test fun validListIsAccepted() {
        val l = list(3)
        val r = DeviceList.verify("alice000001", l, sign(kp.private, DeviceList.signedMessage(l)), 3, accountIk, 2, verifier)
        assertTrue(r is DeviceList.Verdict.Valid)
        assertTrue((r as DeviceList.Verdict.Valid).devices[2]!!.contentEquals(tablet))
    }

    @Test fun phantomDeviceWithoutSignatureIsRejected() {
        // Le serveur (ou un voleur du compte) ajoute un appareil : il ne peut pas signer.
        val l = list(4, mapOf(2 to tablet, 3 to ByteArray(33) { 1 }))
        assertEquals(DeviceList.Verdict.BadSignature, DeviceList.verify("alice000001", l, ByteArray(64), 4, accountIk, 3, verifier))
        val forged = sign(other.private, DeviceList.signedMessage(l))
        assertEquals(DeviceList.Verdict.BadSignature, DeviceList.verify("alice000001", l, forged, 4, accountIk, 3, verifier))
    }

    @Test fun signatureWithoutDomainIsRejected() {
        val l = list(3)
        assertEquals(DeviceList.Verdict.BadSignature, DeviceList.verify("alice000001", l, sign(kp.private, l), 3, accountIk, 0, verifier))
    }

    @Test fun tamperedListIsRejected() {
        val l = list(3)
        val sig = sign(kp.private, DeviceList.signedMessage(l))
        val t = l.copyOf().also { it[it.size - 3] = (it[it.size - 3].toInt() xor 1).toByte() }
        assertEquals(DeviceList.Verdict.BadSignature, DeviceList.verify("alice000001", t, sig, 3, accountIk, 0, verifier))
    }

    @Test fun listOfAnotherAccountOrVersionMismatchIsRejected() {
        val l = list(3, uid = "eve0000001")
        val sig = sign(kp.private, DeviceList.signedMessage(l))
        assertEquals(DeviceList.Verdict.Malformed, DeviceList.verify("alice000001", l, sig, 3, accountIk, 0, verifier))
        val l2 = list(3)
        val sig2 = sign(kp.private, DeviceList.signedMessage(l2))
        assertEquals(DeviceList.Verdict.Malformed, DeviceList.verify("alice000001", l2, sig2, 9, accountIk, 0, verifier))
    }

    @Test fun replayedOldListIsRollback() {
        // Une ancienne liste (appareil révoqué depuis) rejouée par le serveur.
        val old = list(2)
        val r = DeviceList.verify("alice000001", old, sign(kp.private, DeviceList.signedMessage(old)), 2, accountIk, 5, verifier)
        assertEquals(DeviceList.Verdict.Rollback(5, 2), r)
    }

    @Test fun freeIdAndLimits() {
        assertEquals(2, DeviceList.freeId(emptySet()))
        assertEquals(4, DeviceList.freeId(setOf(2, 3, 5)))
        assertNull(DeviceList.freeId(setOf(2, 3, 4, 5)))
    }

    @Test(expected = IllegalArgumentException::class)
    fun primaryIdCannotBeListed() {
        DeviceList.encode("alice000001", 1, 0, mapOf(1 to tablet))
    }
}
