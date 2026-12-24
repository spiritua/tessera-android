package com.spiritua.tessera.messaging

import com.spiritua.tessera.data.Contact
import com.spiritua.tessera.ui.auth.SetupFailure
import com.spiritua.tessera.ui.auth.SetupJournal
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * Demande de contact (bogue « impossible à accepter » du 23/12/2026) : décisions d'acceptation, de
 * réception et de session, délais et journal des étapes.
 */
class ContactPlanTest {

    @Before fun reset() { SetupJournal.clear() }

    /** Même forme que FirebaseFirestoreException (code lu par réflexion), sans dépendance Android. */
    class FakeFirestoreException(val code: String) : RuntimeException("PERMISSION_DENIED: Missing or insufficient permissions.")

    private val ikA = ByteArray(33) { 1 }
    private val ikA2 = ByteArray(33) { 2 }

    @Test fun restoredContactNeverChangesKeySilently() {
        assertEquals(ContactPlan.Incoming.ACTIVE_KEY_CHANGED, ContactPlan.incoming(Contact.SENT, false, ikA, ikA2, restaure = true))
        assertEquals(ContactPlan.Incoming.CROSSED_ACCEPT, ContactPlan.incoming(Contact.SENT, false, ikA, ikA.copyOf(), restaure = true))
        assertEquals(ContactPlan.Incoming.IGNORE, ContactPlan.incoming(Contact.SENT, true, ikA, ikA2, restaure = true))
    }

    @Test fun acceptSendsAcceptWhenPublishedKeyIsThePinnedOne() {
        assertEquals(ContactPlan.Accept.SEND_ACCEPT, ContactPlan.beforeAccept(ikA, ikA.copyOf()))
    }

    @Test fun staleRequestAfterKeyReplacementBecomesAFreshRequest() {
        // L'auteur a « remplacé la clé du compte » depuis sa demande : sa clé d'accès est périmée.
        assertEquals(ContactPlan.Accept.RESEND_REQUEST, ContactPlan.beforeAccept(ikA, ikA2))
    }

    @Test fun serverRefusalOfTheAcceptMeansStaleAccessKey() {
        assertEquals(ContactPlan.Accept.RESEND_REQUEST, ContactPlan.afterAcceptFailure(SetupFailure.Kind.CONFIG))
        // Délai, réseau, quota : on ne renvoie rien, l'utilisateur réessaie.
        assertNull(ContactPlan.afterAcceptFailure(SetupFailure.Kind.TIMEOUT))
        assertNull(ContactPlan.afterAcceptFailure(SetupFailure.Kind.NETWORK))
        assertNull(ContactPlan.afterAcceptFailure(SetupFailure.Kind.QUOTA))
        assertNull(ContactPlan.afterAcceptFailure(SetupFailure.Kind.OTHER))
    }

    @Test fun incomingRequestDecisions() {
        assertEquals(ContactPlan.Incoming.RECEIVED, ContactPlan.incoming(null, false, null, ikA))
        assertEquals(ContactPlan.Incoming.RECEIVED, ContactPlan.incoming(Contact.RECEIVED, false, ikA, ikA2))
        assertEquals(ContactPlan.Incoming.IGNORE, ContactPlan.incoming(Contact.ACTIVE, true, ikA, ikA))
        assertEquals(ContactPlan.Incoming.IGNORE, ContactPlan.incoming(null, true, null, ikA))
        // Demandes croisées, même si l'autre a changé de clé depuis notre demande.
        assertEquals(ContactPlan.Incoming.CROSSED_ACCEPT, ContactPlan.incoming(Contact.SENT, false, ikA, ikA2))
        // Déjà liés : il nous redemande (réinstallation) → on lui renvoie notre acceptation.
        assertEquals(ContactPlan.Incoming.ACTIVE_REACCEPT, ContactPlan.incoming(Contact.ACTIVE, false, ikA, ikA.copyOf()))
        // Déjà liés mais nouvelle identité : alerte « clé changée », jamais d'acceptation silencieuse.
        assertEquals(ContactPlan.Incoming.ACTIVE_KEY_CHANGED, ContactPlan.incoming(Contact.ACTIVE, false, ikA, ikA2))
        assertEquals(ContactPlan.Incoming.ACTIVE_KEY_CHANGED, ContactPlan.incoming(Contact.ACTIVE, false, null, ikA2))
    }

    @Test fun sessionWithAnotherKeyMustBeRebuilt() {
        assertFalse("aucune session", SessionPlan.mustRebuild(null, ikA))
        assertFalse("même clé", SessionPlan.mustRebuild(ikA, ikA.copyOf()))
        assertTrue("ancienne clé (contact qui a remplacé la sienne)", SessionPlan.mustRebuild(ikA, ikA2))
    }

    @Test fun neverCompletingStepTimesOutWithClearMessage() = runBlocking {
        val start = System.currentTimeMillis()
        try {
            ContactSteps.run("acceptation.envoi", 200) { CompletableDeferred<Unit>().await() }
            fail("aucun délai")
        } catch (e: ContactFailure) {
            assertEquals(SetupFailure.Kind.TIMEOUT, e.kind)
            assertTrue(e.message.orEmpty().isNotBlank())
        }
        assertTrue(System.currentTimeMillis() - start < 5_000)
        val log = SetupJournal.text()
        assertTrue(log, log.contains("→ contact.acceptation.envoi"))
        assertTrue(log, log.contains("✗ contact.acceptation.envoi · TIMEOUT"))
    }

    @Test fun refusedWriteIsClassifiedAndLogged() = runBlocking {
        try {
            ContactSteps.run("acceptation.envoi", 1_000) { throw FakeFirestoreException("PERMISSION_DENIED") }
            fail("pas d'échec")
        } catch (e: ContactFailure) {
            assertEquals(SetupFailure.Kind.CONFIG, e.kind)
            assertEquals(ContactPlan.Accept.RESEND_REQUEST, ContactPlan.afterAcceptFailure(e.kind))
        }
        assertTrue(SetupJournal.text().contains("✗ contact.acceptation.envoi · CONFIG"))
    }

    @Test fun successIsLoggedWithDuration() = runBlocking {
        assertEquals(7, ContactSteps.run("acceptation.cle", 1_000) { 7 })
        assertTrue(SetupJournal.text().contains("✓ contact.acceptation.cle · "))
    }

    @Test fun journalNeverKeepsAppMessagesThatMayHoldAHandle() = runBlocking {
        try {
            ContactSteps.run("demande.pseudo", 1_000) { throw IllegalStateException("Aucun compte @boris_secret") }
        } catch (e: ContactFailure) {
            // Le message de l'appli reste affichable (FirebaseErrors.safe), mais n'entre pas dans le journal.
            assertEquals("Aucun compte @boris_secret", e.message)
        }
        val log = SetupJournal.text()
        assertFalse(log, log.contains("boris_secret"))
        // Même masquage que la mise en service : les longs noms (classe, code) deviennent <id>, le type reste.
        assertTrue(log, log.contains("✗ contact.demande.pseudo · OTHER"))
    }

    @Test fun contactFailureIsIdempotent() {
        val f = ContactFailure.of(FakeFirestoreException("UNAVAILABLE"))
        assertEquals(SetupFailure.Kind.NETWORK, f.kind)
        assertTrue(ContactFailure.of(f) === f)
    }
}
