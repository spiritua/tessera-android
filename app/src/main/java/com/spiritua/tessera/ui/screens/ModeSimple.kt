package com.spiritua.tessera.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spiritua.tessera.R
import com.spiritua.tessera.di.AppContainer
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.puzzle.PuzzleEngine
import com.spiritua.tessera.security.BiometricGate
import com.spiritua.tessera.security.PinLockout
import com.spiritua.tessera.security.PinManager
import com.spiritua.tessera.ui.components.GhostButton
import com.spiritua.tessera.ui.components.JadeButton
import com.spiritua.tessera.ui.components.LinkButton
import com.spiritua.tessera.ui.components.PuzzleCanvas
import com.spiritua.tessera.ui.components.TField
import com.spiritua.tessera.ui.components.gesteCercle
import com.spiritua.tessera.ui.theme.Ambiance
import com.spiritua.tessera.ui.theme.SerifFamily
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import com.spiritua.tessera.ui.theme.motionAllowed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Mode simple / mode sécurité.
 *
 * Mode simple : AFFICHAGE seulement. Textes et photos restent lisibles, sans compte à rebours ni empreinte à
 * chaque message. Rien ne change dans le chiffrement, l'effacement à 24 h, le blocage des captures, le
 * verrouillage de l'appli, ni les messages Éclair (une seule vue, choisie par l'expéditeur).
 *
 * Entrer en mode simple exige l'empreinte ou le code ; revenir en sécurité est immédiat et sans condition.
 */
class ModeSimpleApi(val actif: Boolean, val basculer: () -> Unit)

val LocalModeSimple = staticCompositionLocalOf { ModeSimpleApi(false) {} }

@Composable
fun ModeSimpleHost(container: AppContainer, activity: FragmentActivity, geste: Boolean, content: @Composable () -> Unit) {
    val account by container.account.state.collectAsStateWithLifecycle()
    var demande by remember { mutableStateOf(false) }
    var annonce by remember { mutableStateOf<String?>(null) }
    var trace by remember { mutableStateOf<List<Offset>?>(null) }
    val view = LocalView.current
    val simple = account.simpleMode
    val guetteur = remember { GuetteurApi() }
    var dernier by remember { mutableStateOf("") }
    annonce?.let { dernier = it }

    fun passer(v: Boolean) {
        container.account.update { it.copy(simpleMode = v) }
        if (!v) PhotosClaires.vider()
        demande = false
        annonce = Tr.s(if (v) R.string.mode_simple_active else R.string.mode_securite_active)
        Ambiance.soft(view)
    }
    fun basculer() { if (container.account.state.value.simpleMode) passer(false) else demande = true }
    LaunchedEffect(annonce) { if (annonce != null) { delay(2600); annonce = null } }

    CompositionLocalProvider(LocalModeSimple provides ModeSimpleApi(simple) { basculer() }, LocalGuetteur provides guetteur) {
        Box(Modifier.fillMaxSize().gesteCercle(geste && !demande, onTrace = { trace = it }, onCercle = { basculer() })) {
            content()
            GuetteurHost(container, guetteur) { annonce = it }
            trace?.let { Trace(it) }
            if (demande) DemandeModeSimple(container, activity, account.biometricEnabled, onOk = { passer(true) }, onNon = { demande = false })
            AnimatedVisibility(annonce != null, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 104.dp), enter = fadeIn(), exit = fadeOut()) {
                Text(
                    dernier, style = TType.Body.copy(color = TColors.Texte),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.clip(RoundedCornerShape(21.dp)).background(TColors.Nuit3)
                        .border(1.dp, TColors.FiletVerre, RoundedCornerShape(21.dp)).padding(horizontal = 18.dp, vertical = 12.dp),
                )
            }
        }
    }
}

/** Trait de lueur qui suit le doigt. */
@Composable
private fun Trace(points: List<Offset>) {
    Canvas(Modifier.fillMaxSize()) {
        val p = Path().apply { points.forEachIndexed { i, o -> if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) } }
        drawPath(p, TColors.Lueur.copy(alpha = 0.18f), style = Stroke(14.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawPath(p, TColors.LueurClaire, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
private fun DemandeModeSimple(container: AppContainer, activity: FragmentActivity, biometrie: Boolean, onOk: () -> Unit, onNon: () -> Unit) {
    val bio = remember { biometrie && BiometricGate.canPrompt(activity) }
    var parCode by remember { mutableStateOf(!bio) }
    var code by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var occupe by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun verifier() {
        if (occupe || code.isEmpty()) return
        occupe = true
        scope.launch {
            // Même compteur d'essais que l'ouverture de l'appli (attente croissante, effacement si activé).
            val seuil = if (container.account.state.value.wipeOnFails) PinLockout.WIPE_THRESHOLD else 0
            val r = withContext(Dispatchers.Default) { container.pin.verify(code, seuil) }
            code = ""
            when (r) {
                is PinManager.Result.Ok -> onOk()
                is PinManager.Result.Wrong -> message = Tr.s(R.string.code_incorrect_encore_essai_avant, r.attemptsBeforeWait)
                is PinManager.Result.Wait -> message = Tr.s(R.string.trop_essais_reessaie_dans, r.seconds)
                is PinManager.Result.WipeRequired -> {
                    withContext(Dispatchers.Default) { container.wipeEverything() }
                    message = Tr.s(R.string.trop_codes_faux_tout_efface)
                }
            }
            occupe = false
        }
    }
    DemandeModeSimpleView(
        parCode = parCode, code = code, message = message, occupe = occupe, bio = bio,
        onCode = { v -> code = v.filter { it.isDigit() }.take(12) },
        onEmpreinte = { BiometricGate.prompt(activity) { ok -> if (ok) onOk() else { message = Tr.s(R.string.biometrie_annulee_saisis_code); parCode = true } } },
        onParCode = { parCode = true }, onValider = { verifier() }, onNon = onNon,
    )
}

@Composable
internal fun DemandeModeSimpleView(
    parCode: Boolean, code: String, message: String?, occupe: Boolean, bio: Boolean,
    onCode: (String) -> Unit, onEmpreinte: () -> Unit, onParCode: () -> Unit, onValider: () -> Unit, onNon: () -> Unit,
) {
    BackHandler(onBack = onNon)
    Box(
        Modifier.fillMaxSize().background(Color(0xCC05070D)).clickable(remember { MutableInteractionSource() }, indication = null, onClick = onNon),
        contentAlignment = Alignment.BottomCenter,
    ) {
        val forme = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        Column(
            Modifier.fillMaxWidth().clip(forme).background(TColors.Nuit2).border(1.dp, TColors.Or.copy(alpha = 0.22f), forme)
                .clickable(remember { MutableInteractionSource() }, indication = null) {}
                .navigationBarsPadding().padding(horizontal = 21.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(13.dp),
        ) {
            Text(stringResource(R.string.mode_simple_question), style = TType.Body.copy(fontFamily = SerifFamily, fontSize = 26.sp, lineHeight = 31.sp, color = TColors.Ivoire), textAlign = TextAlign.Center)
            Text(stringResource(R.string.mode_simple_explication), style = TType.Body, textAlign = TextAlign.Center)
            if (parCode) {
                TField(code, onCode, stringResource(R.string.mode_simple_code), Modifier.fillMaxWidth(), password = true, keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done, maxLength = 12)
                JadeButton(stringResource(R.string.mode_simple_passer), Modifier.fillMaxWidth(), enabled = !occupe && code.length >= 4, onClick = onValider)
            } else JadeButton(stringResource(R.string.mode_simple_empreinte), Modifier.fillMaxWidth(), onClick = onEmpreinte)
            message?.let { Text(it, style = TType.Small.copy(color = TColors.Gold), textAlign = TextAlign.Center) }
            if (bio && !parCode) GhostButton(stringResource(R.string.mode_simple_par_code), Modifier.fillMaxWidth(), onClick = onParCode)
            LinkButton(stringResource(R.string.mode_simple_rester), onClick = onNon)
        }
    }
}

// ------------------------------------------------------------------------------------------------- Photos en mode simple

/** Photo déchiffrée, en mémoire seulement. [montee] : le puzzle s'est déjà construit une fois. */
class PhotoClaire(val bitmap: Bitmap) { @Volatile var montee: Boolean = false }

/** Dernières photos affichées en mode simple (évite de les retélécharger). Vidé au verrouillage et au retour en sécurité. */
object PhotosClaires {
    private const val MAX = 10
    private val m = object : LinkedHashMap<String, PhotoClaire>(16, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, PhotoClaire>?): Boolean = size > MAX
    }
    @Synchronized fun get(id: String): PhotoClaire? = m[id]
    @Synchronized fun put(id: String, p: PhotoClaire) { m[id] = p }
    @Synchronized fun vider() = m.clear()
}

/** La vraie photo, qui se construit pièce par pièce la première fois. */
@Composable
internal fun PhotoOuverte(photo: PhotoClaire, cipher: ByteArray) {
    val motion = motionAllowed()
    var montee by remember(photo) { mutableStateOf(photo.montee || !motion || cipher.isEmpty()) }
    val b = photo.bitmap
    val ratio = (b.height / b.width.toFloat()).coerceIn(0.6f, 1.4f)
    val w = 220.dp
    val modifier = Modifier.size(w, w * ratio).clip(RoundedCornerShape(16.dp))
    if (montee) {
        photo.montee = true
        Image(b.asImageBitmap(), stringResource(R.string.photo), modifier, contentScale = ContentScale.Crop)
        return
    }
    val px = with(LocalDensity.current) { w.toPx() }.toInt().coerceIn(120, 640)
    val moteur = remember(photo) {
        val h = (px * ratio).toInt()
        PuzzleEngine(px, h, 80).also { e ->
            e.prepare(cipher)
            e.reveal(rogner(b, px, h), android.os.SystemClock.uptimeMillis())
        }
    }
    DisposableEffect(moteur) { onDispose { moteur.release() } }
    PuzzleCanvas(moteur, moteur, modifier) { montee = true }
}

internal fun rogner(b: Bitmap, w: Int, h: Int): Bitmap {
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val k = maxOf(w / b.width.toFloat(), h / b.height.toFloat())
    val m = android.graphics.Matrix().apply { setScale(k, k); postTranslate((w - b.width * k) / 2f, (h - b.height * k) / 2f) }
    android.graphics.Canvas(out).drawBitmap(b, m, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
    return out
}
