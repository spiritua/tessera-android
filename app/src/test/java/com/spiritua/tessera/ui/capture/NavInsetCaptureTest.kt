package com.spiritua.tessera.ui.capture

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.GlassCard
import com.spiritua.tessera.ui.components.JadeButton
import com.spiritua.tessera.ui.components.LocalNavBarShown
import com.spiritua.tessera.ui.components.LocalSkyMoment
import com.spiritua.tessera.ui.components.NavCapsule
import com.spiritua.tessera.ui.screens.AppareilUi
import com.spiritua.tessera.ui.screens.CercleUi
import com.spiritua.tessera.ui.screens.CirclesListView
import com.spiritua.tessera.ui.screens.ConstatUi
import com.spiritua.tessera.ui.screens.DevicesView
import com.spiritua.tessera.ui.screens.MembreUi
import com.spiritua.tessera.ui.screens.ProcheEtat
import com.spiritua.tessera.ui.screens.ProcheLigne
import com.spiritua.tessera.ui.screens.ProchesView
import com.spiritua.tessera.ui.screens.ShieldView
import com.spiritua.tessera.ui.screens.TabColumn
import com.spiritua.tessera.ui.theme.LocalMotion
import com.spiritua.tessera.ui.theme.TType
import com.spiritua.tessera.ui.theme.TesseraTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Écrans sous la barre d'onglets, défilés jusqu'en bas : le dernier élément (bouton « Nouveau Cercle »,
 * « Lier un nouvel appareil », panneau @pseudo, fin de liste) doit rester au-dessus de la barre.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [30], qualifiers = "fr-w412dp-h915dp-xhdpi", application = Application::class)
class NavInsetCaptureTest {
    @get:Rule val compose = createComposeRule()
    private val out = File("build/nuit-captures").apply { mkdirs() }

    private fun shot(name: String, tab: String, content: @Composable () -> Unit) {
        compose.setContent {
            Tr.init(LocalContext.current)
            CompositionLocalProvider(LocalMotion provides false, LocalSkyMoment provides EntryCaptureTest.NIGHT, LocalNavBarShown provides true) {
                TesseraTheme {
                    Box(Modifier.fillMaxSize()) {
                        content()
                        NavCapsule(current = tab, onTab = {}, onSeal = {}, modifier = Modifier.align(Alignment.BottomCenter))
                    }
                }
            }
        }
        compose.waitForIdle()
        repeat(4) {
            compose.onAllNodes(hasScrollAction()).onFirst().performTouchInput { swipeUp(durationMillis = 300) }
            compose.waitForIdle()
        }
        compose.mainClock.advanceTimeBy(1500)
        compose.onRoot().captureRoboImage(File(out, "$name.png").path)
    }

    private fun m(i: String, c: Long) = MembreUi(i, Color(c))

    @Test fun proches() = shot("nav-bas-proches", "proches") {
        ProchesView(
            proches = listOf(
                ProcheLigne("h", "Hugo Lefèvre", "@hugo.lfv", ProcheEtat.VuEnVrai, Color(0xFF45384E)),
                ProcheLigne("i", "Inès Benali", "@ines.bnl", ProcheEtat.VuEnVrai, Color(0xFF2E3B55)),
                ProcheLigne("l", "Léa Martin", "@lea.mtn", ProcheEtat.VuEnVrai, Color(0xFF3B4A3A)),
                ProcheLigne("m", "Maman", "@sylvie.r", ProcheEtat.ParPseudo, Color(0xFF4A3B36)),
                ProcheLigne("t", "Théo Garnier", "@theo.g", ProcheEtat.ParPseudo, Color(0xFF33404A)),
            ),
            onScanQr = {}, onPseudo = {}, onProche = {}, onBack = null, bottomSpace = 34.dp,
            pseudoPanel = {
                Text("Ajouter par @pseudo", style = TType.T15)
                Spacer(Modifier.height(13.dp))
                JadeButton("Envoyer la demande (dernier élément)", Modifier.fillMaxWidth()) {}
            },
        )
    }

    @Test fun cercles() = shot("nav-bas-cercles", "cercles") {
        CirclesListView(
            circles = listOf(
                CercleUi("bat", "Les Batignolles", listOf(m("H", 0xFF6E5A80), m("N", 0xFF46608A), m("L", 0xFF5E7A58)), "4 membres · message scellé", vault = 3 to 5),
                CercleUi("roux", "Famille Roux", emptyList(), "5 membres · message scellé"),
                CercleUi("atelier", "Atelier céramique", emptyList(), "3 membres · calme"),
                CercleUi("run", "Course du dimanche", emptyList(), "6 membres · calme"),
                CercleUi("club", "Club de lecture", emptyList(), "4 membres · calme"),
            ),
            invitedCount = 1, subtitle = "De 3 à 8 proches. Le coffre s'ouvre à plusieurs.", canCreate = true,
            onBack = null, onOpen = {}, onNew = {},
        )
    }

    @Test fun bouclier() = shot("nav-bas-bouclier", "bouclier") {
        ShieldView(
            heroTitle = "Tout est scellé",
            heroDetail = "Dernier contrôle il y a 2 minutes. Rien à faire de votre côté.",
            checks = listOf(
                ConstatUi("Chiffrement de bout en bout", "Signal"), ConstatUi("Captures et enregistrement bloqués"),
                ConstatUi("Verrouillage dès la sortie de l'appli"), ConstatUi("Code + empreinte"),
                ConstatUi("Clé matérielle", "StrongBox"), ConstatUi("Tout s'efface après 24 h", "partout", clock = true),
            ),
            devices = {
                DevicesView(
                    devices = listOf(
                        AppareilUi("Pixel 8", "Ce téléphone · principal", current = true),
                        AppareilUi("Galaxy Tab S9", "Lié par QR · n° 2", current = false, tablet = true, onRevoke = {}),
                    ),
                    note = null, canLink = true, onLink = {}, info = null,
                )
            },
        )
    }

    @Composable
    private fun tabColumnDemo(title: String, items: Int) = Backdrop {
        TabColumn {
            Text(title, style = TType.Display, modifier = androidx.compose.ui.Modifier.height(80.dp))
            repeat(items) { i ->
                GlassCard(Modifier.fillMaxWidth()) {
                    Text(if (i == items - 1) "Dernier élément de la liste" else "Élément ${i + 1}", style = TType.Heading)
                    Text("Contenu d'exemple", style = TType.Small)
                }
                Spacer(Modifier.height(13.dp))
            }
        }
    }

    @Test fun mosaique() = shot("nav-bas-mosaique", "") { tabColumnDemo("Mosaïque", 8) }

    @Test fun demandes() = shot("nav-bas-demandes", "") { tabColumnDemo("Demandes de partage", 8) }
}
