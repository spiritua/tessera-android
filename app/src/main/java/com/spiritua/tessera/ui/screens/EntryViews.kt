package com.spiritua.tessera.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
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
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.spiritua.tessera.R
import com.spiritua.tessera.ui.components.Aide
import com.spiritua.tessera.ui.components.ChampEtat
import com.spiritua.tessera.ui.components.EncartOr
import com.spiritua.tessera.ui.components.GhostButton
import com.spiritua.tessera.ui.components.GlassCard
import com.spiritua.tessera.ui.components.GoogleG
import com.spiritua.tessera.ui.components.LField
import com.spiritua.tessera.ui.components.LinkButton
import com.spiritua.tessera.ui.components.LucioleLogo
import com.spiritua.tessera.ui.components.LucioleMark
import com.spiritua.tessera.ui.components.LuciolePoint
import com.spiritua.tessera.ui.components.LueurButton
import com.spiritua.tessera.ui.components.OrDivider
import com.spiritua.tessera.ui.components.Pill
import com.spiritua.tessera.ui.components.PointEteint
import com.spiritua.tessera.ui.components.RoundIconButton
import com.spiritua.tessera.ui.components.TIcon
import com.spiritua.tessera.ui.components.TIcons
import com.spiritua.tessera.ui.components.TSwitch
import com.spiritua.tessera.ui.components.Toits
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.theme.Fib
import com.spiritua.tessera.ui.theme.HaloTexte
import com.spiritua.tessera.ui.theme.Mouvement
import com.spiritua.tessera.ui.theme.Rayons
import com.spiritua.tessera.ui.theme.SerifFamily
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import com.spiritua.tessera.ui.theme.motionAllowed
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// =====================================================================================================
// Parcours d'entrée « Nuit de Paris » (planches 01 à 05) : vues SANS logique. Les écrans de EntryScreens.kt
// gardent toute la logique (AccountSetup, LoginThrottle, InputRules, SetupDiagnostics, Google) et leur passent
// l'état ; les tests de capture (src/test/.../ui/capture) les affichent avec des données d'exemple.
// =====================================================================================================

// ------------------------------------------------------------------------------------------------- Entrée animée

/**
 * Transition depuis la fin de l'ouverture (planche « Mouvement ») : le logo final remonte et rétrécit jusqu'à sa
 * place en 610 ms (élément partagé), le mot reste allumé, chaque bloc du formulaire monte de 21 dp en fondu,
 * décalé de 89 ms. « Supprimer les animations » : tout est en place tout de suite.
 */
@Stable
class IntroClock(val active: Boolean) {
    val t = Animatable(if (active) 0f else END)
    companion object { const val END = 1400f }
}

val LocalIntro = compositionLocalOf { IntroClock(false) }

@Composable
fun rememberIntro(fromOpening: Boolean): IntroClock {
    val motion = motionAllowed()
    val clock = remember { IntroClock(fromOpening && motion) }
    LaunchedEffect(clock) {
        if (clock.active) clock.t.animateTo(IntroClock.END, tween(IntroClock.END.toInt(), easing = LinearEasing))
    }
    return clock
}

private fun prog(t: Float, start: Float, dur: Float = Mouvement.OUVERTURE_MS.toFloat()): Float =
    Mouvement.Courbe.transform(((t - start) / dur).coerceIn(0f, 1f))

/** Bloc du formulaire : monte de 21 dp en fondu, décalé de 89 ms par rang. */
fun Modifier.introBlock(clock: IntroClock, index: Int): Modifier = if (!clock.active) this else graphicsLayer {
    val q = prog(clock.t.value, 160f + Mouvement.DECALAGE_BLOC_MS * index)
    alpha = q
    translationY = (1f - q) * 21.dp.toPx()
}

/** Voile de nuit de l'ouverture qui s'efface (enchaînement sans rupture de fond). */
@Composable
fun BoxScope.IntroNight(clock: IntroClock) {
    if (!clock.active) return
    Box(
        Modifier.matchParentSizeCompat().drawBehind {
            val a = 1f - ((clock.t.value) / 420f).coerceIn(0f, 1f)
            if (a > 0f) drawRect(Brush.verticalGradient(listOf(Color(LucioleMark.NIGHT0), Color(LucioleMark.NIGHT1))), alpha = a)
        },
    )
}

private fun Modifier.matchParentSizeCompat(): Modifier = this.fillMaxSize()

/** Taille du carré du logo à la fin de l'ouverture (= icône du splash, viewport 108). */
private val OPENING_SIDE = 288.dp
/** Le dessin du logo occupe 62,71 unités du viewport 108, centré en (56,735 ; 53,165). */
private const val LOGO_VB = 62.71f
private const val LOGO_CX = 56.735f
private const val LOGO_CY = 53.165f

/** Logo recadré sur son dessin : [box] = largeur visible du logo (comme l'image de la maquette). */
@Composable
fun LogoRecadre(box: Dp, modifier: Modifier = Modifier) {
    val side = box * (108f / LOGO_VB)
    val k = side / 108f
    Box(modifier.size(box), contentAlignment = Alignment.Center) {
        LucioleLogo(side, Modifier.requiredSize(side).offset(x = k * (54f - LOGO_CX), y = k * (54f - LOGO_CY)))
    }
}

/**
 * En-tête de la connexion : logo, « Luzelle » (Garamond, halo), devise italique. Avec [clock] actif, le logo et le
 * mot partent de leur place à la fin de l'ouverture (centre de l'écran, 288 dp, mot à 46 sp) et rejoignent la leur.
 */
@Composable
fun LucioleHero(clock: IntroClock, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    var logoDelta by remember { mutableStateOf<Offset?>(null) }
    var wordDelta by remember { mutableStateOf<Offset?>(null) }
    val logoBox = 104.dp
    val startScale = (OPENING_SIDE.value * LOGO_VB / 108f) / logoBox.value
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        LogoRecadre(
            logoBox,
            Modifier
                .onGloballyPositioned { c ->
                    if (!clock.active || logoDelta != null) return@onGloballyPositioned
                    val root = c.findRootCoordinates().size
                    val p = c.positionInRoot()
                    val k = with(density) { (OPENING_SIDE / 108f).toPx() }
                    val startX = root.width / 2f + (LOGO_CX - 54f) * k
                    val startY = root.height / 2f + (LOGO_CY - 54f) * k
                    logoDelta = Offset(startX - (p.x + c.size.width / 2f), startY - (p.y + c.size.height / 2f))
                }
                .graphicsLayer {
                    if (!clock.active) return@graphicsLayer
                    val d = logoDelta
                    if (d == null) { alpha = 0f; return@graphicsLayer }
                    val q = prog(clock.t.value, 0f)
                    translationX = d.x * (1f - q); translationY = d.y * (1f - q)
                    val s = startScale + (1f - startScale) * q
                    scaleX = s; scaleY = s
                },
        )
        Text(
            "Luzelle",
            style = TType.T42.copy(fontWeight = FontWeight.Normal, letterSpacing = 0.07.em, shadow = HaloTexte),
            modifier = Modifier
                .padding(top = Fib.S8)
                .onGloballyPositioned { c ->
                    if (!clock.active || wordDelta != null) return@onGloballyPositioned
                    val root = c.findRootCoordinates().size
                    val p = c.positionInRoot()
                    val h46 = c.size.height * 46f / 42f
                    val startY = root.height / 2f + with(density) { 94.dp.toPx() } + h46 / 2f
                    wordDelta = Offset(root.width / 2f - (p.x + c.size.width / 2f), startY - (p.y + c.size.height / 2f))
                }
                .graphicsLayer {
                    if (!clock.active) return@graphicsLayer
                    val d = wordDelta
                    if (d == null) { alpha = 0f; return@graphicsLayer }
                    val q = prog(clock.t.value, 0f)
                    translationX = d.x * (1f - q); translationY = d.y * (1f - q)
                    val s = 46f / 42f + (1f - 46f / 42f) * q
                    scaleX = s; scaleY = s
                },
        )
        Text(
            stringResource(R.string.np_devise),
            style = TType.Devise,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = Fib.S5).introBlock(clock, 0),
        )
    }
}

// ------------------------------------------------------------------------------------------------- Mise en page

/**
 * Colonne d'écran défilante : le haut reste en haut, le bas (actions au pouce, loi de Fitts) reste en bas quand
 * tout tient ; sinon tout défile. Remplace « Spacer(weight) », sans effet dans une colonne défilante.
 */
@Composable
fun FillScroll(
    padding: androidx.compose.foundation.layout.PaddingValues,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    gap: Dp = Fib.S34,
    top: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
    bottom: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        val h = maxHeight
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Column(
                Modifier.fillMaxWidth().heightIn(min = h).padding(padding),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = horizontalAlignment,
            ) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = horizontalAlignment) { top() }
                Column(Modifier.fillMaxWidth().padding(top = gap), horizontalAlignment = horizontalAlignment) { bottom() }
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------- Connexion (01)

@Composable
fun LoginView(
    email: String,
    onEmail: (String) -> Unit,
    password: String,
    onPassword: (String) -> Unit,
    emailValid: Boolean,
    busy: Boolean,
    canSubmit: Boolean,
    error: String?,
    demo: Boolean,
    onSubmit: () -> Unit,
    onForgot: () -> Unit,
    onSignup: () -> Unit,
    clock: IntroClock = remember { IntroClock(false) },
    google: @Composable () -> Unit,
    below: @Composable () -> Unit = {},
) {
    Backdrop(toits = Toits.Haut, proches = false) {
        IntroNight(clock)
        FillScroll(
            androidx.compose.foundation.layout.PaddingValues(start = Fib.Marge, end = Fib.Marge, top = Fib.S34, bottom = Fib.S5),
            horizontalAlignment = Alignment.CenterHorizontally,
            top = {
            LucioleHero(clock)
            if (demo) {
                Spacer(Modifier.height(Fib.S13))
                Pill(stringResource(R.string.mode_demo_hors_ligne_rien), TColors.Or, Modifier.introBlock(clock, 0))
            }
            Spacer(Modifier.height(Fib.S34))
            GlassCard(Modifier.fillMaxWidth().introBlock(clock, 1), reflet = true, padding = Fib.S21) {
                LField(
                    email, onEmail,
                    label = stringResource(R.string.adresse_e_mail),
                    placeholder = "prenom@exemple.fr",
                    leading = TIcons.Mail,
                    etat = if (emailValid) ChampEtat.Ok else ChampEtat.Repos,
                    keyboardType = KeyboardType.Email,
                    maxLength = com.spiritua.tessera.security.InputRules.EMAIL_MAX,
                    trailing = if (emailValid) ({ CheckSign(stringResource(R.string.np_adresse_valide)) }) else null,
                )
                Spacer(Modifier.height(Fib.S21))
                LField(
                    password, onPassword,
                    label = stringResource(R.string.mot_passe),
                    leading = TIcons.Lock2,
                    password = true,
                    imeAction = ImeAction.Done,
                    showPasswordLabel = stringResource(R.string.np_afficher_mdp),
                    hidePasswordLabel = stringResource(R.string.np_masquer_mdp),
                )
                Box(Modifier.fillMaxWidth().padding(top = Fib.S5), contentAlignment = Alignment.CenterEnd) {
                    Text(
                        stringResource(R.string.mot_passe_oublie),
                        style = TType.T13.copy(color = TColors.Or),
                        modifier = Modifier.clip(RoundedCornerShape(Rayons.R8)).clickable(role = Role.Button, onClick = onForgot).padding(vertical = Fib.S8, horizontal = Fib.S3),
                    )
                }
                if (error != null) Aide(error, ChampEtat.Erreur, Modifier.padding(top = Fib.S3))
            }
            Spacer(Modifier.height(Fib.S21))
            LueurButton(
                if (busy) stringResource(R.string.connexion) else stringResource(R.string.se_connecter),
                Modifier.fillMaxWidth().introBlock(clock, 2), enabled = canSubmit, onClick = onSubmit,
            )
            Box(Modifier.fillMaxWidth().introBlock(clock, 3)) { below() }
            OrDivider(stringResource(R.string.np_ou), Modifier.padding(vertical = Fib.S21).introBlock(clock, 3))
            Box(Modifier.fillMaxWidth().introBlock(clock, 4)) { google() }
            },
            bottom = {
                AccountSwitch(stringResource(R.string.np_pas_de_compte), stringResource(R.string.creer_compte), onSignup, Modifier.introBlock(clock, 5))
            },
        )
    }
}

/** « Pas encore de compte ? Créer un compte » : lien or, cible 48 dp. */
@Composable
fun AccountSwitch(question: String, action: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Text(question, style = TType.T13)
        Text(
            action,
            style = TType.T13.copy(color = TColors.Or, fontWeight = FontWeight.SemiBold),
            modifier = Modifier.clip(RoundedCornerShape(Rayons.R8)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 5.dp, vertical = Fib.S13),
        )
    }
}

@Composable
private fun CheckSign(description: String, color: Color = TColors.Lueur) {
    Box(Modifier.padding(end = Fib.S8).semantics { contentDescription = description }) {
        TIcon(TIcons.CheckFine, tint = color, size = 20.dp, stroke = 1.8f)
    }
}

/** Visage du bouton « Continuer avec Google » : verre, G aux couleurs adoucies. */
@Composable
fun GoogleButtonView(label: String, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    GhostButton(label, modifier.fillMaxWidth(), enabled = enabled, leading = { GoogleG(size = 20.dp, enabled = enabled) }, onClick = onClick)
}

// ------------------------------------------------------------------------------------------------- Inscription (02)

/** En-tête d'étape : retour, « Étape n sur 3 », points (le point courant est une luciole). */
@Composable
fun StepHeader(step: Int, total: Int, onBack: (() -> Unit)?, dots: Boolean = true, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().offset(x = (-13).dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        if (onBack != null) RoundIconButton(TIcons.Back, stringResource(R.string.retour), tint = TColors.Texte, onClick = onBack)
        else Spacer(Modifier.width(13.dp))
        Text(stringResource(R.string.np_etape_sur, step, total).uppercase(), style = TType.T11)
        Spacer(Modifier.weight(1f))
        if (dots) {
            Row(Modifier.offset(x = 13.dp), horizontalArrangement = Arrangement.spacedBy(Fib.S8), verticalAlignment = Alignment.CenterVertically) {
                for (i in 1..total) if (i == step) LuciolePoint(size = 5.dp) else PointEteint(size = 5.dp, filled = true)
            }
        }
    }
}

@Composable
fun SignupView(
    handle: String,
    onHandle: (String) -> Unit,
    handleEtat: ChampEtat,
    handleHelp: String,
    email: String,
    onEmail: (String) -> Unit,
    emailEtat: ChampEtat,
    emailHelp: String?,
    suggestionDomain: String?,
    onSuggestion: () -> Unit,
    password: String,
    onPassword: (String) -> Unit,
    score: Int,
    passwordHelp: String?,
    passwordError: Boolean,
    consent: Boolean,
    onConsent: (Boolean) -> Unit,
    onTerms: () -> Unit,
    onPrivacy: () -> Unit,
    blocker: String?,
    error: String?,
    busy: Boolean,
    ready: Boolean,
    onSubmit: () -> Unit,
    onBack: () -> Unit,
    onLogin: () -> Unit,
    below: @Composable () -> Unit = {},
) {
    Backdrop(toits = Toits.Bas, proches = false) {
        FillScroll(
            androidx.compose.foundation.layout.PaddingValues(start = Fib.Marge, end = Fib.Marge, top = Fib.S13, bottom = Fib.S5),
            gap = Fib.S21,
            top = {
            StepHeader(1, 3, onBack)
            Text(stringResource(R.string.np_creer_votre_compte), style = TType.T33, modifier = Modifier.padding(top = Fib.S21))
            Text(stringResource(R.string.np_inscription_sous_titre), style = TType.T13.copy(fontSize = 15.sp, lineHeight = 22.sp), modifier = Modifier.padding(top = Fib.S8))
            Spacer(Modifier.height(Fib.S34))
            LField(
                handle, onHandle,
                label = stringResource(R.string.np_pseudo), prefix = "@", placeholder = "camille_r",
                etat = handleEtat, help = handleHelp,
                maxLength = com.spiritua.tessera.security.InputRules.HANDLE_FIELD_MAX,
                trailing = if (handleEtat == ChampEtat.Ok) ({ CheckSign(handleHelp) }) else null,
            )
            Spacer(Modifier.height(Fib.S21))
            LField(
                email, onEmail,
                label = stringResource(R.string.adresse_e_mail), placeholder = "prenom@exemple.fr",
                etat = emailEtat, help = emailHelp,
                keyboardType = KeyboardType.Email,
                maxLength = com.spiritua.tessera.security.InputRules.EMAIL_MAX,
                trailing = when (emailEtat) {
                    ChampEtat.Erreur -> ({ Box(Modifier.padding(end = Fib.S8)) { TIcon(TIcons.AlertCircle, tint = TColors.DangerVif, size = 20.dp, stroke = 1.8f) } })
                    ChampEtat.Ok -> ({ CheckSign(stringResource(R.string.np_adresse_valide)) })
                    else -> null
                },
            )
            if (suggestionDomain != null) {
                Spacer(Modifier.height(Fib.S8))
                SuggestionChip(suggestionDomain, onSuggestion)
            }
            Spacer(Modifier.height(Fib.S21))
            LField(
                password, onPassword,
                label = stringResource(R.string.mot_passe),
                password = true, imeAction = ImeAction.Done,
                etat = if (passwordError) ChampEtat.Erreur else ChampEtat.Repos,
                showPasswordLabel = stringResource(R.string.np_afficher_mdp),
                hidePasswordLabel = stringResource(R.string.np_masquer_mdp),
            )
            Spacer(Modifier.height(Fib.S8 + Fib.S3))
            PasswordBars(score)
            if (passwordHelp != null) Aide(passwordHelp, if (passwordError) ChampEtat.Erreur else ChampEtat.Repos, Modifier.padding(top = Fib.S8))
            Spacer(Modifier.height(Fib.S21))
            ConsentRow(consent, onConsent, onTerms, onPrivacy)
            },
            bottom = {
            if (error != null) Aide(error, ChampEtat.Erreur, Modifier.fillMaxWidth().padding(bottom = Fib.S13), TextAlign.Center)
            else if (blocker != null) Aide(blocker, ChampEtat.Repos, Modifier.fillMaxWidth().padding(bottom = Fib.S13), TextAlign.Center)
            LueurButton(
                if (busy) stringResource(R.string.creation) else stringResource(R.string.creer_mon_compte),
                Modifier.fillMaxWidth(), enabled = ready, onClick = onSubmit,
            )
            below()
            AccountSwitch(stringResource(R.string.np_deja_inscrit), stringResource(R.string.se_connecter), onLogin)
            },
        )
    }
}

@Composable
private fun SuggestionChip(domain: String, onClick: () -> Unit) {
    val text = stringResource(R.string.np_vouliez_vous_dire, "\u0000")
    val parts = text.split("\u0000")
    Row(
        Modifier.height(44.dp).clip(RoundedCornerShape(22.dp)).background(TColors.Lueur.copy(alpha = 0.08f))
            .border(1.dp, TColors.Lueur.copy(alpha = 0.35f), RoundedCornerShape(22.dp))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            buildAnnotatedString {
                append(parts.getOrElse(0) { "" })
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(domain) }
                append(parts.getOrElse(1) { "" })
            },
            style = TType.T13.copy(fontSize = 14.sp, color = TColors.LueurClaire),
        )
    }
}

/** Jauge du mot de passe : 4 segments ; la lueur seulement quand c'est solide. */
@Composable
fun PasswordBars(score: Int) {
    val col = when (score) { 1 -> TColors.DangerVif; 2 -> TColors.Or; else -> TColors.Lueur }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        for (i in 1..4) {
            val on = i <= score
            Box(
                Modifier.weight(1f).height(3.dp)
                    .drawBehind { if (on) drawRoundRect(col.copy(alpha = 0.35f), Offset(0f, -2.dp.toPx()), Size(size.width, size.height + 4.dp.toPx()), androidx.compose.ui.geometry.CornerRadius(4.dp.toPx())) }
                    .clip(RoundedCornerShape(3.dp)).background(if (on) col else Color(0xFF2C374A)),
            )
        }
    }
}

@Composable
private fun ConsentRow(checked: Boolean, onChange: (Boolean) -> Unit, onTerms: () -> Unit, onPrivacy: () -> Unit) {
    val link = TextLinkStyles(SpanStyle(color = TColors.Or))
    val terms = stringResource(R.string.np_consent_conditions)
    val privacy = stringResource(R.string.np_consent_politique)
    val text: AnnotatedString = buildAnnotatedString {
        append(stringResource(R.string.np_consent_debut))
        withLink(LinkAnnotation.Clickable("conditions", link) { onTerms() }) { append(terms) }
        append(stringResource(R.string.np_consent_et))
        withLink(LinkAnnotation.Clickable("politique", link) { onPrivacy() }) { append(privacy) }
        append(stringResource(R.string.np_consent_fin))
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Checkbox) { onChange(!checked) },
        horizontalArrangement = Arrangement.spacedBy(Fib.S13),
    ) {
        Box(
            Modifier.size(24.dp).clip(RoundedCornerShape(Rayons.R8))
                .background(if (checked) TColors.Lueur.copy(alpha = 0.2f) else TColors.Champ)
                .border(1.dp, if (checked) TColors.Lueur.copy(alpha = 0.6f) else TColors.FiletChamp, RoundedCornerShape(Rayons.R8)),
            contentAlignment = Alignment.Center,
        ) { if (checked) TIcon(TIcons.CheckFine, tint = TColors.LueurClaire, size = 16.dp, stroke = 2.4f) }
        Text(text, style = TType.T13.copy(fontSize = 14.sp, lineHeight = 21.sp))
    }
}

// ------------------------------------------------------------------------------------------------- Vérification (03)

@Composable
fun VerifyEmailView(
    email: String,
    busy: Boolean,
    message: String?,
    resendSeconds: Int,
    onOpenMail: () -> Unit,
    onClicked: () -> Unit,
    onResend: () -> Unit,
    onChangeAddress: () -> Unit,
    onBack: () -> Unit,
    below: @Composable () -> Unit = {},
) {
    Backdrop(toits = Toits.Bas, proches = false) {
        FillScroll(
            androidx.compose.foundation.layout.PaddingValues(start = Fib.Marge, end = Fib.Marge, top = Fib.S13, bottom = Fib.S5),
            top = {
            StepHeader(2, 3, onBack, dots = false)
            EnvelopeSeal(Modifier.align(Alignment.CenterHorizontally).padding(top = Fib.S21))
            Text(stringResource(R.string.np_lien_attend), style = TType.T33, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = Fib.S13))
            Text(stringResource(R.string.np_envoye_a), style = TType.T16.copy(color = TColors.Texte2), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = Fib.S8))
            if (email.isNotBlank()) Text(email, style = TType.T16.copy(color = TColors.Ivoire, fontWeight = FontWeight.SemiBold), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            GlassCard(Modifier.fillMaxWidth().padding(top = Fib.S21), reflet = true, padding = 0.dp) {
                Row(Modifier.padding(horizontal = 18.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Fib.S13)) {
                    LuciolePoint(Modifier.padding(horizontal = 5.dp), breathe = true)
                    Column(Modifier.weight(1f)) {
                        Text(if (busy) stringResource(R.string.verification_2) else stringResource(R.string.np_attente_clic), style = TType.T15)
                        Text(stringResource(R.string.np_attente_clic_detail), style = TType.T13, modifier = Modifier.padding(top = Fib.S3))
                    }
                }
            }
            EncartOr(Modifier.padding(top = Fib.S13)) {
                val spam = stringResource(R.string.np_spam); val promo = stringResource(R.string.np_promotions)
                val raw = stringResource(R.string.np_spam_conseil, "\u0001", "\u0002")
                Text(
                    buildAnnotatedString {
                        val a = raw.indexOf('\u0001'); val b = raw.indexOf('\u0002')
                        if (a < 0 || b < 0) append(raw.replace("\u0001", spam).replace("\u0002", promo)) else {
                            val (i1, w1, i2, w2) = if (a < b) listOf(a, 1, b, 2) else listOf(b, 2, a, 1)
                            append(raw.substring(0, i1)); withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(if (w1 == 1) spam else promo) }
                            append(raw.substring(i1 + 1, i2)); withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(if (w2 == 1) spam else promo) }
                            append(raw.substring(i2 + 1))
                        }
                    },
                    style = TType.T13.copy(color = TColors.OrTexte),
                )
            }
            if (message != null) Aide(message, ChampEtat.Repos, Modifier.fillMaxWidth().padding(top = Fib.S13), TextAlign.Center)
            },
            bottom = {
            LueurButton(stringResource(R.string.np_ouvrir_messagerie), Modifier.fillMaxWidth(), icon = TIcons.Mail, onClick = onOpenMail)
            GhostButton(
                if (busy) stringResource(R.string.verification_2) else stringResource(R.string.np_j_ai_clique),
                Modifier.fillMaxWidth().padding(top = Fib.S13), enabled = !busy, onClick = onClicked,
            )
            below()
            Row(Modifier.fillMaxWidth().padding(top = Fib.S8), horizontalArrangement = Arrangement.SpaceBetween) {
                LinkButton(
                    if (resendSeconds > 0) stringResource(R.string.np_renvoyer_dans, "%d:%02d".format(resendSeconds / 60, resendSeconds % 60)) else stringResource(R.string.renvoyer_lien),
                    enabled = resendSeconds <= 0, onClick = onResend,
                )
                LinkButton(stringResource(R.string.np_modifier_adresse), onClick = onChangeAddress)
            }
            },
        )
    }
}

/** Enveloppe scellée d'un cachet de cire, une luciole en orbite (8 s par tour ; immobile si animations coupées). */
@Composable
fun EnvelopeSeal(modifier: Modifier = Modifier) {
    val motion = motionAllowed()
    val angle = if (motion) {
        val tr = androidx.compose.animation.core.rememberInfiniteTransition(label = "orbite")
        tr.animateFloat(0f, 360f, androidx.compose.animation.core.infiniteRepeatable(tween(8000, easing = LinearEasing)), label = "orbite").value
    } else 200f
    Box(modifier.size(178.dp, 150.dp)) {
        Canvas(Modifier.fillMaxSize()) {
            val k = size.width / 178f
            drawCircle(Brush.radialGradient(listOf(TColors.Or.copy(alpha = 0.14f), TColors.Or.copy(alpha = 0f)), center, size.width * 0.42f), size.width * 0.42f)
            val line = Color(0xFFC9B78A)
            drawRoundRect(Color(0xCC111829), Offset(39 * k, 40 * k), Size(100 * k, 70 * k), androidx.compose.ui.geometry.CornerRadius(10 * k))
            drawRoundRect(line, Offset(39 * k, 40 * k), Size(100 * k, 70 * k), androidx.compose.ui.geometry.CornerRadius(10 * k), style = Stroke(1.3f * k))
            val flap = androidx.compose.ui.graphics.Path().apply { moveTo(41 * k, 44 * k); lineTo(89 * k, 80 * k); lineTo(137 * k, 44 * k) }
            drawPath(flap, line, style = Stroke(1.3f * k))
            val c = Offset(89 * k, 82 * k)
            drawCircle(Color(0xFF8E3B32), 13 * k, c)
            drawCircle(Color(0xFFC26A5C), 13 * k, c, style = Stroke(1f * k, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2 * k, 2.4f * k))))
            val tick = androidx.compose.ui.graphics.Path().apply { moveTo(84 * k, 82.5f * k); lineTo(87.4f * k, 85.7f * k); lineTo(93.4f * k, 79.3f * k) }
            drawPath(tick, Color(0xFFF6D9C0), style = Stroke(1.6f * k, cap = androidx.compose.ui.graphics.StrokeCap.Round))
            drawOval(
                TColors.Lueur.copy(alpha = 0.18f), Offset(15 * k, 19 * k), Size(148 * k, 112 * k),
                style = Stroke(1f * k, cap = androidx.compose.ui.graphics.StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(1 * k, 6 * k))),
            )
        }
        // Luciole sur l'ellipse (rx 74, ry 56, centre 89,75)
        val rad = angle / 180f * PI.toFloat() - PI.toFloat() / 2
        val x = 89f + 74f * cos(rad); val y = 75f + 56f * sin(rad)
        LuciolePoint(Modifier.offset(x = (x - 3f).dp, y = (y - 3f).dp), breathe = true)
    }
}

// ------------------------------------------------------------------------------------------------- Attente (04)

enum class StageState { Done, Current, Todo, Failed }

class StageRow(val label: String, val state: StageState, val seconds: Float? = null, val detail: String? = null)

/**
 * Écran d'attente de la mise en service : jamais d'écran qui tourne sans fin. Chaque étape dit où l'on en est et
 * combien de temps elle prend ; au-delà d'un délai, un encart doré explique ; en cas d'échec : Réessayer, Revenir,
 * Détails (journal de diagnostic).
 */
@Composable
fun SetupWaitView(
    greeting: String,
    stages: List<StageRow>,
    slow: Boolean,
    error: String?,
    onRetry: (() -> Unit)?,
    onBack: (() -> Unit)?,
    onDetails: () -> Unit,
) {
    Backdrop(toits = Toits.Haut, proches = false) {
        FillScroll(
            androidx.compose.foundation.layout.PaddingValues(start = Fib.Marge, end = Fib.Marge, top = Fib.S55, bottom = Fib.S21),
            horizontalAlignment = Alignment.CenterHorizontally,
            top = {
            Box(Modifier.size(89.dp)) {
                LogoRecadre(89.dp, Modifier.graphicsLayer { alpha = 0.9f })
                LuciolePoint(Modifier.offset(30.dp, 30.dp), size = 7.dp, breathe = true)
            }
            Text(greeting, style = TType.T33, textAlign = TextAlign.Center, modifier = Modifier.padding(top = Fib.S21))
            Text(stringResource(R.string.np_coffre_allume), style = TType.T16.copy(color = TColors.Texte2), textAlign = TextAlign.Center, modifier = Modifier.padding(top = Fib.S5))
            GlassCard(Modifier.fillMaxWidth().padding(top = Fib.S34), padding = 0.dp) {
                Column(Modifier.padding(horizontal = 18.dp, vertical = Fib.S8)) {
                    for (s in stages) StageLine(s)
                }
            }
            if (error != null || slow) {
                Column(
                    Modifier.padding(top = Fib.S13).fillMaxWidth().clip(RoundedCornerShape(Rayons.R21))
                        .background(TColors.Or.copy(alpha = 0.07f)).border(1.dp, TColors.Or.copy(alpha = 0.25f), RoundedCornerShape(Rayons.R21))
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(Fib.S13)) {
                        TIcon(if (error != null) TIcons.AlertCircle else TIcons.Wifi, tint = TColors.Or, size = 22.dp, stroke = 1.6f)
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(if (error != null) R.string.np_arret_titre else R.string.np_plus_long), style = TType.T15.copy(color = TColors.Ivoire))
                            Text(error ?: stringResource(R.string.np_plus_long_detail), style = TType.T13.copy(color = TColors.OrTexte), modifier = Modifier.padding(top = Fib.S5))
                        }
                    }
                    if (onRetry != null || onBack != null) {
                        Row(Modifier.fillMaxWidth().padding(top = Fib.S13), horizontalArrangement = Arrangement.spacedBy(Fib.S8)) {
                            if (onRetry != null) GhostButton(stringResource(R.string.diag_reessayer), Modifier.weight(1f), height = 48.dp, onClick = onRetry)
                            if (onBack != null) LinkButton(stringResource(R.string.np_revenir), Modifier.weight(1f), onClick = onBack)
                        }
                    }
                }
            }
            LinkButton(stringResource(R.string.diag_details), Modifier.padding(top = Fib.S8), color = TColors.Texte3, onClick = onDetails)
            },
            bottom = {
                Text(stringResource(R.string.np_jamais_sans_fin), style = TType.T13.copy(color = TColors.Texte3), textAlign = TextAlign.Center)
            },
        )
    }
}

@Composable
private fun StageLine(s: StageRow) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Fib.S13)) {
        Box(Modifier.width(20.dp), contentAlignment = Alignment.Center) {
            when (s.state) {
                StageState.Done -> TIcon(TIcons.CheckFine, tint = TColors.Lueur, size = 20.dp, stroke = 1.9f)
                StageState.Current -> LuciolePoint(breathe = true)
                StageState.Failed -> TIcon(TIcons.AlertCircle, tint = TColors.Or, size = 18.dp, stroke = 1.7f)
                StageState.Todo -> PointEteint(size = 7.dp)
            }
        }
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(
                s.label,
                style = TType.T15.copy(
                    fontWeight = if (s.state == StageState.Current || s.state == StageState.Failed) FontWeight.SemiBold else FontWeight.Medium,
                    color = when (s.state) { StageState.Current, StageState.Failed -> TColors.Ivoire; StageState.Done -> TColors.Texte2; else -> TColors.Texte3 },
                ),
            )
            if (s.detail != null) Text(s.detail, style = TType.Aide)
        }
        if (s.seconds != null) {
            Text(
                stringResource(R.string.np_secondes, String.format(java.util.Locale.getDefault(), if (s.seconds < 10f) "%.1f" else "%.0f", s.seconds)),
                style = TType.Meta.copy(color = if (s.state == StageState.Current) TColors.Or else TColors.Texte3),
            )
        }
    }
}

// ------------------------------------------------------------------------------------------------- Code (05)

@Composable
fun PinView(
    title: String,
    subtitle: String,
    stepLabel: Boolean,
    entryLength: Int,
    message: String?,
    hint: String?,
    showBioToggle: Boolean,
    bioToggle: Boolean,
    onBioToggle: (Boolean) -> Unit,
    bioKey: Boolean,
    bioPassed: Boolean,
    onDigit: (String) -> Unit,
    onDelete: () -> Unit,
    onBio: () -> Unit,
    canSubmit: Boolean,
    submitLabel: String,
    onSubmit: () -> Unit,
) {
    Backdrop(toits = Toits.Bas, proches = false) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
                .padding(start = Fib.Marge, end = Fib.Marge, top = Fib.S13, bottom = Fib.S21),
        ) {
            if (stepLabel) StepHeader(3, 3, onBack = null, dots = false)
            else Spacer(Modifier.height(Fib.S34))
            Text(title, style = TType.T33, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = Fib.S13))
            Text(subtitle, style = TType.T13.copy(fontSize = 15.sp, lineHeight = 22.sp), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = Fib.S8))
            val shown = maxOf(6, entryLength)
            val dotsLabel = stringResource(R.string.np_chiffres_saisis, entryLength, shown)
            Row(
                Modifier.fillMaxWidth().padding(top = Fib.S34).height(21.dp)
                    .semantics { contentDescription = dotsLabel },
                horizontalArrangement = Arrangement.spacedBy(Fib.S21, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (i in 0 until shown) {
                    if (i < entryLength) LuciolePoint(breathe = i == entryLength - 1) else PointEteint()
                }
            }
            val note = message ?: hint
            if (note != null) Aide(note, ChampEtat.Repos, Modifier.fillMaxWidth().padding(top = Fib.S13), TextAlign.Center)
            if (showBioToggle) {
                GlassCard(Modifier.fillMaxWidth().padding(top = Fib.S21), padding = 0.dp) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = Fib.S13), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Fib.S13)) {
                        TIcon(TIcons.FingerprintFine, tint = TColors.Or, size = 34.dp, stroke = 1.2f)
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.np_empreinte_plus), style = TType.T15)
                            Text(stringResource(R.string.np_empreinte_plus_detail), style = TType.T13)
                        }
                        TSwitch(bioToggle, onBioToggle, description = stringResource(R.string.np_empreinte_plus))
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Box(Modifier.fillMaxWidth().height(55.dp + Fib.S13), contentAlignment = Alignment.TopCenter) {
                if (canSubmit) LueurButton(submitLabel, Modifier.fillMaxWidth(), onClick = onSubmit)
            }
            Keypad(onDigit, onDelete, if (bioKey) onBio else null, bioPassed)
        }
    }
}

@Composable
private fun Keypad(onDigit: (String) -> Unit, onDelete: () -> Unit, onBio: (() -> Unit)?, bioPassed: Boolean) {
    val view = androidx.compose.ui.platform.LocalView.current
    val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "bio", "0", "del")
    Column(verticalArrangement = Arrangement.spacedBy(Fib.S13)) {
        for (row in keys.chunked(3)) {
            Row(Modifier.fillMaxWidth()) {
                for (k in row) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        when (k) {
                            "bio" -> if (onBio != null) KeyCircle(stringResource(R.string.np_empreinte), plain = true, onClick = onBio) {
                                TIcon(TIcons.FingerprintFine, tint = if (bioPassed) TColors.Lueur else TColors.Texte2, size = 30.dp, stroke = 1.3f)
                            }
                            "del" -> KeyCircle(stringResource(R.string.np_effacer), plain = true, onClick = { com.spiritua.tessera.ui.theme.Ambiance.soft(view); onDelete() }) {
                                TIcon(TIcons.Backspace, tint = TColors.Texte2, size = 26.dp, stroke = 1.5f)
                            }
                            else -> KeyCircle(k, onClick = { com.spiritua.tessera.ui.theme.Ambiance.soft(view); onDigit(k) }) {
                                Text(k, style = androidx.compose.ui.text.TextStyle(fontFamily = SerifFamily, fontSize = 30.sp, color = TColors.Ivoire, fontFeatureSettings = "lnum"))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun KeyCircle(description: String, plain: Boolean = false, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.size(76.dp).clip(CircleShape)
            .then(
                if (plain) Modifier else Modifier
                    .background(Color(0x99101728))
                    .drawBehind { drawRect(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.09f), Color.Transparent), Offset(size.width / 2, 0f), size.width * 0.6f)) }
                    .border(1.dp, Color(0x1AD6E0F0), CircleShape),
            )
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** Salutation selon l'heure : « Bonjour » de 5 h à 18 h, sinon « Bonsoir ». */
@Composable
fun greeting(name: String, hour: Int = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)): String {
    val day = hour in 5..17
    return if (name.isBlank()) stringResource(if (day) R.string.np_bonjour else R.string.np_bonsoir)
    else stringResource(if (day) R.string.np_bonjour_nom else R.string.np_bonsoir_nom, name)
}
