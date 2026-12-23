package com.spiritua.tessera.ui.screens

import com.spiritua.tessera.transport.firebase.FirebaseErrors
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.google.firebase.auth.AuthCredential
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.spiritua.tessera.R
import com.spiritua.tessera.di.AppContainer
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.transport.firebase.ServerFunctions
import com.spiritua.tessera.ui.auth.GoogleSignIn
import com.spiritua.tessera.ui.components.DangerButton
import com.spiritua.tessera.ui.components.GhostButton
import com.spiritua.tessera.ui.components.GlassCard
import com.spiritua.tessera.ui.components.TField
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import kotlinx.coroutines.launch

/**
 * Après « Révoquer » (Bouclier → appareils) : la liste signée exclut déjà l'appareil des nouveaux
 * messages ; cette carte lui retire AUSSI sa session sur le serveur (fonction revoquerSessions, audit
 * AUD-02) après confirmation d'identité. Ce téléphone reste connecté ; les autres doivent se reconnecter.
 */
@Composable
fun RevokeSessionsCard(container: AppContainer, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val provider = remember { container.transport.signInProvider() }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var done by remember { mutableStateOf(false) }

    Spacer(Modifier.height(10.dp))
    GlassCard(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.sessions_titre), style = TType.Label)
        Spacer(Modifier.height(6.dp))
        Text(stringResource(R.string.sessions_explication), style = TType.Small)
        if (!done) {
            Spacer(Modifier.height(10.dp))
            if (provider == GoogleAuthProvider.PROVIDER_ID) {
                Text(stringResource(R.string.reconnecte_toi_avec_compte_google), style = TType.Small.copy(color = TColors.Text))
            } else {
                TField(password, { password = it }, stringResource(R.string.mot_passe), password = true, imeAction = ImeAction.Done)
            }
        }
        status?.let { Spacer(Modifier.height(8.dp)); Text(it, style = TType.Small.copy(color = TColors.JadeLight)) }
        error?.let { Spacer(Modifier.height(8.dp)); Text(it, style = TType.Small.copy(color = TColors.Gold)) }
        Spacer(Modifier.height(10.dp))
        if (!done) {
            DangerButton(if (busy) stringResource(R.string.sessions_en_cours) else stringResource(R.string.sessions_bouton), Modifier.fillMaxWidth()) {
                if (busy) return@DangerButton
                scope.launch {
                    error = null
                    busy = true
                    val credential: Result<AuthCredential> = if (provider == GoogleAuthProvider.PROVIDER_ID) {
                        val activity = GoogleSignIn.findActivity(context)
                        val clientId = GoogleSignIn.webClientId(context)
                        if (activity == null || clientId == null) {
                            Result.failure(IllegalStateException(Tr.s(R.string.connexion_google_indisponible_sur_cet)))
                        } else {
                            when (val t = GoogleSignIn.requestIdToken(activity, clientId)) {
                                is GoogleSignIn.Outcome.Token -> Result.success(GoogleAuthProvider.getCredential(t.idToken, null))
                                is GoogleSignIn.Outcome.Cancelled -> Result.failure(IllegalStateException(Tr.s(R.string.verification_annulee)))
                                is GoogleSignIn.Outcome.Failure -> Result.failure(IllegalStateException(t.message))
                            }
                        }
                    } else if (provider == EmailAuthProvider.PROVIDER_ID || provider == null) {
                        val email = FirebaseAuth.getInstance().currentUser?.email
                        when {
                            password.isEmpty() -> Result.failure(IllegalStateException(Tr.s(R.string.saisis_mot_passe)))
                            email == null -> Result.failure(IllegalStateException(Tr.s(R.string.methode_connexion_non_prise_charge)))
                            else -> Result.success(EmailAuthProvider.getCredential(email, password))
                        }
                    } else {
                        Result.failure(IllegalStateException(Tr.s(R.string.methode_connexion_non_prise_charge)))
                    }
                    password = ""
                    val cred = credential.getOrElse {
                        busy = false
                        error = FirebaseErrors.safe(it, Tr.s(R.string.sessions_service_indisponible))
                        return@launch
                    }
                    status = Tr.s(R.string.sessions_en_cours)
                    when (val r = ServerFunctions.revokeAllSessions(cred)) {
                        ServerFunctions.Outcome.Ok -> { status = Tr.s(R.string.sessions_ok); done = true }
                        ServerFunctions.Outcome.OkButSignedOut -> { status = Tr.s(R.string.sessions_ok_reconnecte_toi); done = true }
                        is ServerFunctions.Outcome.Failed -> { status = null; error = r.message }
                    }
                    busy = false
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        if (!busy) GhostButton(if (done) stringResource(R.string.sessions_fermer) else stringResource(R.string.sessions_plus_tard), Modifier.fillMaxWidth(), onClick = onClose)
    }
}
