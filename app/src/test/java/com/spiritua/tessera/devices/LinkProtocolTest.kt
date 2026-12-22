package com.spiritua.tessera.devices

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkProtocolTest {
    private val e = ByteArray(33) { 5 }
    private val s = ByteArray(32) { it.toByte() }

    @Test fun qrRoundTrip() {
        val q = LinkProtocol.parseQr(LinkProtocol.formatQr("alice000001", e, s))!!
        assertEquals("alice000001", q.uid)
        assertArrayEquals(e, q.ephemeral)
        assertArrayEquals(s, q.secret)
    }

    @Test fun foreignOrBrokenQrIsRefused() {
        assertNull(LinkProtocol.parseQr("TESSERA1|alice000001|x|y|z"))
        assertNull(LinkProtocol.parseQr("TESSERA-LIEN1|alice/../x|AAAA|BBBB"))
        assertNull(LinkProtocol.parseQr(LinkProtocol.formatQr("alice000001", e, s) + "|plus"))
    }

    @Test fun codeIsSixDigitsAndBoundToTheNewDeviceKey() {
        val ik = ByteArray(33) { 1 }
        val c = LinkProtocol.code(s, ik)
        assertTrue(Regex("^[0-9]{6}$").matches(c))
        assertEquals(c, LinkProtocol.code(s, ik))
        assertNotEquals(c, LinkProtocol.code(s, ByteArray(33) { 2 }))   // clé substituée → autre code
        assertNotEquals(c, LinkProtocol.code(ByteArray(32), ik))         // sans le secret du QR → autre code
    }

    @Test fun typedCodeComparison() {
        assertTrue(LinkProtocol.codeMatches("012345", "012 345"))
        assertFalse(LinkProtocol.codeMatches("012345", "012346"))
        assertFalse(LinkProtocol.codeMatches("012345", "12345"))
    }
}
