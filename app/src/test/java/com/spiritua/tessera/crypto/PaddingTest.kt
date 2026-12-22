package com.spiritua.tessera.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class PaddingTest {
    @Test fun sizesAreBucketed() {
        assertEquals(160, Padding.pad(ByteArray(0)).size)
        assertEquals(160, Padding.pad(ByteArray(159)).size)
        assertEquals(320, Padding.pad(ByteArray(160)).size)
        assertEquals(320, Padding.pad(ByteArray(200)).size)
    }

    @Test fun roundTripKeepsTrailingZeros() {
        val data = byteArrayOf(1, 2, 3, 0, 0)
        assertArrayEquals(data, Padding.unpad(Padding.pad(data)))
        assertArrayEquals(ByteArray(0), Padding.unpad(Padding.pad(ByteArray(0))))
    }

    @Test(expected = IllegalArgumentException::class)
    fun corruptedPaddingRejected() {
        Padding.unpad(ByteArray(160))
    }
}
