package com.spiritua.tessera.moderation

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest
import java.security.SecureRandom

/** Engagement d'expéditeur (AUD-10). Signature simulée : SHA-512(clé ‖ message), 64 octets. */
class FrankingTest {
    private val rnd = SecureRandom()
    private fun key() = ByteArray(33).also { rnd.nextBytes(it) }
    private fun sign(k: ByteArray, m: ByteArray): ByteArray = MessageDigest.getInstance("SHA-512").digest(k + m)
    private val verifier: (ByteArray, ByteArray, ByteArray) -> Boolean = { k, m, s -> MessageDigest.isEqual(sign(k, m), s) }
    private val bobKey = key()
    private val eveKey = key()

    @Test fun genuineMessageVerifies() {
        val d = Franking.digest("text", "rendez-vous à 18 h", null)
        val (fk, sig) = Franking.create("bob", "alice", "c1", 42L, d) { sign(bobKey, it) }
        assertTrue(Franking.verify("bob", "alice", "c1", 42L, d, fk, sig, bobKey, verifier))
    }

    @Test fun reporterCannotForgeOrAlter() {
        val d = Franking.digest("text", "bonjour", null)
        val (fk, sig) = Franking.create("bob", "alice", "c1", 42L, d) { sign(bobKey, it) }
        // Texte modifié, autre destinataire, autre id, autre date, autre clé d'engagement : refus.
        assertFalse(Franking.verify("bob", "alice", "c1", 42L, Franking.digest("text", "insulte", null), fk, sig, bobKey, verifier))
        assertFalse(Franking.verify("bob", "carol", "c1", 42L, d, fk, sig, bobKey, verifier))
        assertFalse(Franking.verify("bob", "alice", "c2", 42L, d, fk, sig, bobKey, verifier))
        assertFalse(Franking.verify("bob", "alice", "c1", 43L, d, fk, sig, bobKey, verifier))
        assertFalse(Franking.verify("bob", "alice", "c1", 42L, d, ByteArray(32), sig, bobKey, verifier))
        // Message fabriqué par Alice « au nom de Bob » : signé avec une autre clé que celle de Bob.
        val forged = Franking.create("bob", "alice", "c9", 1L, Franking.digest("text", "faux", null)) { sign(eveKey, it) }
        assertFalse(Franking.verify("bob", "alice", "c9", 1L, Franking.digest("text", "faux", null), forged.first, forged.second, bobKey, verifier))
    }

    @Test fun mediaDigestBindsTheBytes() {
        val photo = ByteArray(1000).also { rnd.nextBytes(it) }
        val d = Franking.digest("image", null, Franking.sha256(photo))
        val (fk, sig) = Franking.create("bob", "alice", "m1", 7L, d) { sign(bobKey, it) }
        assertTrue(Franking.verify("bob", "alice", "m1", 7L, Franking.digest("image", null, Franking.sha256(photo.copyOf())), fk, sig, bobKey, verifier))
        photo[0] = (photo[0] + 1).toByte()
        assertFalse(Franking.verify("bob", "alice", "m1", 7L, Franking.digest("image", null, Franking.sha256(photo)), fk, sig, bobKey, verifier))
        // Le type compte aussi (fichier ≠ image).
        assertFalse(Franking.verify("bob", "alice", "m1", 7L, Franking.digest("file", null, Franking.sha256(photo)), fk, sig, bobKey, verifier))
    }

    @Test fun malformedInputsAreRefused() {
        val d = Franking.digest("text", "x", null)
        assertFalse(Franking.verify("bob", "alice", "c1", 1L, d, ByteArray(31), ByteArray(64), bobKey, verifier))
        assertFalse(Franking.verify("bob", "alice", "c1", 1L, d, ByteArray(32), ByteArray(63), bobKey, verifier))
        assertFalse(Franking.verify("bob", "alice", "c1", 1L, d, ByteArray(32), ByteArray(64), ByteArray(32), verifier))
        assertFalse(Franking.verify("bob", "alice", "c1", 1L, d, ByteArray(32), ByteArray(64), bobKey) { _, _, _ -> throw IllegalStateException() })
    }
}
