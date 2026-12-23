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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.platform.LocalContext
import com.spiritua.tessera.ui.auth.SetupOverlayHost
import com.spiritua.tessera.ui.components.Aide
import com.spiritua.tessera.ui.components.ChampEtat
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

// ============================================================ Connexion (planche 01)

@Composable
fun LoginScreen(
    container: AppContainer,
    onSignup: () -> Unit,
    onNeedVerify: () -> Unit,
    onGoogleProfile: (email: String) -> Unit = {},
    onForgot: () -> Unit = {},
    fromOpening: Boolean = false,
) {
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var setupFailed by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val account by container.account.state.collectAsState()
    val clock = rememberIntro(fromOpening)
    val emailValid = remember(email) { email.isNotBlank() && InputRules.checkEmail(email).ok }

    fun submit() {
        // Format vérifié localement (aucun appel réseau pour une adresse impossible) ; échecs
        // d'identifiants : un seul message, que le compte existe ou non (FirebaseErrors).
        val check = InputRules.checkEmail(email)
        if (!check.ok) { error = InputErrors.email(check.problem!!); return }
        val wait = LoginThrottle.shared.waitMs()
        if (wait > 0) { error = Tr.s(R.string.login_wait, ((wait + 999) / 1000).toInt()); return }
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

    SetupOverlayHost(name = account.handle) {
        LoginView(
            email = email, onEmail = { email = it.trim(); error = null },
            password = password, onPassword = { password = it; error = null },
            emailValid = emailValid,
            busy = busy,
            canSubmit = !busy && email.isNotBlank() && password.isNotEmpty(),
            error = error,
            demo = !container.transport.isRemote,
            onSubmit = { submit() },
            onForgot = onForgot,
            onSignup = onSignup,
            clock = clock,
            google = { GoogleSignInButton(container, onNeedProfile = onGoogleProfile) },
            below = {
                SetupStatus(busy, error, onRetry = if (setupFailed) ({
                    busy = true; error = null
                    scope.launch {
                        try { AccountSetup.resume(container, claimHandle = false).onFailure { error = AccountSetup.userMessage(it) }.onSuccess { setupFailed = false } }
                        finally { busy = false }
                    }
                    Unit
                }) else null)
            },
        )
    }
}

// ============================================================ Inscription (planche 02)

@Composable
fun SignupScreen(
    container: AppContainer,
    onLogin: () -> Unit,
    onNeedVerify: (handle: String) -> Unit,
    onGoogleProfile: (email: String) -> Unit = {},
    onLegal: (doc: String) -> Unit = {},
    onBack: () -> Unit = onLogin,
) {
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

    fun submit() {
        tried = true
        // Toutes les vérifications locales d'abord (même charte que les règles Firestore pour le pseudo).
        val firstProblem = handleProblem?.let { InputErrors.handle(it) }
            ?: emailCheck.problem?.let { InputErrors.email(it) }
            ?: passwordProblem?.let { InputErrors.password(it) }
        if (firstProblem != null) { error = firstProblem; return }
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

    // Présentation (planche 02) : états des champs et phrase « ce qui manque » au-dessus du bouton.
    val handleEtat = when { handle.isEmpty() -> ChampEtat.Repos; handleProblem != null -> ChampEtat.Erreur; else -> ChampEtat.Ok }
    val handleHelp = when (handleEtat) {
        ChampEtat.Erreur -> InputErrors.handle(handleProblem!!)
        ChampEtat.Ok -> stringResource(R.string.np_pseudo_valide)
        else -> stringResource(R.string.n3_20_caracteres_lettres_chiffres)
    }
    val emailShowError = tried && email.isNotBlank() && emailCheck.problem != null
    val emailEtat = when { emailShowError -> ChampEtat.Erreur; email.isNotBlank() && emailCheck.ok -> ChampEtat.Ok; else -> ChampEtat.Repos }
    val scoreLabels = listOf("", stringResource(R.string.faible), stringResource(R.string.moyen), stringResource(R.string.solide), stringResource(R.string.excellent))
    val showPwError = (tried || password.length >= InputRules.PASSWORD_MIN) && password.isNotEmpty() && passwordProblem != null
    val passwordHelp = when {
        password.isEmpty() -> null
        showPwError -> InputErrors.password(passwordProblem!!)
        else -> stringResource(R.string.np_mdp_force, scoreLabels[score.coerceIn(0, 4)].ifBlank { scoreLabels[1] }, password.length)
    }
    val touched = tried || handle.isNotEmpty() || email.isNotEmpty() || password.isNotEmpty()
    val blocker = when {
        busy || ready || !touched -> null
        handle.isEmpty() || handleProblem != null -> stringResource(R.string.np_corriger_pseudo)
        email.isBlank() || emailShowError -> stringResource(R.string.np_corriger_email)
        password.isEmpty() -> stringResource(R.string.np_choisir_mdp)
        !(age15 && terms) -> stringResource(R.string.np_cocher_consentement)
        else -> null
    }

    SetupOverlayHost(name = handle) {
        SignupView(
            handle = handle, onHandle = { v -> handle = InputRules.normalizeHandleTyping(v) },
            handleEtat = handleEtat, handleHelp = handleHelp,
            email = email, onEmail = { email = it.trim() },
            emailEtat = emailEtat, emailHelp = if (emailShowError) InputErrors.email(emailCheck.problem!!) else null,
            suggestionDomain = emailCheck.suggestion?.let { it.substringAfter('@', it) },
            onSuggestion = { emailCheck.suggestion?.let { email = it } },
            password = password, onPassword = { password = it },
            score = score, passwordHelp = passwordHelp, passwordError = showPwError,
            // Une seule case pour la déclaration d'âge et l'acceptation des conditions (les deux restent exigées).
            consent = age15 && terms, onConsent = { age15 = it; terms = it },
            onTerms = { onLegal(LegalDoc.TERMS.name) }, onPrivacy = { onLegal(LegalDoc.PRIVACY.name) },
            blocker = blocker,
            error = error,
            busy = busy,
            ready = ready,
            onSubmit = { submit() },
            onBack = onBack,
            onLogin = onLogin,
            below = { SetupStatus(busy, error, onRetry = null) },
        )
    }
}

/** Aide sous le champ « @pseudo » : charte, ou problème précis (homoglyphes, réservé…). */
@Composable
fun HandleHint(handle: String, problem: InputRules.HandleProblem?) {
    val bad = handle.isNotEmpty() && problem != null
    Aide(
        if (bad) InputErrors.handle(problem!!) else stringResource(R.string.n3_20_caracteres_lettres_chiffres),
        if (bad) ChampEtat.Erreur else ChampEtat.Repos,
        Modifier.padding(start = 6.dp, top = 5.dp),
    )
}

/** Aide sous le champ e-mail : problème précis, ou suggestion de faute de frappe (touche pour corriger). */
@Composable
fun EmailHint(check: InputRules.EmailCheck, show: Boolean, onFix: (String) -> Unit) {
    val problem = check.problem
    val suggestion = check.suggestion
    when {
        show && problem != null -> Aide(InputErrors.email(problem), ChampEtat.Erreur, Modifier.padding(start = 6.dp, top = 5.dp))
        suggestion != null -> Text(
            stringResource(R.string.email_suggest, suggestion),
            style = TType.Aide.copy(color = TColors.LueurClaire),
            modifier = Modifier.padding(start = 6.dp, top = 5.dp).clickable { onFix(suggestion) },
        )
    }
}

@Composable
fun CheckRow(checked: Boolean, onChange: (Boolean) -> Unit, label: String) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { onChange(!checked) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(24.dp).clip(RoundedCornerShape(8.dp)).background(if (checked) TColors.Lueur.copy(alpha = 0.2f) else TColors.Champ)
                .border(1.dp, if (checked) TColors.Lueur.copy(alpha = 0.6f) else TColors.FiletChamp, RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center,
        ) { if (checked) TIcon(TIcons.CheckFine, tint = TColors.LueurClaire, size = 16.dp, stroke = 2.4f) }
        Spacer(Modifier.width(13.dp))
        Text(label, style = TType.T13.copy(fontSize = 14.sp))
    }
}

// ============================================================ Vérification de l'e-mail (planche 03)

@Composable
fun VerifyEmailScreen(container: AppContainer, handle: String, onBack: () -> Unit) {
    var busy by remember { mutableStateOf(false) }
    var setupFailed by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val account by container.account.state.collectAsState()
    // Renvoi : compte à rebours de 60 s entre deux envois (le premier lien vient de partir).
    var resendRound by remember { mutableIntStateOf(0) }
    var resendLeft by remember { mutableIntStateOf(60) }
    LaunchedEffect(resendRound) {
        resendLeft = 60
        while (resendLeft > 0) { delay(1000); resendLeft-- }
    }

    fun check() {
        if (busy) return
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

    // « Luciole le remarque toute seule » : au retour dans l'appli (après avoir ouvert le lien), même
    // vérification que le bouton « J'ai cliqué sur le lien ».
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        var left = false
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            when (e) {
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> left = true
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> if (left) { left = false; if (!setupFailed) check() }
                else -> Unit
            }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }

    SetupOverlayHost(name = handle.ifBlank { account.handle }) {
        VerifyEmailView(
            email = account.email,
            busy = busy,
            message = msg,
            resendSeconds = resendLeft,
            onOpenMail = {
                val intent = android.content.Intent.makeMainSelectorActivity(android.content.Intent.ACTION_MAIN, android.content.Intent.CATEGORY_APP_EMAIL)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                try { context.startActivity(intent) } catch (e: android.content.ActivityNotFoundException) { msg = Tr.s(R.string.np_aucune_messagerie) }
            },
            onClicked = { check() },
            onResend = {
                resendRound++
                scope.launch { msg = if (container.transport.sendVerificationEmail()) Tr.s(R.string.lien_renvoye) else Tr.s(R.string.envoi_impossible_pour_moment) }
            },
            onChangeAddress = onBack,
            onBack = onBack,
            below = {
                SetupStatus(busy, msg, onRetry = if (setupFailed) ({
                    busy = true; msg = null
                    scope.launch {
                        try { AccountSetup.resume(container, claimHandle = true).onFailure { msg = AccountSetup.userMessage(it) }.onSuccess { setupFailed = false } }
                        finally { busy = false }
                    }
                    Unit
                }) else null)
            },
        )
    }
}

// ============================================================ Code secret + biométrie (planche 05)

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
    // Création : « Empreinte en plus du code » (planche 05), activée par défaut comme avant.
    var bioWanted by rememberSaveable { mutableStateOf(true) }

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
        setup && first == null -> stringResource(R.string.np_code_titre)
        setup -> stringResource(R.string.np_code_confirmer)
        else -> stringResource(R.string.np_coffre_scelle)
    }
    val subtitle = when {
        setup -> stringResource(R.string.np_code_sous_titre)
        wantsBio && bioPassed -> stringResource(R.string.np_empreinte_verifiee)
        wantsBio -> stringResource(R.string.np_etape1_empreinte)
        else -> stringResource(R.string.np_saisir_code)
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
                        if (bioAvailable && bioWanted) BiometricGate.prompt(activity) { ok -> container.account.update { s -> s.copy(biometricEnabled = ok) } }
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

    PinView(
        title = title,
        subtitle = subtitle,
        stepLabel = setup,
        entryLength = entry.length,
        message = message,
        hint = if (setup && first == null) stringResource(R.string.np_code_conseil) else null,
        showBioToggle = setup && bioAvailable,
        bioToggle = bioWanted,
        onBioToggle = { bioWanted = it },
        bioKey = !setup && wantsBio,
        bioPassed = bioPassed,
        onDigit = { k -> if (entry.length < 12) entry += k },
        onDelete = { entry = entry.dropLast(1) },
        onBio = { if (!setup && wantsBio && BiometricGate.canPrompt(activity)) askBio { ok -> bioPassed = ok } },
        canSubmit = entry.length >= PinManager.MIN_LENGTH && !busy,
        submitLabel = if (setup && first == null) stringResource(R.string.continuer) else stringResource(R.string.valider),
        onSubmit = { submit(entry) },
    )
}
