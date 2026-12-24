package com.spiritua.tessera.ui.capture

import com.spiritua.tessera.ui.components.SkyMoment
import com.spiritua.tessera.ui.components.VilleMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** La ville lumière : règles des fenêtres et géométrie du tableau. */
class VilleMathTest {
    private val soir = SkyMoment(hour = 22f, dayOfYear = 357, moonAge = 4.5f, seed = 42L)

    @Test fun fenetreDeProcheEteinteSansMessage() {
        for (seed in 0L until 200L) for (h in 0..23) {
            val a = VilleMath.ambiance(soir.copy(hour = h.toFloat(), seed = seed))
            VilleMath.fenetresProches.forEach { assertEquals(0f, a[it], 0f) }
        }
        val i = VilleMath.fenetresProches[2]
        assertEquals(1f, VilleMath.ambiance(soir.copy(attendues = setOf(i)))[i], 0f)
    }

    @Test fun reverberesAllumesLaNuitEteintsLeJour() {
        val nuit = VilleMath.ambiance(soir); val midi = VilleMath.ambiance(soir.copy(hour = 13f))
        assertEquals(6, VilleMath.reverberes.size)
        VilleMath.reverberes.forEach { assertEquals(1f, nuit[it], 1e-3f); assertEquals(0f, midi[it], 1e-3f) }
        assertTrue(midi.all { it == 0f })
    }

    @Test fun fenetreStableEtReservee() {
        for (id in listOf("a", "lien-42", "Zoé", "")) {
            assertEquals(VilleMath.fenetreDe(id), VilleMath.fenetreDe(id))
            assertTrue(VilleMath.fenetreDe(id) in VilleMath.fenetresProches)
        }
    }

    /** Téléphones (du 16:9 au 21:9) : le tableau couvre la largeur et les fenêtres des proches restent à l'écran. */
    @Test fun fenetresVisiblesSurTousLesTelephones() {
        for ((w, h) in listOf(360f to 640f, 412f to 915f, 390f to 844f, 360f to 840f, 600f to 960f)) {
            val c = VilleMath.cadre(w, h)
            assertTrue(c.x <= 0.5f)
            VilleMath.fenetresProches.forEach {
                val p = c.lumiere(it)
                assertTrue("$w x $h fenêtre $it : $p", p.x in 4f..(w - 4f) && p.y in h * 0.2f..h)
            }
        }
    }
}
