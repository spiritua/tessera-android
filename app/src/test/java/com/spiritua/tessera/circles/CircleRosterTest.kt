package com.spiritua.tessera.circles

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest
import java.security.SecureRandom

/** Composition de Cercle signée par le responsable (AUD-03). Signature simulée : SHA-512(clé ‖ message). */
class CircleRosterTest {
    private val rnd = SecureRandom()
    private fun key() = ByteArray(33).also { rnd.nextBytes(it) }
    private fun sign(k: ByteArray, m: ByteArray): ByteArray = MessageDigest.getInstance("SHA-512").digest(k + m)
    private val verifier: (ByteArray, ByteArray, ByteArray) -> Boolean = { k, m, s -> MessageDigest.isEqual(sign(k, m), s) }

    private val owner = "alice0"; private val ownerKey = key()
    private val bob = "bob000"; private val bobKey = key()
    private val carol = "carol0"; private val carolKey = key()
    private val eve = "eve000"; private val eveKey = key()

    private fun roster(v: Long, members: Map<String, ByteArray>, invited: Map<String, ByteArray> = emptyMap(), o: String = owner, cid: String = "cid123") =
        CircleRoster.encode(cid, o, v, 1_000L * v, members, invited)

    private fun check(bytes: ByteArray, sig: ByteArray, signer: ByteArray = ownerKey, floor: Long = 0, prev: ByteArray? = null) =
        CircleRoster.verify("cid123", bytes, sig, signer, floor, prev, verifier)

    @Test fun signedByOwnerIsAccepted() {
        val b = roster(1, mapOf(owner to ownerKey), mapOf(bob to bobKey, carol to carolKey))
        val v = check(b, sign(ownerKey, CircleRoster.signedMessage(b)))
        assertTrue(v is CircleRoster.Verdict.Valid)
        val r = (v as CircleRoster.Verdict.Valid).roster
        assertEquals(setOf(owner, bob, carol), r.authorized.keys)
        assertTrue(MessageDigest.isEqual(bobKey, r.authorized.getValue(bob)))
    }

    @Test fun serverOrOtherSignerIsRefused() {
        val b = roster(1, mapOf(owner to ownerKey, eve to eveKey))
        // Signée par Eve (ou par le serveur) : la clé épinglée du responsable ne la valide pas.
        assertEquals(CircleRoster.Verdict.BadSignature, check(b, sign(eveKey, CircleRoster.signedMessage(b))))
        assertEquals(CircleRoster.Verdict.BadSignature, check(b, ByteArray(64)))
        assertEquals(CircleRoster.Verdict.BadSignature, check(b, ByteArray(10)))
        // Sans séparation de domaine : refusée.
        assertEquals(CircleRoster.Verdict.BadSignature, check(b, sign(ownerKey, b)))
    }

    @Test fun phantomInsertedByServerIsNotRecipient() {
        val b = roster(2, mapOf(owner to ownerKey, bob to bobKey, carol to carolKey))
        val r = (check(b, sign(ownerKey, CircleRoster.signedMessage(b))) as CircleRoster.Verdict.Valid).roster
        val split = CircleRoster.split(listOf(owner, bob, eve, carol), r, bob)
        assertEquals(listOf(owner, carol), split.recipients)
        assertEquals(listOf(eve), split.unsigned)
    }

    @Test fun tamperedListIsRefused() {
        val b = roster(1, mapOf(owner to ownerKey, bob to bobKey))
        val sig = sign(ownerKey, CircleRoster.signedMessage(b))
        // Le serveur remplace la clé de Bob par la sienne : signature cassée.
        val forged = roster(1, mapOf(owner to ownerKey, bob to eveKey))
        assertEquals(CircleRoster.Verdict.BadSignature, check(forged, sig))
    }

    @Test fun versionFloorBlocksReplay() {
        val v1 = roster(1, mapOf(owner to ownerKey, bob to bobKey, eve to eveKey))
        val v2 = roster(2, mapOf(owner to ownerKey, bob to bobKey))
        val s1 = sign(ownerKey, CircleRoster.signedMessage(v1))
        val s2 = sign(ownerKey, CircleRoster.signedMessage(v2))
        assertTrue(check(v2, s2) is CircleRoster.Verdict.Valid)
        // Eve exclue en v2 : la v1 rejouée est refusée.
        assertEquals(CircleRoster.Verdict.Rollback(2, 1), check(v1, s1, floor = 2, prev = v2))
        // Même version, contenu différent : refusée ; identique : acceptée.
        val v2bis = roster(2, mapOf(owner to ownerKey, bob to bobKey, carol to carolKey))
        assertEquals(CircleRoster.Verdict.Rollback(2, 2), check(v2bis, sign(ownerKey, CircleRoster.signedMessage(v2bis)), floor = 2, prev = v2))
        assertTrue(check(v2, s2, floor = 2, prev = v2) is CircleRoster.Verdict.Valid)
    }

    @Test fun malformedListsAreRefused() {
        fun signed(b: ByteArray) = check(b, sign(ownerKey, CircleRoster.signedMessage(b)))
        // Autre Cercle.
        val other = roster(1, mapOf(owner to ownerKey), cid = "autre1")
        assertEquals(CircleRoster.Verdict.Malformed, signed(other))
        // Responsable absent, doublon, clé courte, statut inconnu (JSON forgé puis signé).
        val noOwner = """{"c":"cid123","o":"zed000","v":1,"t":1,"p":[{"u":"bob000","k":"${b64(bobKey)}","s":"m"}]}""".toByteArray()
        val dup = """{"c":"cid123","o":"alice0","v":1,"t":1,"p":[{"u":"alice0","k":"${b64(ownerKey)}","s":"m"},{"u":"alice0","k":"${b64(ownerKey)}","s":"i"}]}""".toByteArray()
        val short = """{"c":"cid123","o":"alice0","v":1,"t":1,"p":[{"u":"alice0","k":"${b64(ByteArray(8))}","s":"m"}]}""".toByteArray()
        val status = """{"c":"cid123","o":"alice0","v":1,"t":1,"p":[{"u":"alice0","k":"${b64(ownerKey)}","s":"x"}]}""".toByteArray()
        val v0 = """{"c":"cid123","o":"alice0","v":0,"t":1,"p":[{"u":"alice0","k":"${b64(ownerKey)}","s":"m"}]}""".toByteArray()
        for (b in listOf(noOwner, dup, short, status, v0)) assertEquals(CircleRoster.Verdict.Malformed, signed(b))
    }

    @Test fun handoverIsSignedByPreviousOwner() {
        // v3 : Alice passe la main à Bob (signée par Alice) ; v4 doit être signée par Bob.
        val v3 = roster(3, mapOf(owner to ownerKey, bob to bobKey, carol to carolKey), o = bob)
        val r3 = (check(v3, sign(ownerKey, CircleRoster.signedMessage(v3))) as CircleRoster.Verdict.Valid).roster
        val signer = CircleRoster.signerFor(r3)!!
        assertTrue(MessageDigest.isEqual(bobKey, signer))
        val v4 = roster(4, mapOf(bob to bobKey, carol to carolKey), o = bob)
        assertTrue(check(v4, sign(bobKey, CircleRoster.signedMessage(v4)), signer = signer, floor = 3, prev = v3) is CircleRoster.Verdict.Valid)
        assertEquals(CircleRoster.Verdict.BadSignature, check(v4, sign(ownerKey, CircleRoster.signedMessage(v4)), signer = signer, floor = 3, prev = v3))
    }

    @Test fun encodingIsCanonicalAndDiffDetectsChanges() {
        val a = CircleRoster.encode("cid123", owner, 1, 5, linkedMapOf(owner to ownerKey, bob to bobKey), emptyMap())
        val b = CircleRoster.encode("cid123", owner, 1, 5, linkedMapOf(bob to bobKey, owner to ownerKey), emptyMap())
        assertTrue(a.contentEquals(b))
        val r = CircleRoster.structure("cid123", a)!!
        assertFalse(CircleRoster.differs(r, listOf(bob, owner), emptyList()))
        assertTrue(CircleRoster.differs(r, listOf(bob, owner, eve), emptyList()))
        assertTrue(CircleRoster.differs(r, listOf(owner), listOf(bob)))
        assertTrue(CircleRoster.differs(null, listOf(owner), emptyList()))
    }

    private fun b64(b: ByteArray) = java.util.Base64.getEncoder().encodeToString(b)
}
