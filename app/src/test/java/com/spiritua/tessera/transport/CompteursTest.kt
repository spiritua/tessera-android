package com.spiritua.tessera.transport

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Compte supprimé : ce qui reste d'un compteur encore actif ne nomme personne. */
class CompteursTest {
    /** Compteur du serveur : [actif] = suppression refusée ; [regles] = effacement de l'étiquette permis. */
    private class Serveur(var m: String?, val actif: Boolean, val regles: Boolean = true) {
        suspend fun retirer() = Compteurs.retirer(
            existe = { m != null },
            vider = { check(regles && m != "") { "refusé" }; m = "" },
            supprimer = { check(!actif) { "refusé" }; m = null },
        )
    }

    @Test fun compteurActifGardeSansEtiquette() = runBlocking {
        val s = Serveur("m:bob0000001/abc", actif = true)
        assertFalse(s.retirer())
        assertEquals("", s.m)
        assertFalse("relancé : étiquette déjà vide", s.retirer())
        assertEquals("", s.m)
    }

    @Test fun compteurEchuSupprimeMemeSiLEffacementEstRefuse() = runBlocking {
        for (s in listOf(Serveur("m:x", actif = false), Serveur("", actif = false), Serveur("f:x", actif = false, regles = false))) {
            assertTrue(s.retirer())
            assertEquals(null, s.m)
        }
        assertTrue("jamais servi", Serveur(null, actif = true).retirer())
    }
}
