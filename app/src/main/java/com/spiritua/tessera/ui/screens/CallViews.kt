package com.spiritua.tessera.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spiritua.tessera.R
import com.spiritua.tessera.ui.components.AvatarNuit
import com.spiritua.tessera.ui.components.B2Icons
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.BoutonRond
import com.spiritua.tessera.ui.components.BoutonRondLibelle
import com.spiritua.tessera.ui.components.GhostButton
import com.spiritua.tessera.ui.components.MotVerification
import com.spiritua.tessera.ui.components.PuceReponse
import com.spiritua.tessera.ui.components.Rond
import com.spiritua.tessera.ui.components.Sceau
import com.spiritua.tessera.ui.components.TIcon
import com.spiritua.tessera.ui.components.Toits
import com.spiritua.tessera.ui.components.glass
import com.spiritua.tessera.ui.components.parseSvgPath
import com.spiritua.tessera.ui.theme.InterFamily
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import com.spiritua.tessera.ui.theme.motionAllowed

// =====================================================================================================
// Écrans d'appel « Nuit de Paris » (planches 09 et 10), sans état : CallOverlay (CallScreens.kt) les alimente
// à partir du moteur d'appel ; les tests de capture les rendent avec les données des maquettes.
// =====================================================================================================

/** Marge haute : au moins [min] depuis le bord de l'écran, et toujours [extra] sous la barre d'état. */
@Composable
internal fun margeHaute(min: Dp, extra: Dp): Dp {
    val st = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    return maxOf(min, st + extra)
}

@Composable
internal fun margeBasse(min: Dp, extra: Dp): Dp {
    val nb = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    return maxOf(min, nb + extra)
}

/**
 * Appel entrant (planche 09) : sceau « Appel audio chiffré », avatar entouré d'ondes lentes (10 s, coupées par
 * « Supprimer les animations »), nom, réponses rapides, puis Refuser (danger) et Répondre (lueur) sous le pouce.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IncomingCallView(
    name: String,
    handle: String?,
    video: Boolean,
    note: String?,
    replies: List<String>,
    onReply: (String) -> Unit,
    onReject: () -> Unit,
    onAccept: () -> Unit,
) {
    Backdrop(toits = Toits.Haut, proches = false, anime = false) {
        Column(
            Modifier.fillMaxSize().padding(start = 21.dp, end = 21.dp, top = margeHaute(89.dp, 34.dp), bottom = margeBasse(55.dp, 21.dp)),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Sceau(stringResource(if (video) R.string.b2_appel_video_chiffre else R.string.b2_appel_audio_chiffre))
            Spacer(Modifier.height(55.dp))
            Box(Modifier.size(144.dp), contentAlignment = Alignment.Center) {
                Ondes(Modifier.matchParentSize())
                AvatarNuit(name, size = 144.dp, halo = true)
            }
            Spacer(Modifier.height(34.dp))
            Text(name, style = TType.T42, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(5.dp))
            Text(
                if (handle != null) stringResource(R.string.b2_vous_appelle_pseudo, handle) else stringResource(R.string.b2_vous_appelle),
                style = TType.T16.copy(color = TColors.Texte2), textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.weight(1f))
            if (note != null) {
                Text(note, style = TType.T13.copy(color = TColors.Texte), textAlign = TextAlign.Center, modifier = Modifier.padding(bottom = 13.dp))
            }
            if (replies.isNotEmpty()) {
                FlowRow(
                    Modifier.fillMaxWidth().padding(bottom = 34.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    replies.forEach { r ->
                        PuceReponse(r, description = stringResource(R.string.b2_reponse_envoyer, r)) { onReply(r) }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 34.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                BoutonRondLibelle(B2Icons.Combine, stringResource(R.string.refuser), Rond.Danger, size = 72.dp, gap = 13.dp, rotation = 135f, onClick = onReject)
                BoutonRondLibelle(
                    if (video) B2Icons.Camera else B2Icons.Combine, stringResource(R.string.b2_repondre), Rond.Lueur, size = 72.dp, gap = 13.dp,
                    description = stringResource(if (video) R.string.b2_repondre_video else R.string.b2_repondre), onClick = onAccept,
                )
            }
        }
    }
}

/** Trois ondes de lueur qui s'élargissent (0,8 → 1,6, opacité 0 → 0,5 → 0) ; immobiles si les animations sont coupées. */
@Composable
private fun Ondes(modifier: Modifier) {
    val motion = motionAllowed()
    val t = if (motion) {
        rememberInfiniteTransition(label = "ondes").animateFloat(
            0f, 1f, infiniteRepeatable(tween(10_000, easing = LinearEasing)), label = "ondes",
        ).value
    } else -1f
    Canvas(modifier) {
        val r = size.minDimension / 2
        val w = 1.dp.toPx()
        if (t < 0f) {
            drawCircle(TColors.Lueur.copy(alpha = 0.5f * 0.2f), r * 1.18f, style = Stroke(w))
            return@Canvas
        }
        for (i in 0 until 3) {
            val p = (t + i * 0.33f) % 1f
            // ease-out sur l'échelle, opacité : montée jusqu'à 30 %, puis extinction
            val e = 1f - (1f - p) * (1f - p)
            val scale = 0.8f + 0.8f * e
            val a = if (p < 0.3f) p / 0.3f * 0.5f else 0.5f * (1f - (p - 0.3f) / 0.7f)
            drawCircle(TColors.Lueur.copy(alpha = 0.5f * a), r * scale, style = Stroke(w))
        }
    }
}

/**
 * Appel en cours (planche 10) : réduire, avatar, nom, durée (lueur), onde de voix, carte « Chiffré de bout en bout »
 * avec les 4 mots à lire, commandes Micro · Haut-parleur · Vidéo · Message, puis Raccrocher sous le pouce.
 * [remoteVideo] : vidéo du proche en plein écran (l'avatar et l'onde laissent la place) ; [localVideo] : aperçu.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ActiveCallView(
    name: String,
    status: String,
    live: Boolean,
    words: List<String>,
    muted: Boolean,
    speakerOn: Boolean,
    cameraOn: Boolean,
    note: String?,
    ended: Boolean,
    onReduce: (() -> Unit)?,
    onMute: () -> Unit,
    onSpeaker: () -> Unit,
    onCamera: () -> Unit,
    onMessage: (() -> Unit)?,
    onHangUp: () -> Unit,
    onClose: () -> Unit,
    remoteVideo: (@Composable BoxScope.() -> Unit)? = null,
    localVideo: (@Composable BoxScope.() -> Unit)? = null,
    localDescription: String = "",
    onLocalClick: (() -> Unit)? = null,
    watermark: String? = null,
) {
    Backdrop(toits = if (remoteVideo != null) Toits.Aucun else Toits.Haut, lune = remoteVideo == null, proches = false, anime = false) {
        if (remoteVideo != null) {
            Box(Modifier.fillMaxSize()) { remoteVideo() }
            Box(Modifier.fillMaxWidth().height(260.dp).background(Brush.verticalGradient(listOf(Color(0xD905070D), Color.Transparent))))
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(320.dp)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE605070D)))),
            )
            if (watermark != null) Filigrane(watermark)
        }
        Column(
            Modifier.fillMaxSize().padding(start = 21.dp, end = 21.dp, top = margeHaute(55.dp, 13.dp), bottom = margeBasse(55.dp, 21.dp)),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.fillMaxWidth().height(48.dp)) {
                if (onReduce != null) {
                    Box(
                        Modifier.offset(x = (-13).dp).size(48.dp).clip(RoundedCornerShape(24.dp)).clickable(onClick = onReduce)
                            .semantics { contentDescription = com.spiritua.tessera.i18n.Tr.s(R.string.b2_reduire_appel) },
                        contentAlignment = Alignment.Center,
                    ) { TIcon(B2Icons.Bas, tint = TColors.Texte, size = 22.dp, stroke = 1.7f) }
                }
            }
            if (remoteVideo == null) {
                Spacer(Modifier.height(8.dp))
                AvatarNuit(name, size = 104.dp, halo = true)
                Spacer(Modifier.height(21.dp))
                Text(name, style = TType.T33, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else {
                Text(name, style = TType.T26, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(5.dp))
            Text(
                status, maxLines = 1,
                style = TextStyle(
                    fontFamily = InterFamily, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 18.sp,
                    color = if (live) TColors.Lueur else TColors.Texte2, fontFeatureSettings = "tnum",
                ),
            )
            if (remoteVideo == null) {
                Spacer(Modifier.height(21.dp))
                OndeVoix(Modifier.size(300.dp, 55.dp))
            }
            Spacer(Modifier.height(21.dp))
            CarteMots(name, words)
            Spacer(Modifier.weight(1f))
            if (note != null) {
                Text(
                    note, style = TType.T13.copy(color = TColors.Texte), textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 13.dp),
                )
            }
            if (ended) {
                GhostButton(stringResource(R.string.fermer), Modifier.width(180.dp), onClick = onClose)
            } else {
                Row(Modifier.fillMaxWidth()) {
                    val cell = Modifier.weight(1f)
                    BoutonRondLibelle(
                        B2Icons.Micro, stringResource(R.string.b2_micro), if (muted) Rond.Ivoire else Rond.Verre, cell,
                        description = stringResource(if (muted) R.string.reactiver_micro else R.string.couper_micro), barre = muted, onClick = onMute,
                    )
                    BoutonRondLibelle(
                        B2Icons.HautParleur, stringResource(R.string.b2_haut_parleur), if (speakerOn) Rond.Ivoire else Rond.Verre, cell,
                        description = stringResource(if (speakerOn) R.string.haut_parleur_active else R.string.activer_haut_parleur), onClick = onSpeaker,
                    )
                    BoutonRondLibelle(
                        B2Icons.Camera, stringResource(R.string.b2_video), if (cameraOn) Rond.Ivoire else Rond.Verre, cell,
                        description = stringResource(if (cameraOn) R.string.couper_camera else R.string.allumer_camera), onClick = onCamera,
                    )
                    if (onMessage != null) {
                        BoutonRondLibelle(
                            B2Icons.Bulle, stringResource(R.string.b2_message), Rond.Verre, cell,
                            description = stringResource(R.string.b2_ecrire_a, name), onClick = onMessage,
                        )
                    }
                }
                Spacer(Modifier.height(34.dp))
                BoutonRond(B2Icons.Combine, stringResource(R.string.raccrocher), Rond.Danger, size = 72.dp, iconSize = 30.dp, rotation = 135f, onClick = onHangUp)
            }
        }
        if (localVideo != null) {
            Box(
                Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 110.dp, end = 21.dp)
                    .requiredSize(96.dp, 132.dp).clip(RoundedCornerShape(21.dp)).background(TColors.Nuit0)
                    .border(1.dp, TColors.Ivoire.copy(alpha = 0.35f), RoundedCornerShape(21.dp))
                    .then(if (onLocalClick != null) Modifier.clickable(onClick = onLocalClick) else Modifier)
                    .semantics { contentDescription = localDescription },
                contentAlignment = Alignment.Center,
            ) { localVideo() }
        }
    }
}

/** Carte de verre : sceau « Chiffré de bout en bout », consigne et les 4 mots (ou l'attente de la connexion chiffrée). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CarteMots(name: String, words: List<String>) {
    val desc = if (words.size == 4) stringResource(R.string.b2_mots_desc, words.joinToString(", ")) else ""
    Column(Modifier.fillMaxWidth().glass().padding(horizontal = 18.dp, vertical = 16.dp).semantics(mergeDescendants = words.size == 4) { if (desc.isNotEmpty()) contentDescription = desc }) {
        Sceau(stringResource(R.string.chiffre_bout_bout))
        Spacer(Modifier.height(13.dp))
        if (words.size == 4) {
            Text(stringResource(R.string.b2_lisez_mots, name.trim().substringBefore(' ')), style = TType.T13)
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                words.forEach { MotVerification(it) }
            }
        } else {
            Text(stringResource(R.string.b2_mots_attente), style = TType.T13)
        }
    }
}

/** Onde de voix (tracé de la maquette, dégradé de lueur) et point de lumière au centre. */
@Composable
private fun OndeVoix(modifier: Modifier) {
    val path = remember {
        parseSvgPath("M0 28C20 28 30 18 45 20s20 18 35 16s18 -22 33 -24s22 26 37 26s20 -30 37 -28s18 22 33 22s20 -10 35 -10s25 4 45 4")
    }
    Canvas(modifier) {
        val k = size.width / 300f
        scale(k, k, pivot = Offset.Zero) {
            drawPath(
                path,
                Brush.horizontalGradient(listOf(TColors.Lueur.copy(alpha = 0f), TColors.Halo, TColors.Lueur.copy(alpha = 0f)), 0f, 300f),
                style = Stroke(width = 1.8f, cap = StrokeCap.Round),
            )
            drawCircle(TColors.Lueur.copy(alpha = 0.25f), 10f, Offset(150f, 36f))
            drawCircle(TColors.Coeur, 3f, Offset(150f, 36f))
        }
    }
}

/** Filigrane anti-photo (pseudo et heure) sur la vidéo. */
@Composable
private fun BoxScope.Filigrane(label: String) {
    Column(
        Modifier.matchParentSize().rotate(-28f),
        verticalArrangement = Arrangement.SpaceAround,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        repeat(6) {
            Text(
                "$label · $label · $label", maxLines = 1, softWrap = false,
                style = TType.T13.copy(color = Color.White.copy(alpha = 0.10f), fontWeight = FontWeight.SemiBold),
            )
        }
    }
}

/** Appel réduit : capsule de verre en haut (nom, durée), Raccrocher, et un toucher pour revenir à l'appel. */
@Composable
fun ReducedCallPill(name: String, status: String, live: Boolean, onExpand: () -> Unit, onHangUp: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 13.dp, vertical = 8.dp)) {
        Row(
            Modifier.fillMaxWidth().glass(34.dp).clickable(onClick = onExpand)
                .semantics { contentDescription = com.spiritua.tessera.i18n.Tr.s(R.string.b2_revenir_appel) }
                .padding(start = 8.dp, end = 5.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(13.dp),
        ) {
            AvatarNuit(name, size = 34.dp)
            Column(Modifier.weight(1f)) {
                Text(name, style = TType.T15, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    status, maxLines = 1,
                    style = TType.T13.copy(color = if (live) TColors.Lueur else TColors.Texte2, fontFeatureSettings = "tnum"),
                )
            }
            BoutonRond(B2Icons.Combine, stringResource(R.string.raccrocher), Rond.Danger, size = 48.dp, iconSize = 22.dp, rotation = 135f, onClick = onHangUp)
        }
    }
}
