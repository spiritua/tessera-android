package com.spiritua.tessera.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spiritua.tessera.di.AppContainer
import com.spiritua.tessera.transport.AuthOutcome
import com.spiritua.tessera.transport.Schema
import com.spiritua.tessera.ui.auth.AccountSetup
import com.spiritua.tessera.ui.auth.GoogleSignIn
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.GhostButton
import com.spiritua.tessera.ui.components.JadeButton
import com.spiritua.tessera.ui.components.Pill
import com.spiritua.tessera.ui.components.TField
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import kotlinx.coroutines.launch

// ============================================================ Bouton « Continuer avec Google »

/**
 * Connexion (ou inscription) Google complète : feuille de choix du compte → Firebase Auth →
 * profil existant = mise en service ; pas de profil = [onNeedProfile] (choix du @pseudo, 15 ans, conditions).
 * Sans identifiant client Web (pas encore de client OAuth) : bouton inactif « bientôt disponible ».
 */
@Composable
fun GoogleSignInButton(container: AppContainer, onNeedProfile: (email: String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val clientId = remember { GoogleSignIn.webClientId(context) }
    val available = clientId != null && container.transport.isRemote
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    Column(modifier) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).height(1.dp).background(TColors.Line))
            Text("ou", style = TType.Small, modifier = Modifier.padding(horizontal = 12.dp))
            Box(Modifier.weight(1f).height(1.dp).background(TColors.Line))
        }
        Spacer(Modifier.height(14.dp))
        val label = when {
            !available -> "Google · bientôt disponible"
            busy -> "Connexion à Google…"
            else -> "Continuer avec Google"
        }
        GoogleButtonFace(label, enabled = available && !busy) {
            val activity = GoogleSignIn.findActivity(context)
            if (activity == null || clientId == null) {
                error = "Connexion Google indisponible."
                return@GoogleButtonFace
            }
            busy = true; error = null
            scope.launch {
                when (val t = GoogleSignIn.requestIdToken(activity, clientId)) {
                    is GoogleSignIn.Outcome.Cancelled -> Unit
                    is GoogleSignIn.Outcome.Failure -> error = t.message
                    is GoogleSignIn.Outcome.Token -> when (val r = container.transport.signInWithGoogle(t.idToken)) {
                        is AuthOutcome.Failure -> error = r.message
                        is AuthOutcome.Ok -> if (!r.emailVerified) {
                            container.transport.signOut()
                            error = "Ce compte Google n'a pas d'adresse e-mail vérifiée."
                        } else {
                            container.transport.myHandle().fold(
                                onSuccess = { handle ->
                                    if (handle == null) {
                                        onNeedProfile(t.email)
                                    } else {
                                        AccountSetup.finish(container, r.uid, handle, t.email, claimHandle = false)
                                            .onFailure { error = "Connexion réussie, mais la mise en service a échoué. Réessaie." }
                                    }
                                },
                                onFailure = {
                                    container.transport.signOut()
                                    error = "Profil injoignable. Vérifie ta connexion et réessaie."
                                },
                            )
                        }
                    }
                }
                busy = false
            }
        }
        if (!available) {
            Spacer(Modifier.height(6.dp))
            Text(
                if (container.transport.isRemote) "La connexion Google arrive dans une prochaine version." else "Indisponible en mode démo hors ligne.",
                style = TType.Small, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
            )
        }
        error?.let { Spacer(Modifier.height(8.dp)); Text(it, style = TType.Small.copy(color = TColors.Danger)) }
    }
}

/** Verre plat, pastille « G » claire, libellé en Manrope (charte) ; atténué quand inactif. */
@Composable
private fun GoogleButtonFace(label: String, enabled: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier.fillMaxWidth().height(50.dp).clip(shape)
            .background(TColors.Card)
            .border(1.dp, Color.White.copy(alpha = if (enabled) 0.12f else 0.06f), shape)
            .clickable(enabled = enabled, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.size(24.dp).clip(CircleShape).background(if (enabled) TColors.Text else TColors.Line),
            contentAlignment = Alignment.Center,
        ) {
            Text("G", style = TType.Button.copy(fontSize = 14.sp, color = TColors.Bg))
        }
        Spacer(Modifier.width(12.dp))
        Text(label, style = TType.Label.copy(color = if (enabled) TColors.Text else TColors.Muted, fontWeight = FontWeight.Bold))
    }
}

// ============================================================ Première connexion Google : profil

/** Comme l'inscription, sans mot de passe : @pseudo unique, 15 ans et plus, conditions. */
@Composable
fun GoogleProfileScreen(container: AppContainer, email: String, onCancel: () -> Unit) {
    var handle by rememberSaveable { mutableStateOf("") }
    var age15 by rememberSaveable { mutableStateOf(false) }
    var terms by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val handleOk = Schema.HANDLE_REGEX.matches(handle)
    val ready = handleOk && age15 && terms && !busy

    // Abandon : on ferme la session Google pour repartir proprement.
    val cancel: () -> Unit = {
        scope.launch { container.transport.signOut() }
        onCancel()
    }
    BackHandler(enabled = !busy, onBack = cancel)

    Backdrop {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp)) {
            Spacer(Modifier.height(18.dp))
            Text("Bienvenue sur Tessera", style = TType.Display)
            Text("Ton compte Google est relié. Choisis le @pseudo par lequel tes contacts te trouveront.", style = TType.Body)
            if (email.isNotBlank()) {
                Spacer(Modifier.height(12.dp)); Pill(email, TColors.Steel)
            }
            Spacer(Modifier.height(22.dp))
            TField(handle, { v -> handle = v.lowercase().filter { it.isLetterOrDigit() || it == '_' }.take(20) }, "@pseudo")
            Text(
                if (handle.isEmpty() || handleOk) "3 à 20 caractères : lettres, chiffres, _" else "Pseudo invalide",
                style = TType.Small.copy(color = if (handle.isEmpty() || handleOk) TColors.Muted else TColors.Danger),
                modifier = Modifier.padding(start = 6.dp, top = 4.dp),
            )
            Spacer(Modifier.height(16.dp))
            CheckRow(age15, { age15 = it }, "J'ai 15 ans ou plus")
            CheckRow(terms, { terms = it }, "J'accepte les conditions d'utilisation et la politique de confidentialité")
            error?.let { Spacer(Modifier.height(8.dp)); Text(it, style = TType.Small.copy(color = TColors.Danger)) }
            Spacer(Modifier.height(18.dp))
            JadeButton(if (busy) "Création…" else "Créer mon coffre", Modifier.fillMaxWidth(), enabled = ready) {
                busy = true; error = null
                scope.launch {
                    val t = container.transport
                    val uid = t.currentUid()
                    if (uid == null) {
                        error = "Session Google expirée. Recommence."
                        busy = false
                        return@launch
                    }
                    // Reprise après un échec partiel : le profil peut déjà exister avec ce pseudo.
                    val existing = t.myHandle().getOrNull()
                    if (existing == null && t.lookupHandle(handle) != null) {
                        error = "Ce pseudo est déjà pris."
                        busy = false
                        return@launch
                    }
                    AccountSetup.finish(container, uid, existing ?: handle, email, claimHandle = existing == null)
                        .onFailure { error = "Création du profil impossible. Vérifie ta connexion et réessaie." }
                    busy = false
                }
            }
            Spacer(Modifier.height(10.dp))
            GhostButton("Annuler", Modifier.fillMaxWidth(), color = TColors.Muted, onClick = { if (!busy) cancel() })
        }
    }
}
