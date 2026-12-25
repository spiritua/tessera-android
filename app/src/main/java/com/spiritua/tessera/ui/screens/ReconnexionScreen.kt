package com.spiritua.tessera.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.google.firebase.auth.FirebaseAuth
import com.spiritua.tessera.R
import com.spiritua.tessera.di.AppContainer
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.security.InputRules
import com.spiritua.tessera.security.LoginThrottle
import com.spiritua.tessera.transport.AuthOutcome
import com.spiritua.tessera.ui.auth.AccountSetup
import com.spiritua.tessera.ui.auth.GoogleSignIn
import com.spiritua.tessera.ui.components.Avatar
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.GhostButton
import com.spiritua.tessera.ui.components.InputErrors
import com.spiritua.tessera.ui.components.JadeButton
import com.spiritua.tessera.ui.components.TField
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/*
 * Session du serveur perdue (jeton refusé ou révoqué, mot de passe changé…) alors que ce téléphone garde le compte :
 * sans cet écran, l'appli montrait une boîte vide et « Non connecté » à chaque envoi. On rouvre la session du MÊME compte ;
 * contacts, clés, Cercles et messages du téléphone ne sont jamais touchés.
 */

/** Ce téléphone peut-il rouvrir la session avec le compte [uid] / [email] ? Règles pures, testées. */
object RepriseSession {
    /** Seul le compte déjà présent sur le téléphone peut rouvrir la session. */
    fun memeCompte(attendu: String, recu: String): Boolean = attendu.isBlank() || attendu == recu

    /** Compte Google choisi : contrôlé AVANT la connexion, pour ne jamais créer un autre compte par erreur. */
    fun memeAdresse(attendue: String, recue: String): Boolean = attendue.isBlank() || attendue.trim().equals(recue.trim(), ignoreCase = true)
}

/** uid de la session Firebase, null si elle est fermée. Toujours non nul hors serveur réel (démonstration). */
@Composable
fun rememberSessionServeur(container: AppContainer): State<String?> {
    val uid = remember(container.transport) { mutableStateOf(if (container.transport.isRemote) container.transport.currentUid() else "demo") }
    if (container.transport.isRemote) {
        DisposableEffect(container.transport) {
            val auth = FirebaseAuth.getInstance()
            val ecoute = FirebaseAuth.AuthStateListener { uid.value = it.currentUser?.uid }
            auth.addAuthStateListener(ecoute)
            onDispose { auth.removeAuthStateListener(ecoute) }
        }
    }
    return uid
}

@Composable
fun ReconnexionScreen(container: AppContainer) {
    val compte = remember { container.account.state.value }
    val context = LocalContext.current
    val clientId = remember { GoogleSignIn.webClientId(context) }
    var email by remember { mutableStateOf(compte.email) }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    /** Vrai si la session ouverte est bien celle du compte de ce téléphone ; sinon elle est refermée. */
    suspend fun accepter(r: AuthOutcome): Boolean = when (r) {
        is AuthOutcome.Failure -> { message = r.message; false }
        is AuthOutcome.Ok -> if (RepriseSession.memeCompte(compte.uid, r.uid)) true else {
            container.transport.signOut()
            message = Tr.s(R.string.reprise_autre_compte)
            false
        }
    }
    fun lancer(action: suspend () -> Unit) {
        if (busy) return
        busy = true; message = null
        scope.launch {
            try { action() } catch (e: CancellationException) { throw e } catch (e: Exception) { message = AccountSetup.userMessage(e) } finally {
                password = ""; busy = false
            }
        }
    }

    ReconnexionView(
        handle = compte.handle, email = email, emailConnu = compte.email.isNotBlank(), onEmail = { email = it.trim() },
        password = password, onPassword = { password = it; message = null }, busy = busy, message = message,
        google = clientId != null,
        onSubmit = submit@{
            val check = InputRules.checkEmail(email)
            if (!check.ok) { message = InputErrors.email(check.problem!!); return@submit }
            val attente = LoginThrottle.shared.waitMs()
            if (attente > 0) { message = Tr.s(R.string.login_wait, ((attente + 999) / 1000).toInt()); return@submit }
            lancer {
                val r = container.transport.signIn(check.address!!, password)
                if (r is AuthOutcome.Failure) LoginThrottle.shared.onFailure() else LoginThrottle.shared.onSuccess()
                accepter(r)
            }
        },
        onGoogle = google@{
            val activity = GoogleSignIn.findActivity(context)
            if (activity == null || clientId == null) { message = Tr.s(R.string.connexion_google_indisponible); return@google }
            lancer {
                when (val t = GoogleSignIn.requestIdToken(activity, clientId)) {
                    is GoogleSignIn.Outcome.Cancelled -> Unit
                    is GoogleSignIn.Outcome.Failure -> message = t.message
                    is GoogleSignIn.Outcome.Token ->
                        if (!RepriseSession.memeAdresse(compte.email, t.email)) message = Tr.s(R.string.reprise_autre_compte)
                        else accepter(container.transport.signInWithGoogle(t.idToken))
                }
            }
        },
        onForgot = {
            lancer {
                message = Tr.s(if (email.isNotBlank() && container.transport.sendPasswordReset(email)) R.string.reprise_lien_envoye else R.string.reprise_lien_echec)
            }
        },
    )
}

@Composable
fun ReconnexionView(
    handle: String, email: String, emailConnu: Boolean, onEmail: (String) -> Unit,
    password: String, onPassword: (String) -> Unit,
    busy: Boolean, message: String?, google: Boolean,
    onSubmit: () -> Unit, onGoogle: () -> Unit, onForgot: () -> Unit,
) {
    Backdrop {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().navigationBarsPadding().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            Avatar(handle.ifBlank { "L" }, teinteCercle(handle), size = 84.dp)
            Spacer(Modifier.height(14.dp))
            Text(stringResource(R.string.reprise_titre), style = TType.T26, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.reprise_texte), style = TType.Body, textAlign = TextAlign.Center)
            Spacer(Modifier.height(20.dp))
            if (google) {
                GoogleButtonView(stringResource(R.string.continuer_avec_google), enabled = !busy, onClick = onGoogle)
                Spacer(Modifier.height(16.dp))
            }
            if (emailConnu) Text(email, style = TType.Body.copy(color = TColors.Ivoire), textAlign = TextAlign.Center)
            else TField(email, onEmail, stringResource(R.string.reprise_email), Modifier.fillMaxWidth(), keyboardType = KeyboardType.Email)
            Spacer(Modifier.height(10.dp))
            TField(password, onPassword, stringResource(R.string.mot_passe), Modifier.fillMaxWidth(), password = true, imeAction = ImeAction.Done)
            message?.let {
                Spacer(Modifier.height(10.dp))
                Text(it, style = TType.Small.copy(color = TColors.Gold), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }
            Spacer(Modifier.height(14.dp))
            JadeButton(
                stringResource(if (busy) R.string.reprise_en_cours else R.string.reprise_bouton), Modifier.fillMaxWidth(),
                enabled = !busy && email.isNotBlank() && password.isNotEmpty(), onClick = onSubmit,
            )
            Spacer(Modifier.height(8.dp))
            GhostButton(stringResource(R.string.mot_passe_oublie), Modifier.fillMaxWidth(), enabled = !busy, onClick = onForgot)
        }
    }
}
