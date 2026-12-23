package com.spiritua.tessera.ui.screens

import com.spiritua.tessera.R
import androidx.compose.ui.res.stringResource
import com.spiritua.tessera.i18n.Tr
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
import com.spiritua.tessera.security.PinLockout
import com.spiritua.tessera.security.PinManager
import com.spiritua.tessera.security.InputRules
import com.spiritua.tessera.security.LoginThrottle
import com.spiritua.tessera.transport.firebase.FirebaseErrors
import com.spiritua.tessera.ui.components.InputErrors
import com.spiritua.tessera.transport.AuthOutcome
import com.spiritua.tessera.transport.Schema
import com.spiritua.tessera.ui.auth.AccountSetup
import com.spiritua.tessera.ui.auth.SetupStatus
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.GhostButton
import com.spiritua.tessera.ui.components.JadeButton
import com.spiritua.tessera.ui.components.Pill
import com.spiritua.tessera.ui.components.Rosette
import com.spiritua.tessera.ui.components.TField
import com.spiritua.tessera.ui.components.TIcon
import com.spiritua.tessera.ui.components.TIcons
import com.spiritua.tessera.ui.components.LucioleLogo
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ============================================================ Animation d'ouverture

/** Ouverture : la luciole trace le logo Luciole (voir LucioleOpening.kt). Un toucher la passe. */
@Composable
fun OpeningScreen(onDone: () -> Unit) = LucioleOpening(onDone)

// ============================================================ Accueil (3 étapes)

@Composable
fun OnboardingScreen(onLogin: () -> Unit, onSignup: () -> Unit) {
    val steps = listOf(
        Triple(stringResource(R.string.messages_arrivent_pieces), stringResource(R.string.chaque_photo_video_texte_ou), stringResource(R.string.suivant)),
        Triple(stringResource(R.string.toi_seul_rassembles), stringResource(R.string.avec_empreinte_code_pieces_se), stringResource(R.string.suivant)),
        Triple(stringResource(R.string.rien_ne_sort_luciole), stringResource(R.string.pas_capture_pas_enregistrement_pas), stringResource(R.string.commencer)),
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
                Text(stringResource(R.string.bienvenue_sur_luciole), style = TType.Caps, modifier = Modifier.weight(1f))
                Text(stringResource(R.string.passer), style = TType.Label.copy(color = TColors.Muted), modifier = Modifier.clickable { onSignup() })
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
            GhostButton(stringResource(R.string.j_ai_deja_compte), Modifier.fillMaxWidth(), onClick = onLogin)
        }
    }
}

// ============================================================ Connexion

@Composable
fun LoginScreen(container: AppContainer, onSignup: () -> Unit, onNeedVerify: () -> Unit, onGoogleProfile: (email: String) -> Unit = {}, onForgot: () -> Unit = {}) {
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var setupFailed by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Backdrop {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp)) {
            Spacer(Modifier.height(30.dp))
            LucioleLogo(72.dp)
            Spacer(Modifier.height(24.dp))
            Text(stringResource(R.string.bon_retour), style = TType.Display)
            Text(stringResource(R.string.connecte_toi_pour_retrouver_coffre), style = TType.Body)
            if (!container.transport.isRemote) {
                Spacer(Modifier.height(10.dp)); Pill(stringResource(R.string.mode_demo_hors_ligne_rien), TColors.Gold)
            }
            Spacer(Modifier.height(26.dp))
            TField(email, { email = it.trim(); error = null }, stringResource(R.string.adresse_e_mail), keyboardType = KeyboardType.Email, maxLength = InputRules.EMAIL_MAX)
            Spacer(Modifier.height(12.dp))
            TField(password, { password = it; error = null }, stringResource(R.string.mot_passe), password = true, imeAction = ImeAction.Done, leading = TIcons.Lock)
            Text(
                stringResource(R.string.mot_passe_oublie),
                style = TType.Small.copy(color = TColors.Jade),
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp).clickable(onClick = onForgot),
                textAlign = TextAlign.End,
            )
            error?.let { Spacer(Modifier.height(10.dp)); Text(it, style = TType.Small.copy(color = TColors.Danger)) }
            Spacer(Modifier.height(22.dp))
            JadeButton(if (busy) stringResource(R.string.connexion) else stringResource(R.string.se_connecter), Modifier.fillMaxWidth(), enabled = !busy && email.isNotBlank() && password.isNotEmpty()) {
                // Format vérifié localement (aucun appel réseau pour une adresse impossible) ; échecs
                // d'identifiants : un seul message, que le compte existe ou non (FirebaseErrors).
                val check = InputRules.checkEmail(email)
                if (!check.ok) { error = InputErrors.email(check.problem!!); return@JadeButton }
                val wait = LoginThrottle.shared.waitMs()
                if (wait > 0) { error = Tr.s(R.string.login_wait, ((wait + 999) / 1000).toInt()); return@JadeButton }
                val address = check.address!!
                busy = true; error = null; setupFailed = false
                scope.launch {
                    try {
                        when (val r = container.transport.signIn(address, password)) {
                            is AuthOutcome.Failure -> { LoginThrottle.shared.onFailure(); error = r.message }
                            is AuthOutcome.Ok -> if (!r.emailVerified) { LoginThrottle.shared.onSuccess(); onNeedVerify() } else {
                                LoginThrottle.shared.onSuccess()
                                val handle = container.account.state.value.handle.ifBlank {
                                    container.transport.myHandle().getOrNull()
                                        ?: address.substringBefore('@').lowercase().filter { it in 'a'..'z' || it in '0'..'9' || it == '_' }.take(20)
                                }
                                AccountSetup.finish(container, r.uid, handle, address, claimHandle = false)
                                    .onFailure { error = AccountSetup.userMessage(it); setupFailed = true }
                            }
                        }
                    } catch (e: CancellationException) { throw e } catch (e: Exception) { error = AccountSetup.userMessage(e) } finally {
                        password = ""
                        busy = false
                    }
                }
            }
            SetupStatus(busy, error, onRetry = if (setupFailed) ({
                busy = true; error = null
                scope.launch {
                    try { AccountSetup.resume(container, claimHandle = false).onFailure { error = AccountSetup.userMessage(it) }.onSuccess { setupFailed = false } }
                    finally { busy = false }
                }
                Unit
            }) else null)
            Spacer(Modifier.height(10.dp))
            GhostButton(stringResource(R.string.creer_compte), Modifier.fillMaxWidth(), onClick = onSignup)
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
    var tried by remember { mutableStateOf(false) }
    val score = AccountSetup.passwordScore(password)
    val handleProblem = InputRules.checkHandle(handle)
    val emailCheck = remember(email) { InputRules.checkEmail(email, forSignup = true) }
    val passwordProblem = InputRules.checkPassword(password, handle, email)
    val ready = handle.isNotEmpty() && email.isNotBlank() && password.isNotEmpty() && age15 && terms && !busy
    Backdrop {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp)) {
            Spacer(Modifier.height(18.dp))
            Text(stringResource(R.string.cree_coffre), style = TType.Display)
            Text(stringResource(R.string.pas_numero_telephone_pas_carnet), style = TType.Body)
            Spacer(Modifier.height(22.dp))
            TField(handle, { v -> handle = InputRules.normalizeHandleTyping(v) }, "@pseudo", maxLength = InputRules.HANDLE_FIELD_MAX)
            HandleHint(handle, handleProblem)
            Spacer(Modifier.height(12.dp))
            TField(email, { email = it.trim() }, stringResource(R.string.adresse_e_mail), keyboardType = KeyboardType.Email, maxLength = InputRules.EMAIL_MAX)
            EmailHint(emailCheck, show = tried && email.isNotBlank()) { email = it }
            Spacer(Modifier.height(12.dp))
            TField(password, { password = it }, stringResource(R.string.mot_passe_10_caracteres_minimum), password = true, imeAction = ImeAction.Done, leading = TIcons.Lock)
            Spacer(Modifier.height(8.dp))
            PasswordGauge(score)
            if ((tried || password.length >= InputRules.PASSWORD_MIN) && password.isNotEmpty() && passwordProblem != null) {
                Text(InputErrors.password(passwordProblem), style = TType.Small.copy(color = TColors.Danger), modifier = Modifier.padding(start = 6.dp, top = 4.dp))
            }
            Spacer(Modifier.height(16.dp))
            CheckRow(age15, { age15 = it }, stringResource(R.string.j_ai_15_ans_ou))
            CheckRow(terms, { terms = it }, stringResource(R.string.j_accepte_conditions_utilisation_politiq))
            Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 2.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(stringResource(R.string.lire_conditions), style = TType.Small.copy(color = TColors.Jade), modifier = Modifier.clickable { onLegal(LegalDoc.TERMS.name) })
                Text(stringResource(R.string.lire_politique_confidentialite), style = TType.Small.copy(color = TColors.Jade), modifier = Modifier.clickable { onLegal(LegalDoc.PRIVACY.name) })
            }
            error?.let { Spacer(Modifier.height(8.dp)); Text(it, style = TType.Small.copy(color = TColors.Danger)) }
            Spacer(Modifier.height(18.dp))
            JadeButton(if (busy) stringResource(R.string.creation) else stringResource(R.string.creer_mon_compte), Modifier.fillMaxWidth(), enabled = ready) {
                tried = true
                // Toutes les vérifications locales d'abord (même charte que les règles Firestore pour le pseudo).
                val firstProblem = handleProblem?.let { InputErrors.handle(it) }
                    ?: emailCheck.problem?.let { InputErrors.email(it) }
                    ?: passwordProblem?.let { InputErrors.password(it) }
                if (firstProblem != null) { error = firstProblem; return@JadeButton }
                val address = emailCheck.address!!
                busy = true; error = null
                scope.launch {
                    try {
                        val taken = container.transport.isRemote && container.transport.lookupHandle(handle) != null
                        if (taken) { error = Tr.s(R.string.ce_pseudo_est_deja_pris); return@launch }
                        when (val r = container.transport.signUp(address, password)) {
                            is AuthOutcome.Failure -> { error = r.message }
                            is AuthOutcome.Ok -> {
                                container.account.update { it.copy(handle = handle, email = address, uid = r.uid) }
                                if (!r.emailVerified) onNeedVerify(handle)
                                else AccountSetup.finish(container, r.uid, handle, address, claimHandle = true).onFailure { error = AccountSetup.userMessage(it) }
                            }
                        }
                    } catch (e: CancellationException) { throw e } catch (e: Exception) { error = AccountSetup.userMessage(e) } finally {
                        password = ""
                        busy = false
                    }
                }
            }
            SetupStatus(busy, error, onRetry = null)
            Spacer(Modifier.height(10.dp))
            GhostButton(stringResource(R.string.j_ai_deja_compte), Modifier.fillMaxWidth(), onClick = onLogin)
            Spacer(Modifier.height(18.dp))
            GoogleSignInButton(container, onNeedProfile = onGoogleProfile)
        }
    }
}

/** Aide sous le champ « @pseudo » : charte, ou problème précis (homoglyphes, réservé…). */
@Composable
fun HandleHint(handle: String, problem: InputRules.HandleProblem?) {
    val bad = handle.isNotEmpty() && problem != null
    Text(
        if (bad) InputErrors.handle(problem!!) else stringResource(R.string.n3_20_caracteres_lettres_chiffres),
        style = TType.Small.copy(color = if (bad) TColors.Danger else TColors.Muted),
        modifier = Modifier.padding(start = 6.dp, top = 4.dp),
    )
}

/** Aide sous le champ e-mail : problème précis, ou suggestion de faute de frappe (touche pour corriger). */
@Composable
fun EmailHint(check: InputRules.EmailCheck, show: Boolean, onFix: (String) -> Unit) {
    val problem = check.problem
    val suggestion = check.suggestion
    when {
        show && problem != null -> Text(InputErrors.email(problem), style = TType.Small.copy(color = TColors.Danger), modifier = Modifier.padding(start = 6.dp, top = 4.dp))
        suggestion != null -> Text(
            stringResource(R.string.email_suggest, suggestion),
            style = TType.Small.copy(color = TColors.Gold),
            modifier = Modifier.padding(start = 6.dp, top = 4.dp).clickable { onFix(suggestion) },
        )
    }
}

@Composable
private fun PasswordGauge(score: Int) {
    val labels = listOf("", stringResource(R.string.faible), stringResource(R.string.moyen), stringResource(R.string.solide), stringResource(R.string.excellent))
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
    var setupFailed by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Backdrop {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(24.dp), verticalArrangement = Arrangement.Center) {
            TIcon(TIcons.Check, tint = TColors.Jade, size = 48.dp)
            Spacer(Modifier.height(18.dp))
            Text(stringResource(R.string.verifie_e_mail), style = TType.Display)
            Text(stringResource(R.string.nous_avons_envoye_lien_confirmation), style = TType.Body)
            msg?.let { Spacer(Modifier.height(10.dp)); Text(it, style = TType.Small.copy(color = TColors.Gold)) }
            Spacer(Modifier.height(24.dp))
            JadeButton(if (busy) stringResource(R.string.verification_2) else stringResource(R.string.j_ai_confirme_mon_e), Modifier.fillMaxWidth(), enabled = !busy) {
                busy = true; setupFailed = false
                scope.launch {
                    try {
                        if (container.transport.refreshEmailVerified()) {
                            val st = container.account.state.value
                            val uid = container.transport.currentUid() ?: st.uid
                            AccountSetup.finish(container, uid, handle.ifBlank { st.handle }, st.email, claimHandle = true)
                                .onFailure { msg = AccountSetup.userMessage(it); setupFailed = true }
                        } else {
                            msg = Tr.s(R.string.pas_encore_confirme_regarde_aussi)
                        }
                    } catch (e: CancellationException) { throw e } catch (e: Exception) { msg = AccountSetup.userMessage(e) } finally {
                        busy = false
                    }
                }
            }
            SetupStatus(busy, msg, onRetry = if (setupFailed) ({
                busy = true; msg = null
                scope.launch {
                    try { AccountSetup.resume(container, claimHandle = true).onFailure { msg = AccountSetup.userMessage(it) }.onSuccess { setupFailed = false } }
                    finally { busy = false }
                }
                Unit
            }) else null)
            Spacer(Modifier.height(10.dp))
            GhostButton(stringResource(R.string.renvoyer_lien), Modifier.fillMaxWidth()) {
                scope.launch { msg = if (container.transport.sendVerificationEmail()) Tr.s(R.string.lien_renvoye) else Tr.s(R.string.envoi_impossible_pour_moment) }
            }
            Spacer(Modifier.height(10.dp))
            GhostButton(stringResource(R.string.retour), Modifier.fillMaxWidth(), color = TColors.Muted, onClick = onBack)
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

    // Biométrie liée à une clé (CryptoObject, AUD-16) : la réussite n'est prise en compte que si la
    // clé matérielle a réellement déchiffré la clé du coffre local.
    fun askBio(after: (Boolean) -> Unit) {
        BiometricGate.prompt(activity) { ok ->
            if (!ok && BiometricGate.invalidated) message = Tr.s(R.string.nouvelle_empreinte_code_puis_bio)
            after(ok)
        }
    }

    LaunchedEffect(setup) {
        if (!setup && wantsBio) {
            if (BiometricGate.canPrompt(activity)) {
                askBio { ok -> bioPassed = ok; if (!ok && !BiometricGate.invalidated) message = Tr.s(R.string.biometrie_annulee_saisis_code) }
            } else {
                message = Tr.s(R.string.nouvelle_empreinte_code_puis_bio)
            }
        }
    }

    val title = when {
        setup && first == null -> stringResource(R.string.choisis_code_secret)
        setup -> stringResource(R.string.confirme_code)
        else -> stringResource(R.string.coffre_est_scelle)
    }
    val subtitle = when {
        setup -> stringResource(R.string.n6_chiffres_minimum_il_ne)
        wantsBio && bioPassed -> stringResource(R.string.empreinte_verifiee_etape_2_sur)
        wantsBio -> stringResource(R.string.etape_1_sur_2_empreinte)
        else -> stringResource(R.string.saisis_code_pour_ouvrir_luciole)
    }

    fun submit(code: String) {
        if (busy) return
        if (setup) {
            when {
                first == null -> {
                    if (!PinManager.isValid(code)) { message = Tr.s(R.string.n6_chiffres_minimum); return }
                    if (PinManager.isWeak(code)) { message = Tr.s(R.string.code_trop_simple_suite_ou); entry = ""; return }
                    first = code; entry = ""; message = null
                }
                first != code -> { message = Tr.s(R.string.deux_codes_different_recommence); first = null; entry = "" }
                else -> {
                    busy = true
                    scope.launch {
                        withContext(Dispatchers.Default) { container.pin.setPin(code) }
                        container.sessionLock.unlock()
                        busy = false
                        onDone()
                        // Inscription de la clé biométrique (coffre ouvert) : exige une vraie authentification.
                        if (bioAvailable) BiometricGate.prompt(activity) { ok -> container.account.update { s -> s.copy(biometricEnabled = ok) } }
                    }
                }
            }
        } else {
            busy = true
            scope.launch {
                val wipeAfter = if (container.account.state.value.wipeOnFails) PinLockout.WIPE_THRESHOLD else 0
                val res = withContext(Dispatchers.Default) { container.pin.verify(code, wipeAfter) }
                entry = ""
                when (res) {
                    is PinManager.Result.Ok -> {
                        // Double vérification : la biométrie passée AVANT le code doit avoir ouvert la même clé.
                        val bioOk = bioPassed && (!container.vaultKeys.hasBioPending() || container.vaultKeys.bioMatchesPending())
                        if (wantsBio && !bioOk) {
                            message = Tr.s(R.string.confirme_biometrie_pour_ouvrir)
                            askBio { ok ->
                                bioPassed = ok
                                if (ok) { container.sessionLock.unlock(); onDone() }
                                else if (!BiometricGate.invalidated) message = Tr.s(R.string.biometrie_non_concordante)
                            }
                        } else {
                            container.sessionLock.unlock(); onDone()
                        }
                    }
                    is PinManager.Result.Wrong -> message = Tr.s(R.string.code_incorrect_encore_essai_avant, res.attemptsBeforeWait)
                    is PinManager.Result.Wait -> message = Tr.s(R.string.trop_essais_reessaie_dans, res.seconds)
                    is PinManager.Result.WipeRequired -> {
                        withContext(Dispatchers.Default) { container.wipeEverything() }
                        message = Tr.s(R.string.trop_codes_faux_tout_efface)
                    }
                }
                busy = false
            }
        }
    }

    Backdrop {
        Rosette(Modifier.size(360.dp).align(Alignment.TopCenter).padding(top = 20.dp), alpha = 0.12f)
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(40.dp))
            LucioleLogo(64.dp)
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
                                        "bio" -> if (!setup && wantsBio && BiometricGate.canPrompt(activity)) askBio { ok -> bioPassed = ok }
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
            JadeButton(if (setup && first == null) stringResource(R.string.continuer) else stringResource(R.string.valider), Modifier.fillMaxWidth(), enabled = entry.length >= PinManager.MIN_LENGTH && !busy) { submit(entry) }
        }
    }
}
