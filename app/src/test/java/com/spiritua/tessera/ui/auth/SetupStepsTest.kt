package com.spiritua.tessera.ui.auth

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.IOException

/** Garde-fous de la mise en service : délai par étape, échec classé, journal sans donnée sensible. */
class SetupStepsTest {

    @Before fun reset() { SetupJournal.clear() }

    /** Exception au code Firestore (même forme que FirebaseFirestoreException, sans dépendance Android). */
    class FakeFirestoreException(val code: String) : RuntimeException("PERMISSION_DENIED: Missing or insufficient permissions.")
    class QuotaWait : IllegalStateException("quota")

    @Test fun neverCompletingStepTimesOutWithClearKind() = runBlocking {
        // Une écriture Firestore hors ligne n'aboutit jamais : sans délai, l'écran attendait sans fin.
        val start = System.currentTimeMillis()
        try {
            SetupSteps.run(SetupStep.MAILBOX, 200) { CompletableDeferred<Unit>().await() }
            fail("aucun délai")
        } catch (e: SetupFailure) {
            assertEquals(SetupFailure.Kind.TIMEOUT, e.kind)
            assertEquals("boite.configuration", e.stepCode)
        }
        assertTrue(System.currentTimeMillis() - start < 5_000)
        val log = SetupJournal.text()
        assertTrue(log, log.contains("→ boite.configuration"))
        assertTrue(log, log.contains("✗ boite.configuration · TIMEOUT"))
    }

    @Test fun successIsLoggedWithDuration() = runBlocking {
        val r = SetupSteps.run(SetupStep.KEYS_PUBLISH, 1_000) { 42 }
        assertEquals(42, r)
        assertTrue(SetupJournal.text().contains("✓ cles.publication · "))
    }

    @Test fun failuresAreClassified() {
        assertEquals(SetupFailure.Kind.CONFIG, SetupFailure.classify(FakeFirestoreException("PERMISSION_DENIED")))
        assertEquals(SetupFailure.Kind.NETWORK, SetupFailure.classify(FakeFirestoreException("UNAVAILABLE")))
        assertEquals(SetupFailure.Kind.SESSION, SetupFailure.classify(FakeFirestoreException("UNAUTHENTICATED")))
        assertEquals(SetupFailure.Kind.QUOTA, SetupFailure.classify(QuotaWait()))
        assertEquals(SetupFailure.Kind.NETWORK, SetupFailure.classify(RuntimeException("x", IOException("socket"))))
        assertEquals(SetupFailure.Kind.OTHER, SetupFailure.classify(IllegalStateException("?")))
        assertEquals(SetupFailure.Kind.CONFIG, SetupFailure.classify(RuntimeException(FakeFirestoreException("PERMISSION_DENIED"))))
    }

    @Test fun failingStepRethrowsAsSetupFailure() = runBlocking {
        try {
            SetupSteps.run(SetupStep.HANDLE_CLAIM, 1_000) { throw FakeFirestoreException("PERMISSION_DENIED") }
            fail("pas d'échec")
        } catch (e: SetupFailure) {
            assertEquals(SetupFailure.Kind.CONFIG, e.kind)
        }
        assertTrue(SetupJournal.text().contains("✗ pseudo.reservation · CONFIG"))
    }

    @Test fun journalNeverKeepsEmailsUidsOrKeys() {
        SetupJournal.log("test", "user arnaud.b@example.com uid G5jPhzxMRSWNpihwY1B3DDIsl3u1 key q83vEjRWeJCrze/7hOsvqA==")
        val log = SetupJournal.text()
        assertFalse(log, log.contains("@example.com"))
        assertFalse(log, log.contains("G5jPhzxMRSWNpihwY1B3"))
        assertFalse(log, log.contains("q83vEjRWeJCrze"))
        assertTrue(log, log.contains("<e-mail>") && log.contains("<id>"))
    }

    @Test fun journalIsBounded() {
        repeat(260) { SetupJournal.log("ligne $it") }
        val lines = SetupJournal.text().lines()
        assertEquals(200, lines.size)
        assertTrue(lines.last().endsWith("ligne 259"))
    }
}
