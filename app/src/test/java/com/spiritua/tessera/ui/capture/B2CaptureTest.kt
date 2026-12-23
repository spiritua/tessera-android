package com.spiritua.tessera.ui.capture

import android.app.Application
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import com.spiritua.tessera.ui.components.LocalSkyMoment
import com.spiritua.tessera.ui.components.SkyMoment
import com.spiritua.tessera.ui.screens.ActiveCallView
import com.spiritua.tessera.ui.screens.AjoutQrView
import com.spiritua.tessera.ui.screens.DemandeProcheView
import com.spiritua.tessera.ui.screens.IncomingCallView
import com.spiritua.tessera.ui.screens.ProcheEtat
import com.spiritua.tessera.ui.screens.ProcheLigne
import com.spiritua.tessera.ui.screens.ProchesView
import com.spiritua.tessera.ui.theme.LocalMotion
import com.spiritua.tessera.ui.theme.TesseraTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Captures « Nuit de Paris » B2 : appel entrant, appel en cours (4 mots), proches (sceau « Vu en vrai »), ajout par QR
 * (planches 09 à 12), sur JVM avec les données des maquettes. Ciel figé : 23 h, 23 déc., croissant.
 * Images : app/build/nuit-captures/b2-*.png (artefact « Luciole-captures »).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [30], qualifiers = "fr-w412dp-h915dp-xhdpi", application = Application::class)
class B2CaptureTest {

    @get:Rule val compose = createComposeRule()

    private val out = File("build/nuit-captures").apply { mkdirs() }

    private fun shot(name: String, content: @Composable () -> Unit) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalMotion provides false, LocalSkyMoment provides NIGHT) {
                TesseraTheme { content() }
            }
        }
        compose.mainClock.advanceTimeBy(200)
        compose.onRoot().captureRoboImage(File(out, "$name.png").path)
    }

    @Test fun b2_09_appel_entrant() = shot("b2-09-appel-entrant") {
        IncomingCallView(
            name = "Léa Martin", handle = "@lea.mtn", video = false, note = null,
            replies = listOf("Je te rappelle", "Je ne peux pas, écris-moi"), onReply = {},
            onReject = {}, onAccept = {},
        )
    }

    @Test fun b2_10_appel_en_cours() = shot("b2-10-appel-en-cours") {
        ActiveCallView(
            name = "Léa Martin", status = "04:12", live = true,
            words = listOf("lanterne", "zinc", "pavé", "aube"),
            muted = false, speakerOn = true, cameraOn = false, note = null, ended = false,
            onReduce = {}, onMute = {}, onSpeaker = {}, onCamera = {}, onMessage = {}, onHangUp = {}, onClose = {},
        )
    }

    @Test fun b2_11_proches() = shot("b2-11-proches") {
        // Teintes d'avatar de la maquette (en vrai : choisies d'après le pseudo).
        ProchesView(
            proches = listOf(
                ProcheLigne("h", "Hugo Lefèvre", "@hugo.lfv", ProcheEtat.VuEnVrai, Color(0xFF45384E)),
                ProcheLigne("i", "Inès Benali", "@ines.bnl", ProcheEtat.VuEnVrai, Color(0xFF2E3B55)),
                ProcheLigne("l", "Léa Martin", "@lea.mtn", ProcheEtat.VuEnVrai, Color(0xFF3B4A3A)),
                ProcheLigne("m", "Maman", "@sylvie.r", ProcheEtat.ParPseudo, Color(0xFF4A3B36)),
            ),
            onScanQr = {}, onPseudo = {}, onProche = {}, onBack = null,
            demandes = {
                DemandeProcheView(
                    "nora.b", viaQr = false, busy = false, error = null, onAccept = {}, onRefuse = {},
                    modifier = Modifier.padding(bottom = 13.dp), teinte = Color(0xFF2E3B55),
                )
            },
        )
    }

    /** Demande dont l'acceptation a échoué : message et « Réessayer ». */
    @Test fun b2_11b_demande_echec() = shot("b2-11b-demande-echec") {
        ProchesView(
            proches = emptyList(), onScanQr = {}, onPseudo = {}, onProche = {}, onBack = {},
            demandes = {
                DemandeProcheView("nora.b", viaQr = true, busy = false, error = "Le serveur ne répond pas.", onAccept = {}, onRefuse = {}, modifier = Modifier.padding(bottom = 13.dp))
            },
        )
    }

    @Test fun b2_12_ajout_qr() = shot("b2-12-ajout-qr") {
        AjoutQrView(
            handle = "camille_r", payload = SAMPLE_QR, secondsLeft = 261, hidden = false,
            onShowAgain = {}, onBack = {}, onScan = {},
        )
    }

    @Test fun b2_12b_qr_masque() = shot("b2-12b-qr-masque") {
        AjoutQrView(handle = "camille_r", payload = null, secondsLeft = 0, hidden = true, onShowAgain = {}, onBack = {}, onScan = {})
    }

    companion object {
        val NIGHT = SkyMoment(hour = 23f, dayOfYear = 357, moonAge = 4.5f, seed = 42L, timeMs = 4_200L)
        /** Même forme et même longueur qu'un vrai QR de contact (contenu fictif). */
        const val SAMPLE_QR = "TESSERA1|k3Xw9QpL2mVb7RtY5nZc8HdF4sJa|camille_r|" +
            "A1b2C3d4E5f6G7h8I9j0K1l2M3n4O5p6Q7r8S9t0U1v2|w3X4y5Z6a7B8c9D0e1F2g3H4i5J6k7L8m9N0o1P2q3R"
    }
}
