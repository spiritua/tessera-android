package com.spiritua.tessera.circles

import com.spiritua.tessera.crypto.Shamir
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom
import javax.crypto.AEADBadTagException

/**
 * Attaques côté téléphone (ce que les règles serveur ne peuvent pas voir) :
 * réponse de défi falsifiée, rejeu ou falsification de part Shamir, exemplaire de groupe détourné,
 * contenu partagé modifié après l'accord.
 */
class CirclesAttackTest {
    private val now = 1_800_000_000_000L

    // ================================================================== Messages de Cercle

    @Test fun groupEnvelopeRoundTrip() {
        val order = listOf("alice", "bob", "carol")
        val slots = mapOf("bob" to ByteArray(1024) { 1 }, "carol" to ByteArray(1024) { 2 })
        val env = GroupEnvelope.pack(order, slots, "alice", 1024)
        assertEquals(3 * 1024, env.size)
        assertArrayEquals(slots["bob"], GroupEnvelope.slotFor(env, order, 1024, "bob"))
        assertArrayEquals(slots["carol"], GroupEnvelope.slotFor(env, order, 1024, "carol"))
        // Mon propre emplacement n'est pas une copie d'un autre exemplaire (aléa).
        assertFalse(GroupEnvelope.slotFor(env, order, 1024, "alice")!!.contentEquals(slots["bob"]))
    }

    @Test fun excludedOrOutsiderHasNoSlot() {
        val order = listOf("alice", "bob", "carol")
        val env = GroupEnvelope.pack(order, mapOf("bob" to ByteArray(256), "carol" to ByteArray(256)), "alice", 256)
        assertNull("exclu (absent de r)", GroupEnvelope.slotFor(env, order, 256, "eve"))
        assertNull("taille incohérente", GroupEnvelope.slotFor(env.copyOf(env.size + 1), order, 256, "bob"))
        assertNull("palier inconnu", GroupEnvelope.slotFor(env, order, 300, "bob"))
        assertNull("uid en double", GroupEnvelope.slotFor(ByteArray(4 * 256), order + "bob", 256, "bob"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun slotsMustShareOneSize() {
        GroupEnvelope.pack(listOf("a", "b", "c"), mapOf("b" to ByteArray(1024), "c" to ByteArray(4096)), "a", 1024)
    }

    @Test fun circleSize() {
        assertTrue(CircleRules.canCreate(listOf("b", "c"), "a"))
        assertTrue(CircleRules.canCreate(listOf("b", "c", "d", "e", "f", "g", "h"), "a"))
        assertFalse("2 personnes", CircleRules.canCreate(listOf("b"), "a"))
        assertFalse("9 personnes", CircleRules.canCreate(listOf("b", "c", "d", "e", "f", "g", "h", "i"), "a"))
        assertFalse("doublon", CircleRules.canCreate(listOf("b", "b"), "a"))
        assertFalse("soi-même", CircleRules.canCreate(listOf("a", "b"), "a"))
        assertFalse(CircleRules.canInvite(members = 5, invited = 2, adding = 2))
    }

    // ================================================================== Défi : réponse falsifiée

    private val sent = ChallengeRules.Sent("d1", to = "lea", pieces = 20, sentAt = now - 60 * 60_000L, fromMe = true, solvedMs = null)

    @Test fun genuineResult() {
        assertEquals(ChallengeRules.Verdict.OK, ChallengeRules.checkResult(sent, "lea", 95_000, 20, now))
    }

    @Test fun forgedResults() {
        assertEquals("défi inconnu", ChallengeRules.Verdict.UNKNOWN, ChallengeRules.checkResult(null, "lea", 95_000, 20, now))
        assertEquals("un autre contact répond", ChallengeRules.Verdict.WRONG_SENDER, ChallengeRules.checkResult(sent, "eve", 95_000, 20, now))
        assertEquals("défi reçu, pas envoyé", ChallengeRules.Verdict.NOT_MINE, ChallengeRules.checkResult(sent.copy(fromMe = false), "lea", 95_000, 20, now))
        assertEquals("rejeu d'une réponse", ChallengeRules.Verdict.ALREADY, ChallengeRules.checkResult(sent.copy(solvedMs = 80_000), "lea", 10_000, 20, now))
        assertEquals("temps impossible", ChallengeRules.Verdict.IMPOSSIBLE_TIME, ChallengeRules.checkResult(sent, "lea", 1_000, 20, now))
        assertEquals("temps négatif", ChallengeRules.Verdict.IMPOSSIBLE_TIME, ChallengeRules.checkResult(sent, "lea", -5, 20, now))
        assertEquals("plus long que le temps écoulé", ChallengeRules.Verdict.IMPOSSIBLE_TIME, ChallengeRules.checkResult(sent, "lea", 3 * 3_600_000L, 20, now))
        assertEquals("autre difficulté", ChallengeRules.Verdict.IMPOSSIBLE_TIME, ChallengeRules.checkResult(sent, "lea", 95_000, 12, now))
        assertEquals("après 24 h", ChallengeRules.Verdict.EXPIRED, ChallengeRules.checkResult(sent.copy(sentAt = now - 25 * 3_600_000L), "lea", 95_000, 20, now))
    }

    @Test fun levels() {
        assertEquals(setOf(12, 20, 30), ChallengeRules.LEVELS.keys)
        assertFalse(ChallengeRules.LEVELS.getValue(20).third)
        assertTrue("rotation en difficile", ChallengeRules.LEVELS.getValue(30).third)
        ChallengeRules.LEVELS.forEach { (n, l) -> assertEquals(n, l.first * l.second) }
    }

    // ================================================================== Coffre : parts Shamir

    private val members = listOf("alice", "bob", "carol", "dave", "eve")
    private val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
    private val shares = Shamir.split(key, 5, 3)
    private val commits = shares.map { VaultCrypto.commitment(it) }
    private fun part(i: Int, oid: String = "o1", vid: String = "v1") = VaultRules.Part(vid, oid, i + 1, shares[i].encode())

    @Test fun genuinePartsOpenTheVault() {
        val env = VaultCrypto.seal(key, "7 · 4 · 1 · 9".toByteArray(), VaultCrypto.aad("v1", 1))
        assertTrue(env.size in intArrayOf(256, 1024, 4096, 16384, 65536))
        val got = mutableSetOf(1) // ma part (alice)
        for (i in listOf(1, 3)) {
            assertEquals(VaultRules.Verdict.OK, VaultRules.checkPart(part(i), members[i], "v1", "o1", members, commits, got))
            got += i + 1
        }
        val rebuilt = Shamir.combine(listOf(shares[0], shares[1], shares[3]))
        assertEquals("7 · 4 · 1 · 9", String(VaultCrypto.open(rebuilt, env, VaultCrypto.aad("v1", 1))))
    }

    @Test fun replayedPartFromAnotherOpeningIsRejected() {
        assertEquals(VaultRules.Verdict.WRONG_OPENING, VaultRules.checkPart(part(1, oid = "ancienne"), "bob", "v1", "o1", members, commits, setOf(1)))
        assertEquals(VaultRules.Verdict.WRONG_OPENING, VaultRules.checkPart(part(1, vid = "autre"), "bob", "v1", "o1", members, commits, setOf(1)))
    }

    @Test fun duplicatedPartIsRejected() {
        assertEquals(VaultRules.Verdict.DUPLICATE, VaultRules.checkPart(part(1), "bob", "v1", "o1", members, commits, setOf(1, 2)))
    }

    @Test fun stolenOrForgedPartIsRejected() {
        // Bob présente la part de Carol (volée) : abscisse qui n'est pas la sienne.
        assertEquals(VaultRules.Verdict.WRONG_INDEX, VaultRules.checkPart(part(2), "bob", "v1", "o1", members, commits, setOf(1)))
        // Bob falsifie sa propre part : l'engagement publié à la création ne correspond plus.
        val forged = shares[1].encode().also { it[5] = (it[5].toInt() xor 1).toByte() }
        assertEquals(VaultRules.Verdict.BAD_COMMITMENT, VaultRules.checkPart(VaultRules.Part("v1", "o1", 2, forged), "bob", "v1", "o1", members, commits, setOf(1)))
        // Un non-membre.
        assertEquals(VaultRules.Verdict.NOT_MEMBER, VaultRules.checkPart(part(1), "mallory", "v1", "o1", members, commits, setOf(1)))
    }

    @Test(expected = AEADBadTagException::class)
    fun twoSharesGiveAWrongKey() {
        val env = VaultCrypto.seal(key, "secret".toByteArray(), VaultCrypto.aad("v1", 1))
        VaultCrypto.open(Shamir.combine(listOf(shares[0], shares[1])), env, VaultCrypto.aad("v1", 1))
    }

    @Test(expected = AEADBadTagException::class)
    fun vaultContentBoundToItsId() {
        val env = VaultCrypto.seal(key, "secret".toByteArray(), VaultCrypto.aad("v1", 1))
        VaultCrypto.open(key, env, VaultCrypto.aad("v2", 1))
    }

    // ================================================================== Partage : empreinte

    @Test fun fingerprintBindsMessageAndContent() {
        val a = ShareFingerprint.of("mid1", "TEXT", "On se voit à 21 h")
        assertArrayEquals(a, ShareFingerprint.of("mid1", "TEXT", "On se voit à 21 h"))
        assertFalse("contenu modifié", a.contentEquals(ShareFingerprint.of("mid1", "TEXT", "On se voit à 22 h")))
        assertFalse("autre message", a.contentEquals(ShareFingerprint.of("mid2", "TEXT", "On se voit à 21 h")))
        assertFalse("autre type", a.contentEquals(ShareFingerprint.of("mid1", "IMAGE", "On se voit à 21 h")))
        // Pas d'ambiguïté de concaténation.
        assertFalse(ShareFingerprint.of("m", "IMAGE", "ab", "c").contentEquals(ShareFingerprint.of("m", "IMAGE", "a", "bc")))
        assertNotNull(ShareFingerprint.of("m", "IMAGE", null, null, null))
    }
}
