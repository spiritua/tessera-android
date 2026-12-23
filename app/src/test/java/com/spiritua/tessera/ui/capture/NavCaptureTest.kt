package com.spiritua.tessera.ui.capture

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.LocalSkyMoment
import com.spiritua.tessera.ui.components.NavCapsule
import com.spiritua.tessera.ui.theme.LocalMotion
import com.spiritua.tessera.ui.theme.TesseraTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Capture de la barre d'onglets « Nuit de Paris » (planches 06, 07, 16) : onglet Messages, puis Bouclier. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [30], qualifiers = "fr-w412dp-h915dp-xhdpi", application = Application::class)
class NavCaptureTest {
    @get:Rule val compose = createComposeRule()
    private val out = File("build/nuit-captures").apply { mkdirs() }

    private fun shot(name: String, current: String) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            Tr.init(LocalContext.current)
            CompositionLocalProvider(LocalMotion provides false, LocalSkyMoment provides EntryCaptureTest.NIGHT) {
                TesseraTheme {
                    Box(Modifier.fillMaxWidth().height(160.dp)) {
                        Backdrop { NavCapsule(current = current, onTab = {}, onSeal = {}, modifier = Modifier.align(Alignment.BottomCenter)) }
                    }
                }
            }
        }
        compose.mainClock.advanceTimeBy(200)
        compose.onRoot().captureRoboImage(File(out, "$name.png").path)
    }

    @Test fun barre_messages() = shot("nav-barre-messages", "messages")
    @Test fun barre_bouclier() = shot("nav-barre-bouclier", "bouclier")
}
