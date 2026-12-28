package com.spiritua.tessera.ui.screens

import com.spiritua.tessera.transport.firebase.FirebaseErrors
import com.spiritua.tessera.R
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.spiritua.tessera.i18n.Tr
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
            Text(stringResource(R.string.defi_photo_reserve_aux_18), style = TType.Heading)
        }
        Spacer(Modifier.height(6.dp))
        Text(stringResource(R.string.defis_sont_photos_souvent_soi), style = TType.Body)
        Spacer(Modifier.height(10.dp))
        JadeButton(stringResource(R.string.je_declare_avoir_18_ans), Modifier.fillMaxWidth()) { container.circles.store.setAdult(true) }
    }
}

// ============================================================ Défis avec un lien

@Composable
fun ChallengesScreen(container: AppContainer, linkId: String, onBack: () -> Unit, onPlay: (String) -> Unit) {
    val engine = container.circles
    val adult by engine.store.adult.collectAsStateWithLifecycle()
    val all by engine.store.challenges.collectAsStateWithLifecycle()
    val list = all.filter { it.peer == linkId }.sortedByDescending { it.sentAt }
    val name = container.vault.contact(linkId)?.handle?.let { "@$it" } ?: stringResource(R.string.ce_lien)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pieces by remember { mutableIntStateOf(20) }
    var status by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        container.sessionLock.endExternal()
        if (uri == null) return@rememberLauncherForActivityResult
        sending = true
        status = Tr.s(R.string.preparation_photo)
        scope.launch {
            val jpeg = withContext(Dispatchers.IO) {
                runCatching { MediaPrep.readUri(context, uri, 40 shl 20).bytes }.getOrNull()?.let { raw ->
                    try { MediaPrep.compressImage(raw) } finally { raw.fill(0) }
                }
            }
            if (jpeg == null) {
                status = Tr.s(R.string.photo_illisible)
                sending = false
                return@launch
            }
            val r = engine.challenges.send(linkId, jpeg, pieces) { done, total -> status = Tr.s(R.string.chiffrement_envoi, done, total) }
            jpeg.fill(0)
            status = if (r.isSuccess) Tr.s(R.string.defi_scelle_envoye, name) else (FirebaseErrors.safe(r.exceptionOrNull(), Tr.s(R.string.envoi_impossible)))
            sending = false
        }
    }

    Backdrop {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            TopBar(stringResource(R.string.defis), stringResource(R.string.avec_photo_reconstituer, name), onBack = onBack)
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!engine.available) {
                    Text(stringResource(R.string.disponible_avec_compte_luciole_mode), style = TType.Body)
                    return@Column
                }
                if (!adult) {
                    AdultDeclaration(container)
                } else {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.nouveau_defi), style = TType.Heading)
                        Text(stringResource(R.string.photo_part_scellee_ne_verra, name), style = TType.Body)
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (n in ChallengeRules.LEVELS.keys.sorted()) {
                                val rot = ChallengeRules.LEVELS.getValue(n).third
                                Box(Modifier.clip(RoundedCornerShape(14.dp)).border(1.dp, if (pieces == n) TColors.Jade else TColors.Line, RoundedCornerShape(14.dp))) {
                                    GhostButton(if (rot) stringResource(R.string.pivot, n) else stringResource(R.string.pieces, n), color = if (pieces == n) TColors.Jade else TColors.Text2) { pieces = n }
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        JadeButton(stringResource(R.string.choisir_photo_envoyer), Modifier.fillMaxWidth(), enabled = !sending) {
                            container.sessionLock.beginExternal()
                            pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }
                        status?.let { Spacer(Modifier.height(8.dp)); Text(it, style = TType.Small.copy(color = TColors.Gold)) }
                    }
                }
                SectionTitle(stringResource(R.string.defis_cours_24_h))
                if (list.isEmpty()) Text(stringResource(R.string.aucun_defi_avec, name), style = TType.Small)
                list.forEach { c ->
                    GlassCard(Modifier.fillMaxWidth(), onClick = if (!c.fromMe && c.solvedMs == null) ({ onPlay(c.id) }) else null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TIcon(TIcons.Piece, tint = if (c.solvedMs != null) TColors.Jade else TColors.Gold)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(if (c.fromMe) stringResource(R.string.envoye_pieces, c.pieces) else stringResource(R.string.recu_pieces, c.pieces), style = TType.Label)
                                Text(
                                    when {
                                        c.fromMe && c.solvedMs != null -> stringResource(R.string.releve_reponse_verifiee, ChallengeRules.format(c.solvedMs))
                                        c.fromMe -> stringResource(R.string.attente, name)
                                        c.solvedMs != null -> stringResource(R.string.reussi, ChallengeRules.format(c.solvedMs))
                                        else -> stringResource(R.string.touche_pour_relever_defi)
                                    },
                                    style = TType.Small,
                                )
                            }
                            if (!c.fromMe && c.solvedMs == null) Pill(stringResource(R.string.relever), TColors.Jade)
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
            TopBar(stringResource(R.string.defi, from), rec?.let { pluralStringResource(R.plurals.challenge_pieces, it.pieces, it.pieces) + if (ChallengeRules.LEVELS[it.pieces]?.third == true) stringResource(R.string.challenge_rotate_hint) else "" }, onBack = onBack)
            Column(Modifier.padding(horizontal = 20.dp)) {
                if (rec == null || rec.fromMe) {
                    Text(stringResource(R.string.defi_expire_ou_introuvable), style = TType.Body)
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
                            onProgress = { k, n -> progress = Tr.s(R.string.pieces_placees, k, n) },
                            onSolved = { ms ->
                                timeMs = ms
                                phase = 3
                                scope.launch {
                                    val r = engine.challenges.solved(rec.id, ms)
                                    progress = if (r.isSuccess) Tr.s(R.string.temps_envoye_scelle, from) else Tr.s(R.string.temps_non_envoye, r.exceptionOrNull()?.message)
                                }
                            },
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    if (phase == 3) Text(stringResource(R.string.defi_reussi_se_rebrouille_dans, ChallengeRules.format(timeMs), secondsLeft), style = TType.Heading.copy(color = TColors.JadeLight))
                    else Text(stringResource(R.string.glisse_chaque_piece_sa_place), style = TType.Body)
                    Text(progress, style = TType.Small)
                } else {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TIcon(TIcons.Piece, tint = TColors.Gold, size = 30.dp)
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(if (phase == 4 || rec.solvedMs != null) stringResource(R.string.defi_termine) else stringResource(R.string.defi_scelle), style = TType.Heading)
                                Text(
                                    if (phase == 4 || rec.solvedMs != null) stringResource(R.string.photo_ete_effacee_memoire) else stringResource(R.string.photo_existe_pieces_chiffrees_jusqu),
                                    style = TType.Small,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    if (phase != 4 && rec.solvedMs == null) {
                        JadeButton(if (phase == 1) stringResource(R.string.ouverture) else stringResource(R.string.relever_defi), Modifier.fillMaxWidth(), enabled = phase == 0) {
                            withUnlock(container, activity, onOk = {
                                phase = 1
                                scope.launch {
                                    val bytes = engine.challenges.loadImage(rec.id)
                                    val bmp = bytes.getOrNull()?.let { raw ->
                                        withContext(Dispatchers.Default) {
                                            try { BitmapLoader.decodeRecue(raw, maxDim = 900) } finally { raw.fill(0) }
                                        }
                                    }
                                    if (bmp == null) {
                                        error = bytes.exceptionOrNull()?.message ?: Tr.s(R.string.photo_illisible_expiree_ou_reseau)
                                        phase = 0
                                        return@launch
                                    }
                                    val (cols, rows, rot) = ChallengeRules.LEVELS.getValue(rec.pieces)
                                    board = withContext(Dispatchers.Default) { ChallengeBoard(bmp, cols, rows, rot) }
                                    progress = Tr.s(R.string.n0_pieces_placees, rec.pieces)
                                    phase = 2
                                }
                            }, onCancel = { error = Tr.s(R.string.ouverture_annulee) })
                        }
                    } else {
                        GhostButton(stringResource(R.string.retour), Modifier.fillMaxWidth(), onClick = onBack)
                    }
                    error?.let { Spacer(Modifier.height(8.dp)); Text(it, style = TType.Small.copy(color = TColors.Gold)) }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}
