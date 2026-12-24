package com.spiritua.tessera.ui.screens

import com.spiritua.tessera.R
import androidx.compose.ui.res.stringResource
import com.spiritua.tessera.i18n.Tr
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
import com.spiritua.tessera.ui.components.InputErrors
import com.spiritua.tessera.security.InputRules
import com.spiritua.tessera.ui.components.TField
import com.spiritua.tessera.ui.components.TIcons
import com.spiritua.tessera.ui.components.TopBar
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Mot de passe oublié : e-mail de réinitialisation (Firebase Auth). Le message est le même que le
 * compte existe ou non : personne ne peut savoir qui a un compte Luzelle.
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
            TopBar(stringResource(R.string.mot_passe_oublie_2), stringResource(R.string.lien_reinitialisation_par_e_mail), onBack = onBack)
            Column(Modifier.padding(horizontal = 24.dp)) {
                Spacer(Modifier.height(10.dp))
                Text(
                    stringResource(R.string.saisis_adresse_compte_nouveau_mot) +
                        stringResource(R.string.messages_restent_chiffres_sur_telephone),
                    style = TType.Body,
                )
                Spacer(Modifier.height(18.dp))
                TField(email, { email = it.trim(); error = null }, stringResource(R.string.adresse_e_mail), keyboardType = KeyboardType.Email, imeAction = ImeAction.Done, leading = TIcons.Lock, maxLength = InputRules.EMAIL_MAX)
                error?.let { Spacer(Modifier.height(8.dp)); Text(it, style = TType.Small.copy(color = TColors.Gold)) }
                Spacer(Modifier.height(18.dp))
                JadeButton(if (busy) stringResource(R.string.envoi) else stringResource(R.string.envoyer_lien), Modifier.fillMaxWidth(), enabled = !busy && !sent && email.isNotBlank()) {
                    // Format vérifié localement ; ensuite, même réponse que le compte existe ou non.
                    val check = InputRules.checkEmail(email)
                    if (!check.ok) { error = InputErrors.email(check.problem!!); return@JadeButton }
                    busy = true
                    error = null
                    scope.launch {
                        val ok = container.transport.sendPasswordReset(check.address!!)
                        delay(600) // même durée perçue dans tous les cas
                        if (ok) sent = true else error = Tr.s(R.string.envoi_impossible_pour_moment_verifie)
                        busy = false
                    }
                }
                if (sent) {
                    Spacer(Modifier.height(16.dp))
                    GlassCard(Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.demande_prise_compte), style = TType.Heading)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            stringResource(R.string.si_compte_luciole_utilise_cette) +
                                stringResource(R.string.pense_regarder_dans_indesirables),
                            style = TType.Body,
                        )
                    }
                }
                Spacer(Modifier.height(30.dp))
            }
        }
    }
}
