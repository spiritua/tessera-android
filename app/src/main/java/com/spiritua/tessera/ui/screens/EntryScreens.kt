package com.spiritua.tessera.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import com.spiritua.tessera.di.AppContainer
import com.spiritua.tessera.puzzle.PuzzleGeometry
import com.spiritua.tessera.security.BiometricGate
import com.spiritua.tessera.security.PinManager
import com.spiritua.tessera.transport.AuthOutcome
import com.spiritua.tessera.transport.Schema
import com.spiritua.tessera.ui.auth.AccountSetup
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.GhostButton
import com.spiritua.tessera.ui.components.JadeButton
import com.spiritua.tessera.ui.components.Pill
import com.spiritua.tessera.ui.components.Rosette
import com.spiritua.tessera.ui.components.TField
import com.spiritua.tessera.ui.components.TIcon
import com.spiritua.tessera.ui.components.TIcons
import com.spiritua.tessera.ui.components.TesseraLogo
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ============================================================ Animation d'ouverture

/** Les pièces arrivent de partout, tournent, s'emboîtent et forment le logo ; puis le nom apparaît. */
@Composable
fun OpeningScreen(onDone: () -> Unit) {
    val progress = remember { Animatable(0f) }
    val wordmark = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(1f, tween(1900, easing = LinearEasing))
        wordmark.animateTo(1f, tween(500))
        delay(450)
        onDone()
    }
    Backdrop {
        Rosette(Modifier.size(320.dp).align(Alignment.Center), alpha = 0.10f * progress.value)
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            TesseraLogo(size = 150.dp, progress = progress.value)
            Spacer(Modifier.height(18.dp))
            Text("Tessera", style = TType.Display.copy(fontSize = 40.sp, color = TColors.Text.copy(alpha = wordmark.value)))
            Text("Tes messages, en pièces.", style = TType.Body.copy(color = TColors.Muted.copy(alpha = wordmark.value)))
        }
    }
}

// ============================================================ Accueil (3 étapes)

@Composable
fun OnboardingScreen(onLogin: () -> Unit, onSignup: () -> Unit) {
    val steps = listOf(
        Triple("Tes messages arrivent en pièces", "Chaque photo, vidéo, texte ou vocal est chiffré et brouillé en milliers de pièces de puzzle. Personne ne peut le lire, pas même nous.", "Suivant"),
        Triple("Toi seul les rassembles", "Avec ton empreinte et ton code, les pièces se posent une à une. Tu lis, puis tout se rebrouille seul.", "Suivant"),
        Triple("Rien ne sort de Tessera", "Pas de capture, pas d'enregistrement, pas de partage sans l'accord de l'auteur. Et tout s'efface après 24 h.", "Commencer"),
    )
    var step by rememberSaveable { mutableIntStateOf(0) }
    val anim = remember { Animatable(0f) }
    LaunchedEffect(step) { anim.animateTo(step / 2f, tween(900)) }
    val geo = remember { PuzzleGeometry(176f, 160f, 10, seed = 3L, forcedCols = 4, forcedRows = 3) }
    val paths = remember(geo) { geo.paths.map { it.asComposePath() } }
    val pal = listOf(TColors.Jade, TColors.JadeLight, TColors.Steel, TColors.Gold, TColors.Lilac)
    Backdrop {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(24.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Bienvenue sur Tessera", style = TType.Caps, modifier = Modifier.weight(1f))
                Text("Passer", style = TType.Label.copy(color = TColors.Muted), modifier = Modifier.clickable { onSignup() })
            }
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(300.dp)) {
                    val k = size.width / 300f
                    val t = anim.value
                    for (i in paths.indices) {
                        val sx = ((i * 61) % 300).toFloat()
                        val sy = ((i * 97) % 280).toFloat()
                        val hx = 62f + geo.boxLeft(i) + geo.slotW / 2f
                        val hy = 70f + geo.boxTop(i) + geo.slotH / 2f
                        val x = sx * (1 - t) + hx * t
                        val y = sy * (1 - t) + hy * t
                        val r = (((i * 67) % 360) - 180) * (1 - t)
                        translate((x - geo.boxLeft(i) - geo.slotW / 2f) * k, (y - geo.boxTop(i) - geo.slotH / 2f) * k) {
                            rotate(r, pivot = Offset((geo.boxLeft(i) + geo.slotW / 2f) * k, (geo.boxTop(i) + geo.slotH / 2f) * k)) {
                                scale(k, pivot = Offset.Zero) {
                                    drawPath(paths[i], pal[i % pal.size])
                                    drawPath(paths[i], TColors.Bg, style = Stroke(1.4f))
                                }
                            }
                        }
                    }
                }
            }
            Text(steps[step].first, style = TType.Display)
            Spacer(Modifier.height(10.dp))
            Text(steps[step].second, style = TType.Body)
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (i in 0..2) Box(Modifier.height(8.dp).width(if (i == step) 28.dp else 8.dp).clip(RoundedCornerShape(50)).background(if (i == step) TColors.Jade else TColors.Line))
            }
            Spacer(Modifier.height(22.dp))
            JadeButton(steps[step].third, Modifier.fillMaxWidth()) { if (step < 2) step++ else onSignup() }
            Spacer(Modifier.height(10.dp))
            GhostButton("J'ai déjà un compte", Modifier.fillMaxWidth(), onClick = onLogin)
        }
    }
}

// ============================================================ Connexion

@Composable
fun LoginScreen(container: AppContainer, onSignup: () -> Unit, onNeedVerify: () -> Unit, onGoogleProfile: (email: String) -> Unit = {}, onForgot: () -> Unit = {}) {
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Backdrop {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp)) {
            Spacer(Modifier.height(30.dp))
            TesseraLogo(72.dp)
            Spacer(Modifier.height(24.dp))
            Text("Bon retour", style = TType.Display)
            Text("Connecte-toi pour retrouver ton coffre.", style = TType.Body)
            if (!container.transport.isRemote) {
                Spacer(Modifier.height(10.dp)); Pill("Mode démo hors ligne · rien ne quitte ce téléphone", TColors.Gold)
            }
            Spacer(Modifier.height(26.dp))
            TField(email, { email = it.trim() }, "Adresse e-mail", keyboardType = KeyboardType.Email)
            Spacer(Modifier.height(12.dp))
            TField(password, { password = it }, "Mot de passe", password = true, imeAction = ImeAction.Done, leading = TIcons.Lock)
            Text(
                "Mot de passe oublié ?",
                style = TType.Small.copy(color = TColors.Jade),
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp).clickable(onClick = onForgot),
                textAlign = TextAlign.End,
            )
            error?.let { Spacer(Modifier.height(10.dp)); Text(it, style = TType.Small.copy(color = TColors.Danger)) }
            Spacer(Modifier.height(22.dp))
            JadeButton(if (busy) "Connexion…" else "Se connecter", Modifier.fillMaxWidth(), enabled = !busy && email.contains('@') && password.isNotEmpty()) {
                busy = true; error = null
                scope.launch {
                    when (val r = container.transport.signIn(email, password)) {
                        is AuthOutcome.Failure -> error = r.message
                        is AuthOutcome.Ok -> if (!r.emailVerified) onNeedVerify() else {
                            val handle = container.account.state.value.handle.ifBlank {
                                container.transport.myHandle().getOrNull()
                                    ?: email.substringBefore('@').lowercase().filter { it.isLetterOrDigit() || it == '_' }.take(20)
                            }
                            AccountSetup.finish(container, r.uid, handle, email, claimHandle = false).onFailure { error = "Connexion réussie, mais la mise en service a échoué. Réessaie." }
                        }
                    }
                    password = ""
                    busy = false
                }
            }
            Spacer(Modifier.height(10.dp))
            GhostButton("Créer un compte", Modifier.fillMaxWidth(), onClick = onSignup)
            Spacer(Modifier.height(18.dp))
            GoogleSignInButton(container, onNeedProfile = onGoogleProfile)
        }
    }
}

// ============================================================ Inscription

@Composable
fun SignupScreen(container: AppContainer, onLogin: () -> Unit, onNeedVerify: (handle: String) -> Unit, onGoogleProfile: (email: String) -> Unit = {}, onLegal: (doc: String) -> Unit = {}) {
    var handle by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var age15 by rememberSaveable { mutableStateOf(false) }
    var terms by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val score = AccountSetup.passwordScore(password)
    val handleOk = Schema.HANDLE_REGEX.matches(handle)
    val ready = handleOk && email.contains('@') && password.length >= 10 && score >= 2 && age15 && terms && !busy
    Backdrop {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp)) {
            Spacer(Modifier.height(18.dp))
            Text("Crée ton coffre", style = TType.Display)
            Text("Pas de numéro de téléphone, pas de carnet d'adresses. Tes contacts te trouvent par @pseudo ou QR code.", style = TType.Body)
            Spacer(Modifier.height(22.dp))
            TField(handle, { v -> handle = v.lowercase().filter { it.isLetterOrDigit() || it == '_' }.take(20) }, "@pseudo")
            Text(if (handle.isEmpty() || handleOk) "3 à 20 caractères : lettres, chiffres, _" else "Pseudo invalide", style = TType.Small.copy(color = if (handle.isEmpty() || handleOk) TColors.Muted else TColors.Danger), modifier = Modifier.padding(start = 6.dp, top = 4.dp))
            Spacer(Modifier.height(12.dp))
            TField(email, { email = it.trim() }, "Adresse e-mail", keyboardType = KeyboardType.Email)
            Spacer(Modifier.height(12.dp))
            TField(password, { password = it }, "Mot de passe (10 caractères minimum)", password = true, imeAction = ImeAction.Done, leading = TIcons.Lock)
            Spacer(Modifier.height(8.dp))
            PasswordGauge(score)
            Spacer(Modifier.height(16.dp))
            CheckRow(age15, { age15 = it }, "J'ai 15 ans ou plus")
            CheckRow(terms, { terms = it }, "J'accepte les conditions d'utilisation et la politique de confidentialité")
            Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 2.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("Lire les conditions", style = TType.Small.copy(color = TColors.Jade), modifier = Modifier.clickable { onLegal(LegalDoc.TERMS.name) })
                Text("Lire la politique de confidentialité", style = TType.Small.copy(color = TColors.Jade), modifier = Modifier.clickable { onLegal(LegalDoc.PRIVACY.name) })
            }
            error?.let { Spacer(Modifier.height(8.dp)); Text(it, style = TType.Small.copy(color = TColors.Danger)) }
            Spacer(Modifier.height(18.dp))
            JadeButton(if (busy) "Création…" else "Créer mon compte", Modifier.fillMaxWidth(), enabled = ready) {
                busy = true; error = null
                scope.launch {
                    val taken = container.transport.isRemote && container.transport.lookupHandle(handle) != null
                    if (taken) { error = "Ce pseudo est déjà pris."; busy = false; return@launch }
                    when (val r = container.transport.signUp(email, password)) {
                        is AuthOutcome.Failure -> error = r.message
                        is AuthOutcome.Ok -> {
                            container.account.update { it.copy(handle = handle, email = email, uid = r.uid) }
                            if (!r.emailVerified) onNeedVerify(handle)
                            else AccountSetup.finish(container, r.uid, handle, email, claimHandle = true).onFailure { error = it.message ?: "Échec de la mise en service." }
                        }
                    }
                    password = ""
                    busy = false
                }
            }
            Spacer(Modifier.height(10.dp))
            GhostButton("J'ai déjà un compte", Modifier.fillMaxWidth(), onClick = onLogin)
            Spacer(Modifier.height(18.dp))
            GoogleSignInButton(container, onNeedProfile = onGoogleProfile)
        }
    }
}

@Composable
private fun PasswordGauge(score: Int) {
    val labels = listOf("", "Faible", "Moyen", "Solide", "Excellent")
    val colors = listOf(TColors.Line, TColors.Danger, TColors.Gold, TColors.JadeLight, TColors.Jade)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            for (i in 1..4) Box(Modifier.weight(1f).height(5.dp).clip(RoundedCornerShape(50)).background(if (i <= score) colors[score] else TColors.Line))
        }
        Spacer(Modifier.width(10.dp))
        Text(labels[score], style = TType.Small.copy(color = colors[score], fontWeight = FontWeight.SemiBold))
    }
}

@Composable
fun CheckRow(checked: Boolean, onChange: (Boolean) -> Unit, label: String) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(24.dp).clip(RoundedCornerShape(7.dp)).background(if (checked) TColors.Jade else TColors.Card)
                .border(1.dp, if (checked) TColors.Jade else TColors.Line, RoundedCornerShape(7.dp)),
            contentAlignment = Alignment.Center,
        ) { if (checked) TIcon(TIcons.Check, tint = TColors.Bg, size = 16.dp, stroke = 2.4f) }
        Spacer(Modifier.width(12.dp))
        Text(label, style = TType.Body.copy(color = TColors.Text))
    }
}

// ============================================================ Vérification de l'e-mail

@Composable
fun VerifyEmailScreen(container: AppContainer, handle: String, onBack: () -> Unit) {
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Backdrop {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(24.dp), verticalArrangement = Arrangement.Center) {
            TIcon(TIcons.Check, tint = TColors.Jade, size = 48.dp)
            Spacer(Modifier.height(18.dp))
            Text("Vérifie ton e-mail", style = TType.Display)
            Text("Nous t'avons envoyé un lien de confirmation. Ouvre-le, puis reviens ici.", style = TType.Body)
            msg?.let { Spacer(Modifier.height(10.dp)); Text(it, style = TType.Small.copy(color = TColors.Gold)) }
            Spacer(Modifier.height(24.dp))
            JadeButton(if (busy) "Vérification…" else "J'ai confirmé mon e-mail", Modifier.fillMaxWidth(), enabled = !busy) {
                busy = true
                scope.launch {
                    if (container.transport.refreshEmailVerified()) {
                        val st = container.account.state.value
                        val uid = container.transport.currentUid() ?: st.uid
                        AccountSetup.finish(container, uid, handle.ifBlank { st.handle }, st.email, claimHandle = true)
                            .onFailure { msg = "Mise en service impossible : ${it.message ?: "erreur"}" }
                    } else {
                        msg = "Pas encore confirmé. Regarde aussi dans les courriers indésirables."
                    }
                    busy = false
                }
            }
            Spacer(Modifier.height(10.dp))
            GhostButton("Renvoyer le lien", Modifier.fillMaxWidth()) {
                scope.launch { msg = if (container.transport.sendVerificationEmail()) "Lien renvoyé." else "Envoi impossible pour le moment." }
            }
            Spacer(Modifier.height(10.dp))
            GhostButton("Retour", Modifier.fillMaxWidth(), color = TColors.Muted, onClick = onBack)
        }
    }
}

// ============================================================ Code secret + biométrie

/**
 * [setup] = création du code (deux saisies) ; sinon déverrouillage : biométrie forte d'abord (si active
 * et disponible), puis code (double vérification).
 */
@Composable
fun PinScreen(container: AppContainer, activity: FragmentActivity, setup: Boolean, onDone: () -> Unit) {
    var first by remember { mutableStateOf<String?>(null) }
    var entry by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var bioPassed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val bioAvailable = remember { BiometricGate.isAvailable(activity) }
    val wantsBio = container.account.state.value.biometricEnabled && bioAvailable

    LaunchedEffect(setup) {
        if (!setup && wantsBio) BiometricGate.prompt(activity) { ok -> bioPassed = ok; if (!ok) message = "Biométrie annulée : saisis ton code." }
    }

    val title = when {
        setup && first == null -> "Choisis ton code secret"
        setup -> "Confirme ton code"
        else -> "Ton coffre est scellé"
    }
    val subtitle = when {
        setup -> "6 chiffres minimum. Il ne quitte jamais ce téléphone."
        wantsBio && bioPassed -> "Empreinte vérifiée · étape 2 sur 2 : ton code"
        wantsBio -> "Étape 1 sur 2 : empreinte ou visage, puis ton code"
        else -> "Saisis ton code pour ouvrir Tessera"
    }

    fun submit(code: String) {
        if (busy) return
        if (setup) {
            when {
                first == null -> {
                    if (!PinManager.isValid(code)) { message = "6 chiffres minimum."; return }
                    if (PinManager.isWeak(code)) { message = "Code trop simple (suite ou répétition)."; entry = ""; return }
                    first = code; entry = ""; message = null
                }
                first != code -> { message = "Les deux codes diffèrent. Recommence."; first = null; entry = "" }
                else -> {
                    busy = true
                    scope.launch {
                        withContext(Dispatchers.Default) { container.pin.setPin(code) }
                        if (bioAvailable) BiometricGate.prompt(activity) { ok -> container.account.update { s -> s.copy(biometricEnabled = ok) } }
                        container.sessionLock.unlock()
                        busy = false
                        onDone()
                    }
                }
            }
        } else {
            busy = true
            scope.launch {
                val res = withContext(Dispatchers.Default) { container.pin.verify(code) }
                entry = ""
                when (res) {
                    is PinManager.Result.Ok -> {
                        if (wantsBio && !bioPassed) {
                            message = "Vérifie d'abord ton empreinte."
                            BiometricGate.prompt(activity) { ok -> bioPassed = ok }
                        } else {
                            container.sessionLock.unlock(); onDone()
                        }
                    }
                    is PinManager.Result.Wrong -> message = "Code incorrect · encore ${res.attemptsBeforeWait} essai(s) avant attente."
                    is PinManager.Result.Wait -> message = "Trop d'essais. Réessaie dans ${res.seconds} s."
                }
                busy = false
            }
        }
    }

    Backdrop {
        Rosette(Modifier.size(360.dp).align(Alignment.TopCenter).padding(top = 20.dp), alpha = 0.12f)
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(40.dp))
            TesseraLogo(64.dp)
            Spacer(Modifier.height(18.dp))
            Text(title, style = TType.Title, textAlign = TextAlign.Center)
            Text(subtitle, style = TType.Body, textAlign = TextAlign.Center)
            Spacer(Modifier.height(22.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val shown = maxOf(6, entry.length)
                for (i in 0 until shown) {
                    Box(Modifier.size(14.dp).clip(CircleShape).background(if (i < entry.length) TColors.Jade else Color.Transparent).border(1.5.dp, if (i < entry.length) TColors.Jade else TColors.Line, CircleShape))
                }
            }
            message?.let { Spacer(Modifier.height(12.dp)); Text(it, style = TType.Small.copy(color = TColors.Gold), textAlign = TextAlign.Center) }
            Spacer(Modifier.weight(1f))
            val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "bio", "0", "del")
            for (row in keys.chunked(3)) {
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    for (k in row) {
                        Box(
                            Modifier.size(74.dp).clip(CircleShape)
                                .background(if (k == "bio" || k == "del") Color.Transparent else TColors.Card)
                                .border(1.dp, if (k == "bio" || k == "del") Color.Transparent else Color.White.copy(alpha = 0.07f), CircleShape)
                                .clickable {
                                    when (k) {
                                        "del" -> entry = entry.dropLast(1)
                                        "bio" -> if (!setup && wantsBio) BiometricGate.prompt(activity) { ok -> bioPassed = ok }
                                        else -> if (entry.length < 12) entry += k
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            when (k) {
                                "del" -> TIcon(TIcons.Back, tint = TColors.Text2)
                                "bio" -> if (!setup && wantsBio) TIcon(TIcons.Fingerprint, tint = if (bioPassed) TColors.Jade else TColors.Text2, size = 28.dp)
                                else -> Text(k, style = TType.Title)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            JadeButton(if (setup && first == null) "Continuer" else "Valider", Modifier.fillMaxWidth(), enabled = entry.length >= PinManager.MIN_LENGTH && !busy) { submit(entry) }
        }
    }
}
