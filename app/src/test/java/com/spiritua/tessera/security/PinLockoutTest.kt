package com.spiritua.tessera.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Attente après des codes faux sur horloge monotone + compteur persistant (AUD-04). */
class PinLockoutTest {
    private var stored: String? = null
    private var elapsed = 10_000L
    private var boot = "1"
    private fun lockout() = PinLockout(
        load = { PinLockout.decode(stored) },
        save = { stored = PinLockout.encode(it) },
        elapsed = { elapsed },
        bootId = { boot },
    )

    private fun fail(l: PinLockout): Long { l.beginAttempt(); return l.onFailure() }

    @Test fun freeAttemptsThenDoublingWait() {
        val l = lockout()
        repeat(PinLockout.FREE_ATTEMPTS - 1) { assertEquals(0L, fail(l)) }
        assertEquals(30_000L, fail(l))
        assertEquals(30_000L, l.remainingMs())
        elapsed += 30_000L
        assertEquals(0L, l.remainingMs())
        assertEquals(60_000L, fail(l))
        repeat(20) { elapsed += 10_000_000L; fail(l) }
        assertEquals(30_000L shl PinLockout.MAX_SHIFT, l.remainingMs()) // plafond 32 min
    }

    @Test fun wallClockIsIgnored() {
        val l = lockout()
        repeat(PinLockout.FREE_ATTEMPTS) { fail(l) }
        // Changer l'heure du téléphone n'a aucun effet : seule l'horloge monotone compte.
        val before = l.remainingMs()
        assertEquals(30_000L, before)
        elapsed += 1_000L
        assertEquals(29_000L, l.remainingMs())
    }

    @Test fun rebootRestartsTheWaitInFull() {
        val l = lockout()
        repeat(PinLockout.FREE_ATTEMPTS) { fail(l) }
        elapsed += 25_000L
        assertEquals(5_000L, l.remainingMs())
        // Redémarrage : elapsedRealtime repart de zéro, nouvel identifiant de démarrage.
        elapsed = 500L; boot = "2"
        assertEquals(30_000L, l.remainingMs())
        elapsed += 29_000L
        assertEquals(1_000L, l.remainingMs())
        // Horloge monotone qui recule sans changement d'identifiant : prudence, attente entière.
        elapsed = 10L
        assertEquals(30_000L, lockout().remainingMs())
    }

    @Test fun killingTheAppDuringCheckStillCounts() {
        val l = lockout()
        repeat(PinLockout.FREE_ATTEMPTS - 1) { fail(l) }
        l.beginAttempt() // appli tuée avant onFailure/onSuccess
        val fresh = lockout()
        assertEquals(PinLockout.FREE_ATTEMPTS, fresh.fails())
        // L'attente de cet essai est déjà imposée, même sans réponse.
        assertEquals(30_000L, fresh.remainingMs())
    }

    @Test fun successResetsAndWipeThreshold() {
        val l = lockout()
        repeat(3) { fail(l) }
        l.onSuccess()
        assertEquals(0, l.fails())
        assertFalse(l.shouldWipe(0))
        repeat(PinLockout.WIPE_THRESHOLD) { elapsed += 100_000_000L; fail(l) }
        assertTrue(l.shouldWipe(PinLockout.WIPE_THRESHOLD))
        assertFalse(l.shouldWipe(0))
    }

    @Test fun corruptedStateIsCautious() {
        stored = "abîmé"
        val l = lockout()
        assertEquals(PinLockout.FREE_ATTEMPTS, l.fails())
        assertTrue(l.remainingMs() > 0)
    }
}
