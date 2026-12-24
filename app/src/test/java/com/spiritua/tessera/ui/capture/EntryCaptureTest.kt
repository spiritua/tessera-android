package com.spiritua.tessera.ui.capture

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import com.spiritua.tessera.ui.components.ChampEtat
import com.spiritua.tessera.ui.screens.GoogleButtonView
import com.spiritua.tessera.ui.components.LocalSkyMoment
import com.spiritua.tessera.ui.components.SkyMoment
import com.spiritua.tessera.ui.screens.LoginView
import com.spiritua.tessera.ui.screens.PinView
import com.spiritua.tessera.ui.screens.SetupWaitView
import com.spiritua.tessera.ui.screens.SignupView
import com.spiritua.tessera.ui.screens.StageRow
import com.spiritua.tessera.ui.screens.StageState
import com.spiritua.tessera.ui.screens.VerifyEmailView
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
 * Captures des écrans du parcours d'entrée « Nuit de Paris » (planches 01 à 05), rendues sur JVM
 * (Robolectric, graphismes natifs) avec les données d'exemple des maquettes. Ciel figé : 23 h, 23 déc., croissant.
 * Images : fichiers PNG dans app/build/nuit-captures (artefact « Luzelle-captures » de la CI).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [30], qualifiers = "fr-w412dp-h915dp-xhdpi", application = Application::class)
class EntryCaptureTest {

    @get:Rule val compose = createComposeRule()

    private val out = File("build/nuit-captures").apply { mkdirs() }

    private fun shot(name: String, moment: SkyMoment = NIGHT, content: @Composable () -> Unit) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalMotion provides false, LocalSkyMoment provides moment) {
                TesseraTheme { content() }
            }
        }
        compose.mainClock.advanceTimeBy(200)
        compose.onRoot().captureRoboImage(File(out, "$name.png").path)
    }

    @Composable
    private fun login() = LoginView(
        email = "camille.roux@orange.fr", onEmail = {}, password = "motdepasse12", onPassword = {},
        emailValid = true, busy = false, canSubmit = true, error = null, demo = false,
        onSubmit = {}, onForgot = {}, onSignup = {},
        google = { GoogleButtonView("Continuer avec Google", enabled = true, onClick = {}) },
    )

    @Test fun n01_connexion() = shot("01-connexion") { login() }

    /** Même écran, chemin Android 12+ (verre fumé par RenderEffect). */
    @Config(sdk = [34])
    @Test fun n01b_connexion_android14() = shot("01b-connexion-android14") { login() }

    @Test fun n02_inscription() = shot("02-inscription") {
        SignupView(
            handle = "camille_r", onHandle = {}, handleEtat = ChampEtat.Ok, handleHelp = "Format valide · 3 à 20 lettres, chiffres ou _",
            email = "camille.roux@gmial.con", onEmail = {}, emailEtat = ChampEtat.Erreur,
            emailHelp = "Domaine inconnu : vérifiez l'orthographe de l'adresse.",
            suggestionDomain = "gmail.com", onSuggestion = {},
            password = "Seine-nuit-2026", onPassword = {}, score = 3,
            passwordHelp = "Solide · 15 caractères.", passwordError = false,
            consent = true, onConsent = {}, onTerms = {}, onPrivacy = {},
            blocker = "Corrigez l'adresse e-mail pour continuer.", error = null, busy = false, ready = false,
            onSubmit = {}, onBack = {}, onLogin = {},
        )
    }

    @Test fun n03_verification() = shot("03-verification-email") {
        VerifyEmailView(
            email = "camille.roux@gmail.com", busy = false, message = null, resendSeconds = 42,
            onOpenMail = {}, onClicked = {}, onResend = {}, onChangeAddress = {}, onBack = {},
        )
    }

    @Test fun n04_attente() = shot("04-attente") {
        SetupWaitView(
            greeting = "Bonsoir Camille",
            stages = listOf(
                StageRow("Compte reconnu", StageState.Done),
                StageRow("E-mail vérifié", StageState.Done),
                StageRow("Ouverture du coffre sur ce téléphone…", StageState.Current, 12f, "Étape : publication des clés…"),
                StageRow("Ouverture de la boîte aux lettres", StageState.Todo),
            ),
            slow = true, error = null, onRetry = null, onBack = null, onDetails = {},
        )
    }

    @Test fun n04b_erreur() = shot("04b-erreur") {
        SetupWaitView(
            greeting = "Bonsoir Camille",
            stages = listOf(
                StageRow("Compte reconnu", StageState.Done),
                StageRow("E-mail vérifié", StageState.Done),
                StageRow("Ouverture du coffre sur ce téléphone", StageState.Failed, 30f, "Étape : publication des clés…"),
                StageRow("Ouverture de la boîte aux lettres", StageState.Todo),
            ),
            slow = false, error = "Le serveur ne répond pas. Vérifie ta connexion puis réessaie.",
            onRetry = {}, onBack = {}, onDetails = {},
        )
    }

    @Test fun n05_code() = shot("05-code-biometrie") {
        PinView(
            title = "Votre code secret", subtitle = "6 chiffres ou plus. Il ne quitte jamais ce téléphone.",
            stepLabel = true, entryLength = 4, message = null, hint = "Évitez 123456 ou votre date de naissance.",
            showBioToggle = true, bioToggle = true, onBioToggle = {}, bioKey = false, bioPassed = false,
            onDigit = {}, onDelete = {}, onBio = {}, canSubmit = false, submitLabel = "Continuer", onSubmit = {},
        )
    }

    /** Le ciel vivant au crépuscule (17 h 30) et à l'aube (7 h 45), pleine Lune. */
    @Test fun n06_ciel_crepuscule() = shot("06-ciel-crepuscule", NIGHT.copy(hour = 17.5f, moonAge = 14.5f)) { login() }

    @Test fun n07_ciel_aube() = shot("07-ciel-aube", NIGHT.copy(hour = 7.75f, moonAge = 22f, seed = 99L)) { login() }

    companion object {
        val NIGHT = SkyMoment(hour = 23f, dayOfYear = 357, moonAge = 4.5f, seed = 42L, timeMs = 4_200L)
    }
}
