package com.spiritua.tessera.ui.capture

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.ui.components.LocalPortraits
import com.spiritua.tessera.ui.components.LocalSkyMoment
import com.spiritua.tessera.ui.components.Portraits
import com.spiritua.tessera.ui.screens.ReconnexionView
import com.spiritua.tessera.ui.screens.RepriseSession
import com.spiritua.tessera.ui.theme.LocalMotion
import com.spiritua.tessera.ui.theme.TesseraTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Session du serveur perdue : l'écran propose de se reconnecter au même compte, jamais à un autre. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [30], qualifiers = "fr-w412dp-h915dp-xhdpi", application = Application::class)
class ReconnexionTest {
    @get:Rule val compose = createComposeRule()

    private fun montrer(nom: String, message: String? = null, onGoogle: () -> Unit = {}) {
        val app = RuntimeEnvironment.getApplication()
        Tr.init(app)
        Portraits.info(app, "renard-paris")?.let { Portraits.charger(app, it) }
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalMotion provides false, LocalSkyMoment provides EntryCaptureTest.NIGHT, LocalPortraits provides mapOf("boris" to "renard-paris")) {
                TesseraTheme { ReconnexionView("boris", "boris@exemple.fr", true, {}, "", {}, false, message, true, {}, onGoogle, {}) }
            }
        }
        compose.mainClock.advanceTimeBy(900)
        compose.onRoot().captureRoboImage(File(File("build/nuit-captures").apply { mkdirs() }, "session-$nom.png").path)
    }

    @Test fun ecran() {
        var google = 0
        montrer("01-reconnexion") { google++ }
        compose.onNodeWithText("Continuer avec Google").performClick()
        compose.mainClock.advanceTimeBy(300)
        assertEquals(1, google)
    }

    @Config(qualifiers = "fr-w320dp-h568dp-xhdpi")
    @Test fun petitEcran() = montrer("02-petit", "Ce n'est pas le compte de ce téléphone. Choisissez le même compte qu'avant.")

    @Test fun seulementLeMemeCompte() {
        assertTrue(RepriseSession.memeCompte("a", "a"))
        assertFalse(RepriseSession.memeCompte("a", "b"))
        assertTrue(RepriseSession.memeAdresse("Boris@Exemple.fr", " boris@exemple.fr"))
        assertFalse(RepriseSession.memeAdresse("boris@exemple.fr", "autre@exemple.fr"))
    }
}
