package com.spiritua.tessera.ui.capture

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.Flight
import com.spiritua.tessera.ui.components.LucioleFlightLayer
import com.spiritua.tessera.ui.components.SkyMath
import com.spiritua.tessera.ui.components.Toits
import com.spiritua.tessera.ui.components.VilleLumiere
import com.spiritua.tessera.ui.components.VilleMath
import com.spiritua.tessera.ui.theme.LocalMotion
import com.spiritua.tessera.ui.theme.TesseraTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock
import java.io.File
import java.time.Duration

/** La ville en mouvement, animations réelles : ronde du soir, message qui arrive, envoi, extinction du Guetteur. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [30], qualifiers = "fr-w412dp-h915dp-xhdpi", application = Application::class)
class VilleVivanteTest {
    @get:Rule val compose = createComposeRule()
    private val out = File("build/nuit-captures").apply { mkdirs() }

    @After fun horloge() { SkyMath.horloge = System::currentTimeMillis; VilleLumiere.attendues = emptySet() }

    /** Robolectric ne dessine qu'à la capture : une image toutes les 60 ms fait vraiment vivre la ville. */
    private fun avance(ms: Int) = repeat(ms / 60) {
        ShadowSystemClock.advanceBy(Duration.ofMillis(60)); compose.mainClock.advanceTimeBy(60)
        compose.onRoot().captureRoboImage(File(out, "../ville-film.png").path)
    }
    private fun photo(n: String) = compose.onRoot().captureRoboImage(File(out, "$n.png").path)

    @Test fun ville_vivante() {
        SkyMath.horloge = { 1_798_146_000_000L } // 24 déc. 2026, 21 h UTC
        val f = VilleMath.fenetresProches[0]
        val reverbere = VilleMath.reverberes.last()
        var vol by mutableStateOf<Flight?>(null)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalMotion provides true) {
                TesseraTheme { Backdrop(toits = Toits.Haut) { LucioleFlightLayer(vol, onDone = { vol = null }) } }
            }
        }
        avance(1_150); photo("v1-ronde")
        assertTrue("la ronde n'a pas commencé", VilleLumiere.niveaux[VilleMath.reverberes[0]] > 0.3f)
        assertEquals(0f, VilleLumiere.niveaux[reverbere], 0.05f)
        avance(3_000); photo("v2-ville-allumee")
        assertTrue(VilleLumiere.niveaux[reverbere] > 0.9f)
        assertEquals(0f, VilleLumiere.niveaux[f], 0.01f)

        VilleLumiere.attendues = setOf(f)
        vol = Flight(1L, Offset(100f, 500f), golden = false, depuis = f, arrivee = Offset(100f, 500f))
        avance(560); photo("v3-message-arrive")
        avance(2_400)
        assertTrue(VilleLumiere.niveaux[f] > 0.9f)

        vol = Flight(2L, Offset(500f, 700f), golden = false, vers = VilleMath.fenetresProches[3])
        avance(800); photo("v4-envoi")
        avance(1_500)

        VilleLumiere.eteindre(3_000L)
        avance(700); photo("v5-tout-eteint")
        assertTrue("la ville reste allumée", VilleLumiere.niveaux.all { it < 0.05f })
    }
}
