package com.spiritua.tessera.transport

import com.spiritua.tessera.domain.Expiry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PurgeLedgerTest {
    private val bid = "AAAAAAAAAAAAAAAAAAAAAA"
    private val gid = "BBBBBBBBBBBBBBBBBBBBBB"

    private fun ledger(): Pair<PurgeLedger, () -> String?> {
        var mem: String? = null
        return PurgeLedger({ mem }, { mem = it }) to { mem }
    }

    @Test fun dueOnlyAfterExpiryPlusGrace() {
        val (l, _) = ledger()
        l.addBlob(bid, 3, expMs = 1_000_000)
        assertTrue(l.due(PurgeLedger.Kind.BLOB, 1_000_000).isEmpty())
        assertTrue(l.due(PurgeLedger.Kind.BLOB, 1_000_000 + PurgeLedger.GRACE_MS - 1).isEmpty())
        assertEquals(1, l.due(PurgeLedger.Kind.BLOB, 1_000_000 + PurgeLedger.GRACE_MS).size)
        assertTrue(l.due(PurgeLedger.Kind.GRANT, Long.MAX_VALUE / 2).isEmpty())
    }

    @Test fun persistsAcrossInstances() {
        var mem: String? = null
        val a = PurgeLedger({ mem }, { mem = it })
        a.addBlob(bid, 2, 10)
        a.addGrant(gid, 20)
        val b = PurgeLedger({ mem }, { mem = it })
        assertEquals(2, b.size())
        val e = b.due(PurgeLedger.Kind.BLOB, 10 + PurgeLedger.GRACE_MS).single()
        assertEquals(2, e.chunks)
        b.done(e)
        assertEquals(1, PurgeLedger({ mem }, { mem = it }).size())
    }

    @Test fun dropsAfterMaxFailures() {
        val (l, _) = ledger()
        l.addGrant(gid, 0)
        repeat(PurgeLedger.MAX_FAILURES - 1) {
            l.failed(l.due(PurgeLedger.Kind.GRANT, PurgeLedger.GRACE_MS).single())
            assertEquals(1, l.size())
        }
        l.failed(l.due(PurgeLedger.Kind.GRANT, PurgeLedger.GRACE_MS).single())
        assertEquals(0, l.size())
    }

    @Test fun rejectsInvalidIds() {
        val (l, _) = ledger()
        assertTrue(runCatching { l.addBlob("../mail/x", 1, 0) }.isFailure)
        assertTrue(runCatching { l.addBlob(bid, 0, 0) }.isFailure)
        assertTrue(runCatching { l.addBlob(bid, Schema.MAX_CHUNKS + 1, 0) }.isFailure)
        // Ligne corrompue ou chemin injecté : ignorée au chargement.
        val (_, list) = PurgeLedger.decode("5\nb|../x|1|0|0\nz|$bid|1|0|0\nb|$bid|2|7|1")
        assertEquals(1, list.size)
        assertEquals(PurgeLedger.Entry(PurgeLedger.Kind.BLOB, bid, 2, 7, 1), list[0])
    }

    @Test fun throttle() {
        val (l, _) = ledger()
        assertTrue(l.tryStart(1_000, 500))
        assertFalse(l.tryStart(1_200, 500))
        assertTrue(l.tryStart(1_500, 500))
        assertTrue(l.tryStart(1_600, 0))
    }

    @Test fun blobPathsChunksThenHeader() {
        val p = PurgeLedger.blobPaths(bid, 3)
        assertEquals(listOf("blobs/$bid/c/0", "blobs/$bid/c/1", "blobs/$bid/c/2", "blobs/$bid"), p)
        assertTrue(PurgeLedger.blobPaths(bid, Schema.MAX_CHUNKS).size <= PurgeLedger.MAX_BATCH)
    }

    @Test fun batchesAtMost500() {
        val parts = PurgeLedger.batches((1..1234).toList())
        assertEquals(listOf(500, 500, 234), parts.map { it.size })
        assertTrue(runCatching { PurgeLedger.batches(listOf(1), 501) }.isFailure)
    }

    @Test fun inboxCutoffAfter24hPlusGrace() {
        val now = 100L * Expiry.LIFETIME_MS
        assertEquals(now - Expiry.LIFETIME_MS - PurgeLedger.GRACE_MS, PurgeLedger.inboxCutoffMs(now))
    }
}
