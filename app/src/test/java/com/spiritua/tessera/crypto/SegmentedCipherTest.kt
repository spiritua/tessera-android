package com.spiritua.tessera.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.Random
import javax.crypto.AEADBadTagException

class SegmentedCipherTest {
    private fun plain(n: Int) = ByteArray(n).also { Random(n.toLong()).nextBytes(it) }
    private val aad = "message-id".toByteArray()

    private fun roundTrip(size: Int) {
        val p = plain(size)
        val key = MediaCipher.newKey()
        val nonce = SegmentedCipher.newNonce()
        val ct = SegmentedCipher.encrypt(ByteArrayInputStream(p), size.toLong(), key, nonce, aad)
        assertEquals(SegmentedCipher.ciphertextSize(size.toLong()), ct.size.toLong())
        val r = SegmentedReader(ct, size.toLong(), key, nonce, aad)
        val out = ByteArray(size)
        var pos = 0
        while (pos < size) {
            val n = r.read(pos.toLong(), out, pos, minOf(7000, size - pos))
            pos += n
        }
        assertEquals(-1, r.read(size.toLong(), ByteArray(1), 0, 1))
        assertArrayEquals(p, out)
    }

    @Test fun allerRetour() {
        for (s in listOf(0, 1, 65535, 65536, 65537, 3 * 65536, 300_001)) roundTrip(s)
    }

    @Test fun accesAleatoire() {
        val p = plain(500_000)
        val key = MediaCipher.newKey(); val nonce = SegmentedCipher.newNonce()
        val ct = SegmentedCipher.encrypt(ByteArrayInputStream(p), p.size.toLong(), key, nonce, aad)
        val r = SegmentedReader(ct, p.size.toLong(), key, nonce, aad)
        val buf = ByteArray(10)
        for (pos in listOf(499_990L, 0L, 131_070L, 65_536L, 200_000L)) {
            val n = r.read(pos, buf, 0, 10)
            assertArrayEquals(p.copyOfRange(pos.toInt(), pos.toInt() + n), buf.copyOf(n))
        }
    }

    @Test fun alterationDetectee() {
        val p = plain(200_000)
        val key = MediaCipher.newKey(); val nonce = SegmentedCipher.newNonce()
        val ct = SegmentedCipher.encrypt(ByteArrayInputStream(p), p.size.toLong(), key, nonce, aad)
        val bad = ct.copyOf(); bad[70_000] = (bad[70_000].toInt() xor 1).toByte()
        assertThrows(AEADBadTagException::class.java) { SegmentedReader(bad, p.size.toLong(), key, nonce, aad).read(70_000, ByteArray(4), 0, 4) }
        // segments échangés
        val swapped = ct.copyOf()
        System.arraycopy(ct, 0, swapped, SegmentedCipher.CT_SEGMENT, SegmentedCipher.CT_SEGMENT)
        assertThrows(AEADBadTagException::class.java) { SegmentedReader(swapped, p.size.toLong(), key, nonce, aad).read(SegmentedCipher.SEGMENT.toLong(), ByteArray(4), 0, 4) }
        // autre message (AAD)
        assertThrows(AEADBadTagException::class.java) { SegmentedReader(ct, p.size.toLong(), key, nonce, "autre".toByteArray()).read(0, ByteArray(4), 0, 4) }
    }

    @Test fun troncatureDetectee() {
        // 3 segments pleins annoncés comme 2 : le 2e n'est pas marqué « dernier » → refus.
        val size = 3 * SegmentedCipher.SEGMENT
        val p = plain(size)
        val key = MediaCipher.newKey(); val nonce = SegmentedCipher.newNonce()
        val ct = SegmentedCipher.encrypt(ByteArrayInputStream(p), size.toLong(), key, nonce, aad)
        val cut = ct.copyOf(2 * SegmentedCipher.CT_SEGMENT)
        assertThrows(AEADBadTagException::class.java) {
            SegmentedReader(cut, 2L * SegmentedCipher.SEGMENT, key, nonce, aad).read(SegmentedCipher.SEGMENT.toLong(), ByteArray(4), 0, 4)
        }
    }
}
