package com.spiritua.tessera.ui.auth

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.spiritua.tessera.R
import com.spiritua.tessera.ui.components.GhostButton
import com.spiritua.tessera.ui.components.GlassCard
import com.spiritua.tessera.ui.components.JadeButton
import com.spiritua.tessera.ui.components.LinkButton
import com.spiritua.tessera.ui.screens.SetupWaitView
import com.spiritua.tessera.ui.screens.StageRow
import com.spiritua.tessera.ui.screens.StageState
import com.spiritua.tessera.ui.screens.greeting
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import kotlinx.coroutines.delay

// =====================================================================================================
// Attente et erreur de la mise en service. La LOGIQUE est inchangée (SetupJournal, SetupStep, AccountSetup,
// Réessayer = AccountSetup.resume) : seule la présentation change. Un écran qui s'enveloppe dans
// [SetupOverlayHost] affiche l'écran d'attente plein écran (planche 04) dès qu'une étape tourne ou qu'un échec
// propose « Réessayer » ; sans hôte, l'affichage reste en ligne sous le bouton, comme avant.
// =====================================================================================================

/** Demande d'affichage de l'écran d'attente, publiée par un [SetupStatus]. */
class SetupOverlayRequest(val busy: Boolean, val error: String?, val onRetry: (() -> Unit)?, val onBack: (() -> Unit)?)

class SetupOverlayHostState {
    private val requests = mutableStateMapOf<Any, SetupOverlayRequest>()
    fun set(owner: Any, r: SetupOverlayRequest?) { if (r == null) requests.remove(owner) else requests[owner] = r }
    val current: SetupOverlayRequest? get() = requests.values.firstOrNull { it.busy } ?: requests.values.firstOrNull()
}

val LocalSetupOverlay = compositionLocalOf<SetupOverlayHostState?> { null }

/** Hôte plein écran de l'attente : [name] = pseudo pour la salutation (« Bonsoir Camille »). */
@Composable
fun SetupOverlayHost(name: String, content: @Composable () -> Unit) {
    val host = remember { SetupOverlayHostState() }
    CompositionLocalProvider(LocalSetupOverlay provides host) {
        Box(Modifier.fillMaxSize()) {
            content()
            val req = host.current
            AnimatedVisibility(req != null, enter = fadeIn(tween(200)), exit = fadeOut(tween(200))) {
                // Dernière demande gardée pendant le fondu de sortie.
                var last by remember { mutableStateOf(req) }
                if (req != null) last = req
                last?.let { SetupWaitOverlay(name, it) }
            }
        }
    }
}

/** Étapes regroupées en 4 lignes lisibles (le détail technique reste dans « Détails »). */
private fun stageOf(step: SetupStep?): Int = when (step) {
    null, SetupStep.AUTH -> 2
    SetupStep.MAILBOX -> 3
    else -> 2
}

@Composable
private fun SetupWaitOverlay(name: String, req: SetupOverlayRequest) {
    val step by SetupJournal.step.collectAsState()
    var details by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val starts = remember { mutableStateMapOf<Int, Long>() }
    val ends = remember { mutableStateMapOf<Int, Long>() }
    var lastStage by remember { mutableStateOf(2) }
    var lastLabel by remember { mutableStateOf<Int?>(null) }

    val current = if (req.busy) stageOf(step) else lastStage
    LaunchedEffect(current, req.busy) {
        val t = System.currentTimeMillis()
        if (req.busy) {
            if (starts[current] == null) starts[current] = t
            for (i in 2 until current) if (ends[i] == null) ends[i] = t
            lastStage = current
        }
    }
    LaunchedEffect(step) { step?.let { lastLabel = it.label } }
    LaunchedEffect(req.busy) {
        while (req.busy) { now = System.currentTimeMillis(); delay(100) }
    }
    BackHandler { if (!req.busy) req.onBack?.invoke() }

    fun secs(i: Int): Float? {
        val s = starts[i] ?: return null
        return ((ends[i] ?: now) - s) / 1000f
    }
    val labels = listOf(R.string.np_etape_compte, R.string.np_etape_email, R.string.np_etape_coffre, R.string.np_etape_boite)
    val detail = (step?.label ?: lastLabel)?.let { stringResource(R.string.diag_etape_en_cours, stringResource(it)) }
    val rows = labels.mapIndexed { i, l ->
        val state = when {
            i < 2 || i < current -> StageState.Done
            i == current -> if (req.busy) StageState.Current else StageState.Failed
            else -> StageState.Todo
        }
        StageRow(
            stringResource(l) + if (state == StageState.Current) "…" else "",
            state,
            seconds = if (i >= 2 && state != StageState.Todo) secs(i) else null,
            detail = if (i == current) detail else null,
        )
    }
    val slow = req.busy && (secs(current) ?: 0f) > 10f
    SetupWaitView(
        greeting = greeting(name),
        stages = rows,
        slow = slow,
        error = if (req.busy) null else req.error,
        onRetry = if (req.busy) null else req.onRetry,
        onBack = if (req.busy) null else req.onBack,
        onDetails = { details = true },
    )
    if (details) SetupJournalDialog(onClose = { details = false })
}

/**
 * Sous le bouton d'un écran d'entrée : étape en cours pendant l'attente, ou erreur + « Réessayer » ;
 * toujours un lien discret « Détails » qui ouvre le journal de diagnostic (copiable). Dans un
 * [SetupOverlayHost], l'attente et l'échec réessayable passent en plein écran.
 */
@Composable
fun SetupStatus(busy: Boolean, error: String?, onRetry: (() -> Unit)?, modifier: Modifier = Modifier) {
    val step by SetupJournal.step.collectAsState()
    val host = LocalSetupOverlay.current
    var details by remember { mutableStateOf(false) }
    var dismissed by remember(error) { mutableStateOf(false) }
    val owner = remember { Any() }
    val overlay = host != null && !dismissed && ((busy && step != null) || (!busy && error != null && onRetry != null))
    LaunchedEffect(overlay, busy, error, step) {
        host?.set(owner, if (overlay) SetupOverlayRequest(busy, error, onRetry, onBack = { dismissed = true }) else null)
    }
    DisposableEffect(host) { onDispose { host?.set(owner, null) } }

    Column(modifier.fillMaxWidth().padding(top = 5.dp)) {
        if (busy && host == null) {
            step?.let { Text2(stringResource(R.string.diag_etape_en_cours, stringResource(it.label))) }
        } else if (!busy && error != null && onRetry != null && (host == null || dismissed)) {
            GhostButton(stringResource(R.string.diag_reessayer), Modifier.fillMaxWidth().padding(top = 8.dp), onClick = onRetry)
        }
        LinkButton(stringResource(R.string.diag_details), Modifier.fillMaxWidth(), color = TColors.Texte3) { details = true }
    }
    if (details) SetupJournalDialog(onClose = { details = false })
}

@Composable
private fun Text2(text: String) {
    androidx.compose.material3.Text(text, style = TType.Small.copy(color = TColors.Or), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
}

/** Journal de diagnostic : lecture, copie dans le presse-papiers, effacement. */
@Composable
fun SetupJournalDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    val revision by SetupJournal.revision.collectAsState()
    val text = remember(revision) { SetupJournal.text() }
    var copied by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = onClose) {
        SetupJournalView(
            text = text,
            copied = copied,
            onCopy = {
                context.getSystemService(ClipboardManager::class.java)
                    ?.setPrimaryClip(ClipData.newPlainText("Luciole diagnostic", text))
                copied = true
            },
            onClear = { SetupJournal.clear(); copied = false },
            onClose = onClose,
        )
    }
}

/** Journal de diagnostic (feuille de verre fumé) : texte technique sans contenu, copier, effacer, fermer. */
@Composable
fun SetupJournalView(text: String, copied: Boolean, onCopy: () -> Unit, onClear: () -> Unit, onClose: () -> Unit) {
    GlassCard(Modifier.fillMaxWidth(), dark = true, reflet = true, padding = 21.dp) {
        androidx.compose.material3.Text(stringResource(R.string.diag_titre), style = TType.T26)
        androidx.compose.material3.Text(stringResource(R.string.diag_explication), style = TType.T13, modifier = Modifier.padding(top = 5.dp))
        Spacer(Modifier.height(13.dp))
        Column(
            Modifier.fillMaxWidth().heightIn(max = 340.dp)
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(13.dp))
                .background(TColors.Champ)
                .border(1.dp, TColors.FiletChamp, androidx.compose.foundation.shape.RoundedCornerShape(13.dp))
                .verticalScroll(rememberScrollState())
                .padding(13.dp),
        ) {
            androidx.compose.material3.Text(
                text.ifBlank { stringResource(R.string.diag_vide) },
                style = TType.Small.copy(color = TColors.Texte2, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp),
            )
        }
        Spacer(Modifier.height(13.dp))
        JadeButton(if (copied) stringResource(R.string.diag_copie) else stringResource(R.string.diag_copier), Modifier.fillMaxWidth(), enabled = text.isNotBlank(), onClick = onCopy)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton(stringResource(R.string.diag_effacer), Modifier.weight(1f), color = TColors.Texte3, height = 48.dp, onClick = onClear)
            GhostButton(stringResource(R.string.diag_fermer), Modifier.weight(1f), height = 48.dp, onClick = onClose)
        }
    }
}
