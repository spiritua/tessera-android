package com.spiritua.tessera.transport

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EnvelopeCodecTest {
    @Test fun innerRoundTrip() {
        val inner = EnvelopeCodec.Inner("uidLea123", 1, 3, ByteArray(300) { it.toByte() })
        assertEquals(inner, EnvelopeCodec.decode(EnvelopeCodec.encode(inner)))
    }

    @Test fun exactPaddingToAllowedSizes() {
        val overhead = 49
        val data = ByteArray(500)
        val target = EnvelopeCodec.innerTarget(data.size, overhead)
        assertEquals(1024 - overhead, target)
        val padded = EnvelopeCodec.padExact(data, target)
        assertTrue(padded.size + overhead in Schema.ENVELOPE_SIZES)
        assertArrayEquals(data, EnvelopeCodec.unpadExact(padded))
    }

    @Test fun tooBigReturnsMinusOne() {
        assertEquals(-1, EnvelopeCodec.innerTarget(70_000, 49))
    }

    @Test fun idsMatchRules() {
        repeat(50) { assertTrue(Ids.isValid(Ids.random())) }
        assertEquals(32, Ids.secret32().size)
    }

    @Test fun quotaLabelsMatchRules() {
        assertEquals("m:abc/xyz", Schema.Quota.message("abc", "xyz"))
        assertEquals("k:abc/7", Schema.Quota.otpk("abc", "7"))
        assertEquals("j:abc/7", Schema.Quota.otpq("abc", "7"))
        assertTrue(Schema.HANDLE_REGEX.matches("boris_93"))
        assertTrue(!Schema.HANDLE_REGEX.matches("Bo"))
    }
}
