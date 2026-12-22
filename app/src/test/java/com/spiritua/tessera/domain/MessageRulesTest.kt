package com.spiritua.tessera.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageRulesTest {
    private val t0 = 1_800_000_000_000L
    private val min = 60_000L
    private val hour = 60 * min

    @Test fun expiresAfter24h() {
        assertFalse(Expiry.isExpired(t0, t0 + 24 * hour - 1))
        assertTrue(Expiry.isExpired(t0, t0 + 24 * hour))
        assertEquals("disparaît dans 23 h", Expiry.label(t0, t0 + 30 * min))
        assertEquals("effacé", Expiry.label(t0, t0 + 25 * hour))
    }

    @Test fun unlockWindows() {
        val w = UnlockWindow(ReadMode.MURMURE, t0)
        assertTrue(w.isOpen(t0 + 29_999))
        assertFalse(w.isOpen(t0 + 30_000))
        assertEquals(60, UnlockWindow(ReadMode.SOUFFLE, t0).secondsLeft(t0))
        assertTrue(ReadMode.ECLAIR.singleView)
    }

    @Test fun senderMayRetractWithin5MinutesOnly() {
        assertEquals(RetractionRule.Verdict.ALLOWED, RetractionRule.senderCheck(t0, t0 + 4 * min, false))
        assertEquals(RetractionRule.Verdict.ALLOWED, RetractionRule.senderCheck(t0, t0 + 5 * min, false))
        assertEquals(RetractionRule.Verdict.TOO_LATE, RetractionRule.senderCheck(t0, t0 + 5 * min + 1, false))
        assertEquals(RetractionRule.Verdict.TOO_LATE, RetractionRule.senderCheck(t0, t0 - 1, false))
    }

    @Test fun hiddenReadStatusForbidsRetraction() {
        assertEquals(RetractionRule.Verdict.READ_STATUS_HIDDEN, RetractionRule.senderCheck(t0, t0 + min, true))
        assertEquals(RetractionRule.Verdict.READ_STATUS_HIDDEN, RetractionRule.recipientDecision(t0, t0 + min, false, recipientHidesReadStatus = true))
        assertFalse(RetractionRule.mayPublishOpened(readStatusVisible = false))
        assertTrue(RetractionRule.mayPublishOpened(readStatusVisible = true))
    }

    @Test fun recipientDecides() {
        assertEquals(RetractionRule.Verdict.ALLOWED, RetractionRule.recipientDecision(t0, t0 + 2 * min, false))
        assertEquals(RetractionRule.Verdict.ALREADY_OPENED, RetractionRule.recipientDecision(t0, t0 + 2 * min, true))
        assertEquals(RetractionRule.Verdict.TOO_LATE, RetractionRule.recipientDecision(t0, t0 + 6 * min, false))
    }

    @Test fun countdownFormat() {
        assertEquals(222, RetractionRule.secondsLeft(t0, t0 + 78_000))
        assertEquals("3:42", RetractionRule.formatCountdown(222))
        assertEquals(0, RetractionRule.secondsLeft(t0, t0 + 10 * min))
    }

    @Test fun localExpiryUsesServerTimeAndMonotonicClock() {
        // Reçu 2 h après l'envoi (heure serveur) : il reste 22 h d'horloge monotone.
        val e = LocalExpiry(serverSentAt = t0, receivedWall = t0 + 2 * hour, receivedElapsed = 1_000L)
        assertEquals(2 * hour, e.ageAtReceipt())
        assertFalse(e.isExpired(1_000L + 22 * hour - 1))
        assertTrue(e.isExpired(1_000L + 22 * hour))
        // Horloge murale reculée par l'utilisateur : sans effet sur l'âge (borné à 0).
        val back = LocalExpiry(serverSentAt = t0, receivedWall = t0 - 5 * hour, receivedElapsed = 0L)
        assertEquals(0L, back.ageAtReceipt())
        // Après redémarrage (elapsed < reçu) : repli sur l'heure murale.
        assertTrue(e.isExpiredAfterReboot(nowElapsed = 10L, nowWall = t0 + 25 * hour))
        assertFalse(e.isExpiredAfterReboot(nowElapsed = 10L, nowWall = t0 + 3 * hour))
    }
}
