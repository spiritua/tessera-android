package com.spiritua.tessera.ui.capture

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.ui.components.LocalPortraits
import com.spiritua.tessera.ui.components.LocalSkyMoment
import com.spiritua.tessera.ui.components.Portraits
import com.spiritua.tessera.ui.screens.CercleARejoindreUi
import com.spiritua.tessera.ui.screens.ErreurCle
import com.spiritua.tessera.ui.screens.EtapeSauvegarde
import com.spiritua.tessera.ui.screens.RenvoiUi
import com.spiritua.tessera.ui.screens.SauvegardeActions
import com.spiritua.tessera.ui.screens.SauvegardeView
import com.spiritua.tessera.ui.theme.LocalMotion
import com.spiritua.tessera.ui.theme.TesseraTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Captures de chaque état de l'écran Sauvegarde (build/nuit-captures/sv-*.png). Clé d'exemple, proches inventés. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [30], qualifiers = "fr-w412dp-h915dp-xhdpi", application = Application::class)
class SauvegardeCaptureTest {
    @get:Rule val compose = createComposeRule()

    private val out = File("build/nuit-captures").apply { mkdirs() }
    private val animaux = mapOf(
        "ines" to "tigre-sport", "leo_m" to "chat-paris", "sami" to "lapin-pluie", "nora" to "koala-hiver", "hugo" to "ours-soiree",
        "camille_r" to "renard-paris", "jules" to "panda-fete",
    )
    private val cinq = listOf("ines", "leo_m", "sami", "nora", "hugo")
    private val cle = "K7QM2 XFD9R TAHW4 PC3NE V8YJ6 BGSTM".split(' ')
    private val date = "24 décembre 2026 à 21:12"
    private val cercles = listOf(
        CercleARejoindreUi("a", "Les Batignolles", "Demandez à @ines de vous réinviter."),
        CercleARejoindreUi("b", "Famille Roux", "Vous en étiez responsable : à recréer."),
    )

    private fun shot(name: String, etape: EtapeSauvegarde) {
        Tr.init(RuntimeEnvironment.getApplication())
        val app = RuntimeEnvironment.getApplication()
        // Portraits décodés d'avance : l'image est dessinée dès la première composition.
        animaux.values.forEach { code -> Portraits.info(app, code)?.let { Portraits.charger(app, it) } }
        compose.mainClock.autoAdvance = false
        compose.setContent { Cadre { SauvegardeView(etape, SauvegardeActions(), onBack = {}) } }
        compose.mainClock.advanceTimeBy(900)
        compose.onRoot().captureRoboImage(File(out, "sv-$name.png").path)
    }

    @Composable
    private fun Cadre(contenu: @Composable () -> Unit) =
        CompositionLocalProvider(LocalMotion provides false, LocalSkyMoment provides EntryCaptureTest.NIGHT, LocalPortraits provides animaux) {
            TesseraTheme { contenu() }
        }

    @Test fun n01_inactive() = shot("01-inactive", EtapeSauvegarde.Inactive())
    @Test fun n02_cle() = shot("02-cle", EtapeSauvegarde.Cle(cle, remplace = false))
    @Test fun n03_changer() = shot("03-changer-de-cle", EtapeSauvegarde.Cle(cle, remplace = true))
    @Test fun n04_confirmer() = shot("04-confirmer", EtapeSauvegarde.Confirmer("k7qm2 xfd9r tah"))
    @Test fun n05_erreur() = shot("05-confirmer-erreur", EtapeSauvegarde.Confirmer("K7QM2XFD9RTAHW4PC3NEV8YJ7BGSTM", ErreurCle("Le groupe 5 n’est pas celui de la clé affichée.", 5)))
    @Test fun n06_active() = shot("06-active", EtapeSauvegarde.Active(date, cinq, info = "Sauvegarde créée. Gardez votre clé en lieu sûr."))
    @Test fun n07_attente() = shot("07-en-attente", EtapeSauvegarde.Active(date, cinq, enAttente = true))
    @Test fun n08_conflit() = shot(
        "08-conflit",
        EtapeSauvegarde.Active(date, cinq, aVerifier = "Un autre téléphone a modifié la sauvegarde. Restaurez-la ici ou remplacez-la.", restaurable = true, remplacable = true),
    )
    @Config(qualifiers = "fr-w412dp-h1100dp-xhdpi")
    @Test fun n09_supprimer() = shot("09-supprimer", EtapeSauvegarde.Active(date, cinq, suppression = true))
    @Test fun n10_existante() = shot("10-existante", EtapeSauvegarde.Existante(date))
    @Test fun n11_proposer() = shot("11-nouveau-telephone", EtapeSauvegarde.Saisir(date, ""))
    @Test fun n12_faute() = shot("12-faute-de-copie", EtapeSauvegarde.Saisir(date, "K7QM2XFD9RTAHW4PC3NEV8YJ7BGSTM", ErreurCle("La clé contient une faute de copie. Relisez-la groupe par groupe.")))
    @Test fun n13_apercu() = shot("13-apercu", EtapeSauvegarde.Apercu(date, 5, 2))
    @Test fun n14_retrouves() = shot("14-retrouves", EtapeSauvegarde.Retrouves(cinq, RenvoiUi(5, 5), cercles))
    @Config(qualifiers = "fr-w412dp-h1500dp-xhdpi")
    @Test fun n15_progression() = shot(
        "15-progression",
        EtapeSauvegarde.Retrouves(cinq + listOf("camille_r", "jules", "zoe", "karim", "marguerite_du_9e") + (1..32).map { "proche_$it" }, RenvoiUi(20, 42, 1), cercles, listOf("jules")),
    )
    @Config(qualifiers = "fr-w412dp-h1300dp-xhdpi")
    @Test fun n16_reprise() = shot("16-active-reprise", EtapeSauvegarde.Active(date, cinq, renvoi = RenvoiUi(20, 42), cercles = cercles))
    @Test fun n17_indisponible() = shot("17-indisponible", EtapeSauvegarde.Indisponible("La sauvegarde se gère depuis votre téléphone principal.", reessayer = false))

    @Config(qualifiers = "en-w412dp-h915dp-xhdpi")
    @Test fun n18_anglais() = shot("18-anglais-retrouves", EtapeSauvegarde.Retrouves(cinq, RenvoiUi(3, 5), emptyList()))

    /** Petit écran et grande police : rien ne doit être coupé. */
    @Config(qualifiers = "fr-w320dp-h640dp-xhdpi", fontScale = 1.3f)
    @Test fun n19_petit() = shot("19-petit-ecran", EtapeSauvegarde.Cle(cle, remplace = true))
}
