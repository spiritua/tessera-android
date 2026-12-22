package com.spiritua.tessera.ui.screens

import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.spiritua.tessera.di.AppContainer
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.GlassCard
import com.spiritua.tessera.ui.components.JadeButton
import com.spiritua.tessera.ui.components.TField
import com.spiritua.tessera.ui.components.TIcons
import com.spiritua.tessera.ui.components.TopBar
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Mot de passe oublié : e-mail de réinitialisation (Firebase Auth). Le message est le même que le
 * compte existe ou non : personne ne peut savoir qui a un compte Tessera.
 */
@Composable
fun ForgotPasswordScreen(container: AppContainer, onBack: () -> Unit) {
    var email by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var sent by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Backdrop {
        Column(Modifier.fillMaxSize().imePadding().navigationBarsPadding().verticalScroll(rememberScrollState())) {
            TopBar("Mot de passe oublié", "Un lien de réinitialisation par e-mail", onBack = onBack)
            Column(Modifier.padding(horizontal = 24.dp)) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "Saisis l'adresse de ton compte. Le nouveau mot de passe ne donne accès qu'au compte : " +
                        "tes messages restent chiffrés sur ton téléphone, protégés par ton code.",
                    style = TType.Body,
                )
                Spacer(Modifier.height(18.dp))
                TField(email, { email = it.trim(); error = null }, "Adresse e-mail", keyboardType = KeyboardType.Email, imeAction = ImeAction.Done, leading = TIcons.Lock)
                error?.let { Spacer(Modifier.height(8.dp)); Text(it, style = TType.Small.copy(color = TColors.Gold)) }
                Spacer(Modifier.height(18.dp))
                JadeButton(if (busy) "Envoi…" else "Envoyer le lien", Modifier.fillMaxWidth(), enabled = !busy && !sent && email.contains('@') && email.contains('.')) {
                    busy = true
                    error = null
                    scope.launch {
                        val ok = container.transport.sendPasswordReset(email)
                        delay(600) // même durée perçue dans tous les cas
                        if (ok) sent = true else error = "Envoi impossible pour le moment. Vérifie l'adresse et ta connexion, puis réessaie."
                        busy = false
                    }
                }
                if (sent) {
                    Spacer(Modifier.height(16.dp))
                    GlassCard(Modifier.fillMaxWidth()) {
                        Text("Demande prise en compte", style = TType.Heading)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Si un compte Tessera utilise cette adresse, un e-mail de réinitialisation vient d'y être envoyé. " +
                                "Pense à regarder dans les indésirables.",
                            style = TType.Body,
                        )
                    }
                }
                Spacer(Modifier.height(30.dp))
            }
        }
    }
}
