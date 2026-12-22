package com.spiritua.tessera.ui.screens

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
 *  3) code secret Tessera ; 4) réauthentification (mot de passe ou Google) — Firebase exige une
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
                    status = "Départ de tes Cercles…"
                    runCatching { container.circles.leaveAllForAccountDeletion() }
                    status = "Suppression de tes données sur le serveur…"
                    serverDone = container.transport.deleteAccountData().getOrThrow()
                }
                status = "Suppression du compte de connexion…"
                container.transport.deleteAuthAccount().getOrThrow()
            }
            status = "Effacement de ce téléphone…"
            finishLocally()
        } catch (e: Exception) {
            error = (e.message ?: "Suppression interrompue.") +
                " Rien n'est perdu : tu peux réessayer (les étapes déjà faites ne sont pas refaites)."
            status = null
        } finally {
            busy = false
        }
    }

    Backdrop {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding()) {
            TopBar("Supprimer mon compte", "Action définitive · étape $step sur 3", onBack = if (busy) null else onBack)
            Column(Modifier.padding(horizontal = 20.dp)) {
                when (step) {
                    1 -> {
                        GlassCard(Modifier.fillMaxWidth()) {
                            Text("Ce qui sera supprimé", style = TType.Heading)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "• ton compte de connexion (e-mail, identifiant)\n" +
                                    "• ton profil et ton @pseudo (qui redevient libre)\n" +
                                    "• tes clés publiques et prékeys\n" +
                                    "• ta boîte : messages et demandes reçus, réglages\n" +
                                    "• les pièces jointes que tu as envoyées et les autorisations de partage\n" +
                                    "• tes Cercles : tu les quittes (ceux dont tu es responsable sont dissous)\n" +
                                    "• tes appareils liés : liste, clés et boîtes sur le serveur\n" +
                                    "• sur ce téléphone : clés, code, contacts, messages",
                                style = TType.Body,
                            )
                            Spacer(Modifier.height(10.dp))
                            Text("Ce qui peut rester", style = TType.Heading)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "• les messages déjà déposés chez tes contacts : chiffrés, illisibles après 24 h, effacés par leurs téléphones\n" +
                                    "• les signalements (12 mois au plus)\n" +
                                    "• ton compteur anti-abus s'il a servi dans les dernières 24 h : il ne contient que des nombres et des dates, sans lien avec un profil, et l'Éditeur l'efface sous 30 jours",
                                style = TType.Body,
                            )
                            Spacer(Modifier.height(8.dp))
                            Text("Détails : Informations légales → Suppression du compte.", style = TType.Small.copy(color = TColors.Jade))
                        }
                        Spacer(Modifier.height(10.dp))
                        GhostButton("Lire la page « Suppression du compte »", Modifier.fillMaxWidth(), onClick = onLegal)
                        Spacer(Modifier.height(10.dp))
                        DangerButton("Continuer", Modifier.fillMaxWidth()) { step = 2 }
                    }
                    2 -> {
                        GlassCard(Modifier.fillMaxWidth()) {
                            Text("Confirme deux fois", style = TType.Heading)
                            Text("Écris SUPPRIMER en majuscules, puis ton code secret Tessera.", style = TType.Body)
                            Spacer(Modifier.height(10.dp))
                            TField(typed, { typed = it.take(20) }, "SUPPRIMER")
                            Spacer(Modifier.height(8.dp))
                            TField(
                                pin, { v -> pin = v.filter { it.isDigit() }.take(12) }, "Code secret",
                                password = true, keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done,
                            )
                        }
                        error?.let { Spacer(Modifier.height(8.dp)); Text(it, style = TType.Small.copy(color = TColors.Gold)) }
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            GhostButton("Annuler", Modifier.weight(1f), onClick = onBack)
                            DangerButton("Valider", Modifier.weight(1f)) {
                                error = null
                                if (typed.trim() != "SUPPRIMER") { error = "Écris exactement SUPPRIMER."; return@DangerButton }
                                when (val r = container.pin.verify(pin)) {
                                    is PinManager.Result.Ok -> { pin = ""; step = 3 }
                                    is PinManager.Result.Wrong -> { pin = ""; error = "Code incorrect." }
                                    is PinManager.Result.Wait -> { pin = ""; error = "Trop d'essais : attends ${r.seconds} s." }
                                }
                            }
                        }
                    }
                    else -> {
                        GlassCard(Modifier.fillMaxWidth()) {
                            Text("Dernière vérification", style = TType.Heading)
                            when {
                                !remote -> Text("Mode démo : seules les données de ce téléphone seront effacées.", style = TType.Body)
                                provider == GoogleAuthProvider.PROVIDER_ID ->
                                    Text("Reconnecte-toi avec ton compte Google pour prouver que c'est bien toi.", style = TType.Body)
                                else -> {
                                    Text("Saisis ton mot de passe Tessera pour prouver que c'est bien toi.", style = TType.Body)
                                    Spacer(Modifier.height(10.dp))
                                    TField(password, { password = it }, "Mot de passe", password = true, imeAction = ImeAction.Done)
                                }
                            }
                        }
                        status?.let { Spacer(Modifier.height(8.dp)); Text(it, style = TType.Small.copy(color = TColors.JadeLight)) }
                        error?.let { Spacer(Modifier.height(8.dp)); Text(it, style = TType.Small.copy(color = TColors.Gold)) }
                        serverDone?.let { r ->
                            if (!r.counterDeleted) {
                                Spacer(Modifier.height(6.dp))
                                Text("Ton compteur anti-abus était encore actif : il sera effacé par l'Éditeur sous 30 jours.", style = TType.Small)
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        DangerButton(if (busy) "Suppression…" else "Supprimer définitivement", Modifier.fillMaxWidth()) {
                            if (busy) return@DangerButton
                            scope.launch {
                                error = null
                                if (remote) {
                                    busy = true
                                    status = "Vérification de ton identité…"
                                    val auth: Result<Unit> = if (provider == GoogleAuthProvider.PROVIDER_ID) {
                                        val activity = GoogleSignIn.findActivity(context)
                                        val clientId = GoogleSignIn.webClientId(context)
                                        if (activity == null || clientId == null) {
                                            Result.failure(IllegalStateException("Connexion Google indisponible sur cet appareil."))
                                        } else {
                                            when (val t = GoogleSignIn.requestIdToken(activity, clientId)) {
                                                is GoogleSignIn.Outcome.Token -> container.transport.reauthenticateGoogle(t.idToken)
                                                is GoogleSignIn.Outcome.Cancelled -> Result.failure(IllegalStateException("Vérification annulée."))
                                                is GoogleSignIn.Outcome.Failure -> Result.failure(IllegalStateException(t.message))
                                            }
                                        }
                                    } else if (provider == EmailAuthProvider.PROVIDER_ID || provider == null) {
                                        if (password.isEmpty()) {
                                            Result.failure(IllegalStateException("Saisis ton mot de passe."))
                                        } else {
                                            container.transport.reauthenticatePassword(password)
                                        }
                                    } else {
                                        Result.failure(IllegalStateException("Méthode de connexion non prise en charge."))
                                    }
                                    password = ""
                                    busy = false
                                    if (auth.isFailure) {
                                        status = null
                                        error = auth.exceptionOrNull()?.message ?: "Vérification impossible."
                                        return@launch
                                    }
                                }
                                runDeletion()
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        if (!busy) GhostButton("Annuler", Modifier.fillMaxWidth(), onClick = onBack)
                    }
                }
                Spacer(Modifier.height(30.dp))
            }
        }
    }
}
