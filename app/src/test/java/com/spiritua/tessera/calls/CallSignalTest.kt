package com.spiritua.tessera.calls

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallSignalTest {
    private val fpA = "AB:CD:EF:01:23:45:67:89:AB:CD:EF:01:23:45:67:89:AB:CD:EF:01:23:45:67:89:AB:CD:EF:01:23:45:67:89"
    private val fpB = "11:22:33:44:55:66:77:88:99:00:AA:BB:CC:DD:EE:FF:11:22:33:44:55:66:77:88:99:00:AA:BB:CC:DD:EE:FF"

    private fun sdp(vararg prints: String, profile: String = "UDP/TLS/RTP/SAVPF") = buildString {
        append("v=0\r\no=- 1 2 IN IP4 127.0.0.1\r\ns=-\r\nt=0 0\r\n")
        append("m=audio 9 $profile 111\r\n")
        prints.forEach { append("a=fingerprint:$it\r\n") }
        append("m=video 9 $profile 96\r\n")
        prints.forEach { append("a=fingerprint:$it\r\n") }
        append("m=application 9 UDP/DTLS/SCTP webrtc-datachannel\r\n")
    }

    @Test fun emojiListHas64DistinctEntries() {
        assertEquals(64, CallSignal.SAS_EMOJIS.size)
        assertEquals(64, CallSignal.SAS_EMOJIS.map { it.glyph }.toSet().size)
        assertEquals(64, CallSignal.SAS_EMOJIS.map { it.name }.toSet().size)
    }

    @Test fun fingerprintIsNormalized() {
        assertEquals(fpA.replace(":", "").lowercase(), CallSignal.dtlsFingerprint(sdp("sha-256 $fpA")))
    }

    @Test fun fingerprintRejectsMissingWeakOrMixed() {
        assertNull(CallSignal.dtlsFingerprint(sdp()))
        assertNull(CallSignal.dtlsFingerprint(sdp("sha-1 AB:CD:EF:01:23:45:67:89:AB:CD:EF:01:23:45:67:89:AB:CD:EF:01")))
        assertNull(CallSignal.dtlsFingerprint(sdp("sha-256 $fpA", "sha-256 $fpB")))
        assertNull(CallSignal.dtlsFingerprint(sdp("sha-256 ZZ:ZZ")))
    }

    @Test fun dtlsSrtpRequiredOnEveryMediaLine() {
        assertTrue(CallSignal.requiresDtlsSrtp(sdp("sha-256 $fpA")))
        assertFalse(CallSignal.requiresDtlsSrtp(sdp("sha-256 $fpA", profile = "RTP/AVP")))
        assertFalse(CallSignal.requiresDtlsSrtp("v=0\r\n"))
    }

    @Test fun verificationIsSymmetricAndBound() {
        val a = CallSignal.dtlsFingerprint(sdp("sha-256 $fpA"))!!
        val b = CallSignal.dtlsFingerprint(sdp("sha-256 $fpB"))!!
        val id = "abcdefghijklmnopqrstuv"
        val caller = CallSignal.verificationEmojis(id, a, b)
        val callee = CallSignal.verificationEmojis(id, a, b)
        assertEquals(4, caller.size)
        assertEquals(caller, callee)
        // Homme du milieu : une empreinte différente d'un côté → emojis différents.
        assertNotEquals(caller, CallSignal.verificationEmojis(id, a, "0".repeat(64)))
        assertNotEquals(caller, CallSignal.verificationEmojis("zyxwvutsrqponmlkjihgfe", a, b))
    }

    @Test fun ringWindow() {
        val now = 1_000_000_000L
        assertTrue(CallSignal.canRing(now - 10_000, now))
        assertTrue(CallSignal.canRing(now + 5_000, now)) // horloge du téléphone en retard
        assertFalse(CallSignal.canRing(now - 60_000, now))
        assertFalse(CallSignal.canRing(now + 60_000, now))
    }

    @Test fun callIdFormat() {
        assertTrue(CallSignal.validCallId("abcdefghijklmnopqrstuv"))
        assertFalse(CallSignal.validCallId("court"))
        assertFalse(CallSignal.validCallId("pas valide avec espaces !!"))
        assertFalse(CallSignal.validCallId(null))
    }
}
