@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.spiritua.tessera.position

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sources simulées, en temps virtuel : délai de réponse et rayon d'incertitude. */
class MesuresTest {
    private class Source(val nom: String, val apresMs: Long?, val rayon: Float? = null, val panne: Boolean = false)
    private class Mesure(val nom: String, val rayon: Float?)

    private suspend fun mesurer(vararg s: Source): String? =
        Mesures.meilleure(s.toList(), DELAI, { m: Mesure -> m.rayon }) { x ->
            if (x.panne) throw SecurityException("refusé")
            if (x.apresMs == null) awaitCancellation()
            delay(x.apresMs)
            Mesure(x.nom, x.rayon)
        }?.nom

    private fun TestScope.avant(ms: Long) = assertTrue("$currentTime ms", currentTime <= ms)

    @Test fun gpsMuetEnInterieurLeReseauRepond() = runTest {
        assertEquals("reseau", mesurer(Source("gps", null), Source("reseau", 2_000, 80f)))
        avant(2_000 + Mesures.AFFINAGE_MS)
    }

    @Test fun laPlusPreciseEstGardee() = runTest {
        assertEquals("gps", mesurer(Source("reseau", 1_000, 900f), Source("gps", 6_000, 8f)))
        assertEquals("une moins bonne arrivée ensuite ne remplace pas", "fusion", mesurer(Source("fusion", 1_000, 60f), Source("reseau", 2_000, 900f)))
        assertEquals("incertitude inconnue : à défaut seulement", "reseau", mesurer(Source("vieille", 1_000, null), Source("reseau", 2_000, 900f)))
    }

    @Test fun mesureSuffisanteRendueAussitot() = runTest {
        assertEquals("fusion", mesurer(Source("gps", null), Source("fusion", 1_500, 20f)))
        avant(1_500)
    }

    @Test fun mesureTardiveGardeeALaFinDuDelai() = runTest {
        assertEquals("reseau", mesurer(Source("gps", null), Source("reseau", DELAI - 1_000, 500f)))
        avant(DELAI)
    }

    @Test fun uneSourceEnErreurNEmpechePasLesAutres() = runTest {
        assertEquals("reseau", mesurer(Source("gps", 0, panne = true), Source("reseau", 3_000, 30f)))
    }

    @Test fun aucuneReponse() = runTest {
        assertNull(mesurer())
        assertNull(mesurer(Source("gps", 0, panne = true)))
        avant(0)
        assertNull(mesurer(Source("gps", null)))
        avant(DELAI)
    }

    private companion object { const val DELAI = 25_000L }
}
