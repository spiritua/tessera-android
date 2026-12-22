package com.spiritua.tessera.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spiritua.tessera.circles.ChallengeRules
import com.spiritua.tessera.di.AppContainer
import com.spiritua.tessera.media.MediaPrep
import com.spiritua.tessera.puzzle.BitmapLoader
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.ChallengeBoard
import com.spiritua.tessera.ui.components.ChallengeBoardView
import com.spiritua.tessera.ui.components.GhostButton
import com.spiritua.tessera.ui.components.GlassCard
import com.spiritua.tessera.ui.components.JadeButton
import com.spiritua.tessera.ui.components.Pill
import com.spiritua.tessera.ui.components.SectionTitle
import com.spiritua.tessera.ui.components.TIcon
import com.spiritua.tessera.ui.components.TIcons
import com.spiritua.tessera.ui.components.TopBar
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Déclaration « 18 ans ou plus » exigée pour envoyer ou relever un défi photo. */
@Composable
fun AdultDeclaration(container: AppContainer) {
    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TIcon(TIcons.Alert, tint = TColors.Gold)
            Spacer(Modifier.width(10.dp))
            Text("Défi photo réservé aux 18 ans et plus", style = TType.Heading)
        }
        Spacer(Modifier.height(6.dp))
        Text("Les défis sont des photos, souvent de soi. Ils sont réservés aux personnes majeures. Une fausse déclaration engage ta responsabilité ; tout abus peut être signalé.", style = TType.Body)
        Spacer(Modifier.height(10.dp))
        JadeButton("Je déclare avoir 18 ans ou plus", Modifier.fillMaxWidth()) { container.circles.store.setAdult(true) }
    }
}

// ============================================================ Défis avec un lien

@Composable
fun ChallengesScreen(container: AppContainer, linkId: String, onBack: () -> Unit, onPlay: (String) -> Unit) {
    val engine = container.circles
    val adult by engine.store.adult.collectAsStateWithLifecycle()
    val all by engine.store.challenges.collectAsStateWithLifecycle()
    val list = all.filter { it.peer == linkId }.sortedByDescending { it.sentAt }
    val name = container.vault.contact(linkId)?.handle?.let { "@$it" } ?: "ce lien"
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pieces by remember { mutableIntStateOf(20) }
    var status by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        container.sessionLock.endExternal()
        if (uri == null) return@rememberLauncherForActivityResult
        sending = true
        status = "Préparation de la photo…"
        scope.launch {
            val jpeg = withContext(Dispatchers.IO) {
                runCatching { MediaPrep.readUri(context, uri, 40 shl 20).bytes }.getOrNull()?.let { raw ->
                    try { MediaPrep.compressImage(raw) } finally { raw.fill(0) }
                }
            }
            if (jpeg == null) {
                status = "Photo illisible."
                sending = false
                return@launch
            }
            val r = engine.challenges.send(linkId, jpeg, pieces) { done, total -> status = "Chiffrement et envoi… $done / $total" }
            jpeg.fill(0)
            status = if (r.isSuccess) "Défi scellé envoyé à $name." else (r.exceptionOrNull()?.message ?: "Envoi impossible.")
            sending = false
        }
    }

    Backdrop {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            TopBar("Défis", "Avec $name · photo à reconstituer", onBack = onBack)
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!engine.available) {
                    Text("Disponible avec un compte Tessera (mode serveur).", style = TType.Body)
                    return@Column
                }
                if (!adult) {
                    AdultDeclaration(container)
                } else {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Text("Nouveau défi", style = TType.Heading)
                        Text("La photo part scellée. $name ne la verra en entier qu'en ayant remis toutes les pièces en place ; son temps te revient chiffré. Tout disparaît en 24 h.", style = TType.Body)
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (n in ChallengeRules.LEVELS.keys.sorted()) {
                                val rot = ChallengeRules.LEVELS.getValue(n).third
                                Box(Modifier.clip(RoundedCornerShape(14.dp)).border(1.dp, if (pieces == n) TColors.Jade else TColors.Line, RoundedCornerShape(14.dp))) {
                                    GhostButton(if (rot) "$n · pivot" else "$n pièces", color = if (pieces == n) TColors.Jade else TColors.Text2) { pieces = n }
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        JadeButton("Choisir la photo et envoyer", Modifier.fillMaxWidth(), enabled = !sending) {
                            container.sessionLock.beginExternal()
                            pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }
                        status?.let { Spacer(Modifier.height(8.dp)); Text(it, style = TType.Small.copy(color = TColors.Gold)) }
                    }
                }
                SectionTitle("Défis en cours (24 h)")
                if (list.isEmpty()) Text("Aucun défi avec $name.", style = TType.Small)
                list.forEach { c ->
                    GlassCard(Modifier.fillMaxWidth(), onClick = if (!c.fromMe && c.solvedMs == null) ({ onPlay(c.id) }) else null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TIcon(TIcons.Piece, tint = if (c.solvedMs != null) TColors.Jade else TColors.Gold)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(if (c.fromMe) "Envoyé · ${c.pieces} pièces" else "Reçu · ${c.pieces} pièces", style = TType.Label)
                                Text(
                                    when {
                                        c.fromMe && c.solvedMs != null -> "Relevé en ${ChallengeRules.format(c.solvedMs)} · réponse vérifiée"
                                        c.fromMe -> "En attente de $name"
                                        c.solvedMs != null -> "Réussi en ${ChallengeRules.format(c.solvedMs)}"
                                        else -> "Touche pour relever le défi"
                                    },
                                    style = TType.Small,
                                )
                            }
                            if (!c.fromMe && c.solvedMs == null) Pill("Relever", TColors.Jade)
                        }
                    }
                }
            }
        }
    }
}

// ============================================================ Jouer

@Composable
fun ChallengePlayScreen(container: AppContainer, challengeId: String, onBack: () -> Unit) {
    val engine = container.circles
    val rec = remember(challengeId) { engine.store.challenge(challengeId) }
    val adult by engine.store.adult.collectAsStateWithLifecycle()
    val activity = LocalContext.current as? FragmentActivity
    val scope = rememberCoroutineScope()
    var board by remember { mutableStateOf<ChallengeBoard?>(null) }
    var phase by remember { mutableIntStateOf(0) } // 0 scellé, 1 chargement, 2 en jeu, 3 réussi, 4 rebrouillé
    var progress by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var timeMs by remember { mutableStateOf(0L) }
    var secondsLeft by remember { mutableIntStateOf(60) }

    LaunchedEffect(phase) {
        if (phase == 3) {
            secondsLeft = 60
            while (secondsLeft > 0) { delay(1000); secondsLeft-- }
            board = null
            phase = 4
        }
    }

    Backdrop {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            val from = rec?.let { container.vault.contact(it.peer)?.handle }?.let { "@$it" } ?: "?"
            TopBar("Défi de $from", rec?.let { "${it.pieces} pièces${if (ChallengeRules.LEVELS[it.pieces]?.third == true) " · touche une pièce pour la faire pivoter" else ""}" }, onBack = onBack)
            Column(Modifier.padding(horizontal = 20.dp)) {
                if (rec == null || rec.fromMe) {
                    Text("Défi expiré ou introuvable.", style = TType.Body)
                    return@Column
                }
                if (!adult) {
                    AdultDeclaration(container)
                    return@Column
                }
                val b = board
                if (b != null && (phase == 2 || phase == 3)) {
                    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(22.dp))) {
                        ChallengeBoardView(
                            b, showImage = phase == 3, modifier = Modifier.fillMaxWidth(),
                            onProgress = { k, n -> progress = "$k / $n pièces placées" },
                            onSolved = { ms ->
                                timeMs = ms
                                phase = 3
                                scope.launch {
                                    val r = engine.challenges.solved(rec.id, ms)
                                    progress = if (r.isSuccess) "Temps envoyé à $from (scellé)." else "Temps non envoyé : ${r.exceptionOrNull()?.message}"
                                }
                            },
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    if (phase == 3) Text("Défi réussi en ${ChallengeRules.format(timeMs)} · se rebrouille dans $secondsLeft s", style = TType.Heading.copy(color = TColors.JadeLight))
                    else Text("Glisse chaque pièce à sa place : elle s'aimante quand elle est proche.", style = TType.Body)
                    Text(progress, style = TType.Small)
                } else {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TIcon(TIcons.Piece, tint = TColors.Gold, size = 30.dp)
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(if (phase == 4 || rec.solvedMs != null) "Défi terminé" else "Défi scellé", style = TType.Heading)
                                Text(
                                    if (phase == 4 || rec.solvedMs != null) "La photo a été effacée de la mémoire." else "La photo n'existe qu'en pièces chiffrées jusqu'à ce que tu commences.",
                                    style = TType.Small,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    if (phase != 4 && rec.solvedMs == null) {
                        JadeButton(if (phase == 1) "Ouverture…" else "Relever le défi", Modifier.fillMaxWidth(), enabled = phase == 0) {
                            withUnlock(container, activity, onOk = {
                                phase = 1
                                scope.launch {
                                    val bytes = engine.challenges.loadImage(rec.id)
                                    val bmp = bytes.getOrNull()?.let { raw ->
                                        withContext(Dispatchers.Default) {
                                            try { BitmapLoader.decode(raw, maxDim = 900) } finally { raw.fill(0) }
                                        }
                                    }
                                    if (bmp == null) {
                                        error = bytes.exceptionOrNull()?.message ?: "Photo illisible (expirée ou réseau indisponible)."
                                        phase = 0
                                        return@launch
                                    }
                                    val (cols, rows, rot) = ChallengeRules.LEVELS.getValue(rec.pieces)
                                    board = withContext(Dispatchers.Default) { ChallengeBoard(bmp, cols, rows, rot) }
                                    progress = "0 / ${rec.pieces} pièces placées"
                                    phase = 2
                                }
                            }, onCancel = { error = "Ouverture annulée." })
                        }
                    } else {
                        GhostButton("Retour", Modifier.fillMaxWidth(), onClick = onBack)
                    }
                    error?.let { Spacer(Modifier.height(8.dp)); Text(it, style = TType.Small.copy(color = TColors.Gold)) }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}
