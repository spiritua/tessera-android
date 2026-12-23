package com.spiritua.tessera.messaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Quarantaine des messages signés par une clé non acceptée (AUD-08). */
class QuarantineTest {
    private var disk: String? = null
    private val q = Quarantine({ disk }, { disk = it })
    private fun e(id: String, from: String = "bob", ik: String = "NEW", at: Long = 1_000L) = Quarantine.Entry(from, ik, id, at, "c-$id")

    @Test fun heldUntilAcceptedThenReleasedInOrder() {
        assertTrue(q.add(e("m2", at = 2_000)))
        assertTrue(q.add(e("m1", at = 1_000)))
        assertFalse(q.add(e("m1"))) // doublon
        assertEquals(2, q.count("bob"))
        assertEquals(mapOf("bob" to 2), q.counts.value)
        // Persistance : une nouvelle instance relit le même contenu.
        assertEquals(2, Quarantine({ disk }, { disk = it }).count("bob"))
        val out = q.release("bob", "NEW")
        assertEquals(listOf("m1", "m2"), out.map { it.id })
        assertEquals(0, q.count("bob"))
    }

    @Test fun onlyTheAcceptedKeyIsReplayed() {
        q.add(e("a", ik = "EVIL"))
        q.add(e("b", ik = "NEW"))
        q.add(e("c", from = "carol", ik = "X"))
        assertEquals(listOf("b"), q.release("bob", "NEW").map { it.id })
        assertEquals(0, q.count("bob")) // l'élément d'une autre clé est détruit
        assertEquals(1, q.count("carol"))
    }

    @Test fun dropAndPurge24h() {
        q.add(e("old", at = 0L))
        q.add(e("new", at = 23L * 3_600_000))
        q.add(e("x", from = "carol"))
        assertEquals(1, q.drop("carol"))
        val now = 24L * 3_600_000 + 1
        assertEquals(1, q.purge(now))
        assertTrue(q.contains("new"))
        assertFalse(q.contains("old"))
    }

    @Test fun perSenderCapEvictsOldest() {
        for (i in 0 until Quarantine.MAX_PER_SENDER + 5) q.add(e("m$i", at = i.toLong()))
        assertEquals(Quarantine.MAX_PER_SENDER, q.count("bob"))
        assertFalse(q.contains("m0"))
        assertTrue(q.contains("m${Quarantine.MAX_PER_SENDER + 4}"))
    }

    @Test fun corruptedStorageIsEmpty() {
        disk = "{pas du json"
        assertEquals(0, q.count("bob"))
        q.clear()
        assertEquals(0, q.count("bob"))
    }
}
