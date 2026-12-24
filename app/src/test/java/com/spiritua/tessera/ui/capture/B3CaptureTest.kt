package com.spiritua.tessera.ui.capture

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import org.robolectric.RuntimeEnvironment
import com.github.takahirom.roborazzi.captureRoboImage
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.ui.auth.SetupJournalView
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.LocalSkyMoment
import com.spiritua.tessera.ui.components.NavCapsule
import com.spiritua.tessera.ui.components.SkyMoment
import com.spiritua.tessera.ui.components.TSwitch
import com.spiritua.tessera.ui.nuit.EnTeteRetour
import com.spiritua.tessera.ui.nuit.LigneReglage
import com.spiritua.tessera.ui.nuit.MargeCarte
import com.spiritua.tessera.ui.screens.AmbianceSettings
import com.spiritua.tessera.ui.screens.AppareilUi
import com.spiritua.tessera.ui.screens.CercleUi
import com.spiritua.tessera.ui.screens.CirclesListView
import com.spiritua.tessera.ui.screens.ConstatUi
import com.spiritua.tessera.ui.screens.DeletionIntro
import com.spiritua.tessera.ui.screens.DevicesView
import com.spiritua.tessera.ui.screens.LanguageSetting
import com.spiritua.tessera.ui.screens.LegalDoc
import com.spiritua.tessera.ui.screens.LegalScreen
import com.spiritua.tessera.ui.screens.MembreUi
import com.spiritua.tessera.ui.screens.ReglagesActions
import com.spiritua.tessera.ui.screens.ReglagesUi
import com.spiritua.tessera.ui.screens.SettingsView
import com.spiritua.tessera.ui.screens.ShieldView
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
 * Captures des écrans refaits par l'agent B3 (planches 13 Cercles, 14 Bouclier, 15 Réglages et écrans annexes),
 * sur JVM avec les données d'exemple des maquettes. Ciel figé : 23 h, 23 déc., croissant.
 * Images : app/build/nuit-captures/b3-*.png.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [30], qualifiers = "fr-w412dp-h915dp-xhdpi", application = Application::class)
class B3CaptureTest {

    @get:Rule val compose = createComposeRule()

    private val out = File("build/nuit-captures").apply { mkdirs() }

    private fun shot(name: String, motion: Boolean = false, settle: (() -> Unit)? = null, content: @Composable () -> Unit) {
        compose.mainClock.autoAdvance = settle != null
        Tr.init(RuntimeEnvironment.getApplication())
        compose.setContent {
            CompositionLocalProvider(LocalMotion provides motion, LocalSkyMoment provides EntryCaptureTest.NIGHT) {
                TesseraTheme { content() }
            }
        }
        if (settle != null) settle() else compose.mainClock.advanceTimeBy(200)
        compose.onRoot().captureRoboImage(File(out, "b3-$name.png").path)
    }

    private fun m(i: String, c: Long) = MembreUi(i, Color(c))

    @Test fun n13_cercles() = shot("13-cercles") {
        CirclesListView(
            circles = listOf(
                CercleUi(
                    "bat", "Les Batignolles",
                    listOf(m("H", 0xFF6E5A80), m("N", 0xFF46608A), m("L", 0xFF5E7A58), m("C", 0xFF5E5080)),
                    "4 membres · message scellé", vault = 3 to 5,
                ),
                CercleUi("roux", "Famille Roux", emptyList(), "5 membres · message scellé"),
                CercleUi("atelier", "Atelier céramique", emptyList(), "3 membres · calme"),
            ),
            invitedCount = 0,
            subtitle = "De 3 à 8 proches. Le coffre s'ouvre à plusieurs.",
            canCreate = true,
            onBack = null, onOpen = {}, onNew = {},
        )
    }

    @Test fun n13b_cercles_vide() = shot("13b-cercles-vide") {
        CirclesListView(emptyList(), invitedCount = 1, subtitle = "De 3 à 8 proches. Le coffre s'ouvre à plusieurs.", canCreate = true, onBack = {}, onOpen = {}, onNew = {})
    }

    @Composable
    private fun shield() = Box(Modifier.fillMaxSize()) {
        ShieldView(
            heroTitle = "Tout est scellé",
            heroDetail = "Dernier contrôle il y a 2 minutes. Rien à faire de votre côté.",
            checks = listOf(
                ConstatUi("Chiffrement de bout en bout", "Signal"),
                ConstatUi("Captures et enregistrement bloqués"),
                ConstatUi("Verrouillage dès la sortie de l'appli"),
                ConstatUi("Code + empreinte"),
                ConstatUi("Clé matérielle", "StrongBox"),
                ConstatUi("Tout s'efface après 24 h", "partout", clock = true),
                ConstatUi("Sauvegarde des proches", "À jour"),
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
        NavCapsule(current = "bouclier", onTab = {}, onSeal = {}, modifier = Modifier.align(Alignment.BottomCenter))
    }

    @Test fun n14_bouclier() = shot("14-bouclier") { shield() }

    @Config(sdk = [34])
    @Test fun n14b_bouclier_android14() = shot("14b-bouclier-android14") { shield() }

    @Composable
    private fun settings() = SettingsView(
        ui = ReglagesUi(
            name = "camille_r", subtitle = "@camille_r",
            readVisible = true, shorthand = false, peek = true, biometric = true, wipeOnFails = false, relayOnly = false,
            mutedCount = 1, devicesCount = 2, version = "1.0", sauvegarde = "À jour",
        ),
        a = ReglagesActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}),
        ambiance = { AmbianceSettings() },
        language = { LanguageSetting() },
        fastDelivery = {
            LigneReglage("Livraison rapide", "Désactivée : réveil instantané par le serveur.", trailing = { TSwitch(false, {}) })
        },
        confirmWipe = false, onConfirmWipe = {},
    )

    @Test fun n15_reglages() = shot("15-reglages", motion = true) { settings() }

    /** Réglages en entier (écran très haut) pour relire toutes les sections. */
    @Config(qualifiers = "fr-w412dp-h2600dp-xhdpi")
    @Test fun n15b_reglages_complet() = shot("15b-reglages-complet", motion = true) { settings() }

    /** Choix de l'animal de profil : animaux animés, figés à un instant. */
    @Test fun n18_animal() = shot("18-animal", settle = { compose.waitUntil(8_000) { com.spiritua.tessera.ui.components.Portraits.enMemoire("renard-soiree") != null }; compose.mainClock.advanceTimeBy(300) }) {
        com.spiritua.tessera.ui.screens.AnimalView("camille_r", "renard-paris", {}, {}, instantFige = 33.3f)
    }

    @Test fun n16_journal() = shot("16-journal-diagnostic") {
        Backdrop {
            Box(Modifier.fillMaxSize().background(Color(0x9E03050A)), contentAlignment = Alignment.Center) {
                Box(Modifier.padding(horizontal = 21.dp)) {
                    SetupJournalView(
                        text = "22:41:03 connexion au compte · ok (412 ms)\n22:41:04 lecture du profil · ok\n22:41:04 vérification de l'appareil · ok\n" +
                            "22:41:05 publication des clés · délai dépassé (30 s)\n22:41:35 réseau : UNAVAILABLE",
                        copied = false, onCopy = {}, onClear = {}, onClose = {},
                    )
                }
            }
        }
    }

    @Test fun n17_legal() = shot("17-informations-legales") { LegalScreen(onBack = {}) }

    @Test fun n17b_legal_document() = shot("17b-conditions", settle = {
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Objet", substring = true).fetchSemanticsNodes().isNotEmpty() }
    }) { LegalScreen(onBack = {}, initial = LegalDoc.TERMS) }

    @Test fun n18_suppression() = shot("18-suppression-compte") {
        Backdrop {
            Column(Modifier.fillMaxSize()) {
                EnTeteRetour("Supprimer mon compte", "Action définitive · étape 1 sur 3", onBack = {})
                Column(Modifier.padding(horizontal = MargeCarte).padding(top = 13.dp)) { DeletionIntro(onLegal = {}, onContinue = {}) }
            }
        }
    }
}
