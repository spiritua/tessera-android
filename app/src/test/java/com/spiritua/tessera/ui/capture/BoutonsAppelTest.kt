package com.spiritua.tessera.ui.capture

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import com.github.takahirom.roborazzi.captureRoboImage
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.LocalSkyMoment
import com.spiritua.tessera.ui.components.Toits
import com.spiritua.tessera.ui.screens.ActiveCallView
import com.spiritua.tessera.ui.screens.Citation
import com.spiritua.tessera.ui.screens.CitationView
import com.spiritua.tessera.ui.screens.EcranOpaque
import com.spiritua.tessera.ui.screens.GlisserPourRepondre
import com.spiritua.tessera.ui.screens.ReponseEnCours
import com.spiritua.tessera.ui.theme.LocalMotion
import com.spiritua.tessera.ui.theme.TesseraTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Un vrai doigt bouge toujours un peu : les boutons d'appel doivent répondre quand même. Et le geste « répondre ». */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [30], qualifiers = "fr-w412dp-h915dp-xhdpi", application = Application::class)
class BoutonsAppelTest {
    @get:Rule val compose = createComposeRule()

    @Test fun boutonsAvecUnDoigtQuiTremble() {
        val vus = mutableListOf<String>()
        compose.setContent {
            Tr.init(LocalContext.current)
            CompositionLocalProvider(LocalMotion provides false, LocalSkyMoment provides EntryCaptureTest.NIGHT) {
                TesseraTheme {
                    EcranOpaque {
                        ActiveCallView(
                            name = "Léa", status = "00:12", live = true, words = listOf("lune", "zinc", "aube", "quai"), muted = false, speakerOn = false, cameraOn = false,
                            note = null, ended = false, onReduce = { vus += "reduire" }, onMute = { vus += "micro" }, onSpeaker = { vus += "son" }, onCamera = { vus += "camera" },
                            onMessage = { vus += "message" }, onHangUp = { vus += "raccrocher" }, onClose = {},
                        )
                    }
                }
            }
        }
        for (d in listOf("Couper le micro", "Activer le haut-parleur", "Allumer la caméra", "Raccrocher")) {
            compose.onNodeWithContentDescription(d, ignoreCase = true).performTouchInput {
                down(center); repeat(5) { moveBy(Offset(1.5f, 1f)) }; up()
            }
            compose.waitForIdle()
        }
        assertEquals(listOf("micro", "son", "camera", "raccrocher"), vus)
    }

    @Test fun glisserPourRepondre() {
        var n by mutableStateOf(0)
        var reaction by mutableStateOf<String?>("rien")
        compose.setContent {
            Tr.init(LocalContext.current)
            CompositionLocalProvider(LocalMotion provides false, LocalSkyMoment provides EntryCaptureTest.NIGHT) {
                TesseraTheme {
                    Backdrop(toits = Toits.Conversation) {
                        Column {
                            GlisserPourRepondre(true, { n++ }) { CitationView(Citation("a", "Léa", "Tu passes ce soir ?", false)) }
                            CitationView(Citation(null, "", "Message effacé", false))
                            com.spiritua.tessera.ui.screens.BarreReactions("amoureux", { reaction = it }, {}, {})
                            com.spiritua.tessera.ui.screens.PastilleReactions(listOf("pouceleve", "mortderire"), null)
                            ReponseEnCours(Citation("b", "Toi", "Message scellé · 22:41", true)) {}
                        }
                    }
                }
            }
        }
        val bulle = compose.onNodeWithText("Tu passes ce soir ?")
        bulle.performTouchInput { down(center); repeat(4) { moveBy(Offset(10f, 0f)) }; up() }
        compose.waitForIdle(); assertEquals(0, n)
        bulle.performTouchInput { down(center); repeat(14) { moveBy(Offset(14f, 0f)) }; up() }
        compose.waitForIdle(); assertEquals(1, n)
        compose.onRoot().captureRoboImage(File("build/nuit-captures", "r1-repondre.png").path)
    }
}
