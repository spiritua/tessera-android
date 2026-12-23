package com.spiritua.tessera.ui.screens

import com.spiritua.tessera.security.LoginThrottle
import com.spiritua.tessera.transport.firebase.FirebaseErrors
import com.spiritua.tessera.R
import androidx.compose.ui.res.stringResource
import com.spiritua.tessera.i18n.Tr
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.GoogleAuthProvider
import com.spiritua.tessera.di.AppContainer
import com.spiritua.tessera.security.PinManager
import com.spiritua.tessera.transport.AccountDeletionReport
import com.spiritua.tessera.ui.auth.GoogleSignIn
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.DangerButton
import com.spiritua.tessera.ui.components.GhostButton
import com.spiritua.tessera.ui.components.GlassCard
import com.spiritua.tessera.ui.components.TField
import com.spiritua.tessera.ui.components.TopBar
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import kotlinx.coroutines.launch

/**
 * Réglages → « Supprimer mon compte » (exigence Google Play) :
 *  1) explication de ce qui est supprimé / conservé ; 2) confirmation écrite « SUPPRIMER » ;
 *  3) code secret Luciole ; 4) réauthentification (mot de passe ou Google) — Firebase exige une
 *  connexion récente pour supprimer un compte, on la fait AVANT de toucher au serveur ;
 *  5) suppression serveur, suppression du compte de connexion, effacement local total.
 */
@Composable
fun AccountDeletionScreen(container: AppContainer, onBack: () -> Unit, onLegal: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val remote = container.transport.isRemote
    val provider = remember { container.transport.signInProvider() }
    var step by remember { mutableIntStateOf(1) }
    var typed by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var serverDone by remember { mutableStateOf<AccountDeletionReport?>(null) }

    fun finishLocally() {
        // Effacement local total : clés, code, messages, magasins chiffrés, fichiers temporaires.
        container.wipeEverything()
    }

    /** Étapes serveur après réauthentification réussie. Relançable (idempotent). */
    suspend fun runDeletion() {
        busy = true
        error = null
        try {
            if (remote) {
                if (serverDone == null) {
                    status = Tr.s(R.string.depart_cercles)
                    runCatching { container.circles.leaveAllForAccountDeletion() }
                    status = Tr.s(R.string.suppression_donnees_sur_serveur)
                    serverDone = container.transport.deleteAccountData().getOrThrow()
                }
                status = Tr.s(R.string.suppression_compte_connexion)
                container.transport.deleteAuthAccount().getOrThrow()
            }
            status = Tr.s(R.string.effacement_ce_telephone)
            finishLocally()
        } catch (e: Exception) {
            error = FirebaseErrors.safe(e, Tr.s(R.string.suppression_interrompue)) +
                Tr.s(R.string.rien_est_perdu_tu_peux)
            status = null
        } finally {
            busy = false
        }
    }

    Backdrop {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding()) {
            TopBar(stringResource(R.string.supprimer_mon_compte), stringResource(R.string.action_definitive_etape_sur_3, step), onBack = if (busy) null else onBack)
            Column(Modifier.padding(horizontal = 20.dp)) {
                when (step) {
                    1 -> {
                        GlassCard(Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.ce_qui_sera_supprime), style = TType.Heading)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                stringResource(R.string.compte_connexion_e_mail_identifiant) +
                                    stringResource(R.string.profil_pseudo_qui_redevient_libre) +
                                    stringResource(R.string.cles_publiques_prekeys) +
                                    stringResource(R.string.boite_messages_demandes_recus_reglages) +
                                    stringResource(R.string.pieces_jointes_tu_as_envoyees) +
                                    stringResource(R.string.cercles_tu_quittes_ceux_dont) +
                                    stringResource(R.string.appareils_lies_liste_cles_boites) +
                                    stringResource(R.string.sur_ce_telephone_cles_code),
                                style = TType.Body,
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(stringResource(R.string.ce_qui_peut_rester), style = TType.Heading)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                stringResource(R.string.messages_deja_deposes_chez_contacts) +
                                    stringResource(R.string.signalements_12_mois_au_plus) +
                                    stringResource(R.string.compteur_anti_abus_il_servi),
                                style = TType.Body,
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(stringResource(R.string.details_informations_legales_suppression), style = TType.Small.copy(color = TColors.Jade))
                        }
                        Spacer(Modifier.height(10.dp))
                        GhostButton(stringResource(R.string.lire_page_suppression_compte), Modifier.fillMaxWidth(), onClick = onLegal)
                        Spacer(Modifier.height(10.dp))
                        DangerButton(stringResource(R.string.continuer), Modifier.fillMaxWidth()) { step = 2 }
                    }
                    2 -> {
                        GlassCard(Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.confirme_deux_fois), style = TType.Heading)
                            Text(stringResource(R.string.ecris_supprimer_majuscules_puis_code), style = TType.Body)
                            Spacer(Modifier.height(10.dp))
                            TField(typed, { typed = it }, stringResource(R.string.delete_confirm_word), maxLength = 20)
                            Spacer(Modifier.height(8.dp))
                            TField(
                                pin, { v -> pin = v.filter { it.isDigit() }.take(12) }, stringResource(R.string.code_secret),
                                password = true, keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done,
                            )
                        }
                        error?.let { Spacer(Modifier.height(8.dp)); Text(it, style = TType.Small.copy(color = TColors.Gold)) }
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            GhostButton(stringResource(R.string.annuler), Modifier.weight(1f), onClick = onBack)
                            DangerButton(stringResource(R.string.valider), Modifier.weight(1f)) {
                                error = null
                                if (typed.trim() != Tr.s(R.string.delete_confirm_word)) { error = Tr.s(R.string.ecris_exactement_supprimer); return@DangerButton }
                                when (val r = container.pin.verify(pin)) {
                                    is PinManager.Result.Ok -> { pin = ""; step = 3 }
                                    is PinManager.Result.Wrong -> { pin = ""; error = Tr.s(R.string.code_incorrect) }
                                    is PinManager.Result.Wait -> { pin = ""; error = Tr.s(R.string.trop_essais_attends, r.seconds) }
                                    is PinManager.Result.WipeRequired -> { pin = ""; error = Tr.s(R.string.code_incorrect) }
                                }
                            }
                        }
                    }
                    else -> {
                        GlassCard(Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.derniere_verification), style = TType.Heading)
                            when {
                                !remote -> Text(stringResource(R.string.mode_demo_seules_donnees_ce), style = TType.Body)
                                provider == GoogleAuthProvider.PROVIDER_ID ->
                                    Text(stringResource(R.string.reconnecte_toi_avec_compte_google), style = TType.Body)
                                else -> {
                                    Text(stringResource(R.string.saisis_mot_passe_luciole_pour), style = TType.Body)
                                    Spacer(Modifier.height(10.dp))
                                    TField(password, { password = it }, stringResource(R.string.mot_passe), password = true, imeAction = ImeAction.Done)
                                }
                            }
                        }
                        status?.let { Spacer(Modifier.height(8.dp)); Text(it, style = TType.Small.copy(color = TColors.JadeLight)) }
                        error?.let { Spacer(Modifier.height(8.dp)); Text(it, style = TType.Small.copy(color = TColors.Gold)) }
                        serverDone?.let { r ->
                            if (!r.counterDeleted) {
                                Spacer(Modifier.height(6.dp))
                                Text(stringResource(R.string.compteur_anti_abus_etait_encore), style = TType.Small)
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        DangerButton(if (busy) stringResource(R.string.suppression) else stringResource(R.string.supprimer_definitivement), Modifier.fillMaxWidth()) {
                            if (busy) return@DangerButton
                            scope.launch {
                                error = null
                                if (remote) {
                                    busy = true
                                    status = Tr.s(R.string.verification_identite)
                                    val auth: Result<Unit> = if (provider == GoogleAuthProvider.PROVIDER_ID) {
                                        val activity = GoogleSignIn.findActivity(context)
                                        val clientId = GoogleSignIn.webClientId(context)
                                        if (activity == null || clientId == null) {
                                            Result.failure(IllegalStateException(Tr.s(R.string.connexion_google_indisponible_sur_cet)))
                                        } else {
                                            when (val t = GoogleSignIn.requestIdToken(activity, clientId)) {
                                                is GoogleSignIn.Outcome.Token -> container.transport.reauthenticateGoogle(t.idToken)
                                                is GoogleSignIn.Outcome.Cancelled -> Result.failure(IllegalStateException(Tr.s(R.string.verification_annulee)))
                                                is GoogleSignIn.Outcome.Failure -> Result.failure(IllegalStateException(t.message))
                                            }
                                        }
                                    } else if (provider == EmailAuthProvider.PROVIDER_ID || provider == null) {
                                        val wait = LoginThrottle.shared.waitMs()
                                        if (password.isEmpty()) {
                                            Result.failure(IllegalStateException(Tr.s(R.string.saisis_mot_passe)))
                                        } else if (wait > 0) {
                                            Result.failure(IllegalStateException(Tr.s(R.string.login_wait, ((wait + 999) / 1000).toInt())))
                                        } else {
                                            container.transport.reauthenticatePassword(password)
                                                .onSuccess { LoginThrottle.shared.onSuccess() }.onFailure { LoginThrottle.shared.onFailure() }
                                        }
                                    } else {
                                        Result.failure(IllegalStateException(Tr.s(R.string.methode_connexion_non_prise_charge)))
                                    }
                                    password = ""
                                    busy = false
                                    if (auth.isFailure) {
                                        status = null
                                        error = FirebaseErrors.safe(auth.exceptionOrNull(), Tr.s(R.string.verification_impossible))
                                        return@launch
                                    }
                                }
                                runDeletion()
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        if (!busy) GhostButton(stringResource(R.string.annuler), Modifier.fillMaxWidth(), onClick = onBack)
                    }
                }
                Spacer(Modifier.height(30.dp))
            }
        }
    }
}
