package com.spiritua.tessera.ui.guide

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spiritua.tessera.R
import com.spiritua.tessera.ui.components.GhostButton
import com.spiritua.tessera.ui.components.LueurButton
import com.spiritua.tessera.ui.components.RoundIconButton
import com.spiritua.tessera.ui.components.TIcon
import com.spiritua.tessera.ui.components.TIcons
import com.spiritua.tessera.ui.theme.InterFamily
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import com.spiritua.tessera.ui.theme.motionAllowed

// =====================================================================================================
// Lecteur « vidéo » d'un tutoriel : lecture, pause, barre de progression, ±10 s, vitesse ×1 ou ×1,5,
// sous-titres toujours présents. « Supprimer les animations » : diapositives fixes avec Précédent / Suivant.
// =====================================================================================================

/** État de lecture (temps en ms, vitesse). Hissé hors du lecteur pour les captures et la vidéo de démonstration. */
class LecturePlayer(val tuto: Tutoriel, debut: Float = 0f, lecture: Boolean = true) {
    val ligne = LigneDeTemps(tuto)
    var position by mutableFloatStateOf(debut)
    var lecture by mutableStateOf(lecture)
    var vitesse by mutableFloatStateOf(1f)
    /** Diapositive affichée (mode sans animation). */
    var diapo by mutableStateOf(0)
    val fini: Boolean get() = position >= ligne.duree

    fun chercher(ms: Float) { position = ms.coerceIn(0f, ligne.duree.toFloat()) }
    fun basculer() {
        if (fini) { position = 0f; lecture = true } else lecture = !lecture
    }
}

private const val FONDU_ECRAN_MS = 360f
private const val FONDU_LUMIERE_MS = 380f

/**
 * Le téléphone miniature à l'instant [ms] du tutoriel : écran (fondu si l'écran change), lumière et doigt.
 * [fixe] : image fixe de fin d'étape (diapositives, vignettes).
 */
@Composable
fun SceneAt(ligne: LigneDeTemps, ms: Float, width: androidx.compose.ui.unit.Dp, fixe: Boolean = false, modifier: Modifier = Modifier) {
    val rep = ligne.at(ms)
    val etape = rep.etape
    val local = if (fixe) StepTime(momentFixe(etape), etape.dureeMs.toFloat()) else StepTime(ms - rep.debut, etape.dureeMs.toFloat())
    val prev = ligne.reperes.getOrNull(rep.index - 1)
    val next = ligne.reperes.getOrNull(rep.index + 1)
    val fondu = !fixe && prev != null && prev.etape.ecran.key != etape.ecran.key && local.ms < FONDU_ECRAN_MS
    val x = if (fondu) StepTime.ease(local.ms / FONDU_ECRAN_MS) else 1f
    MiniPhone(width, modifier, skyTimeMs = 4_200L + ms.toLong()) {
        Box(Modifier.fillMaxSize()) {
            if (fondu && prev != null) {
                key(prev.etape.ecran.key) {
                    Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - x }) { prev.etape.ecran.draw(StepTime.end(prev.etape.dureeMs.toFloat())) }
                }
            }
            key(etape.ecran.key) {
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = x }) { etape.ecran.draw(local) }
            }
            // Lumière : fondu d'entrée si la zone change, de sortie si la suivante diffère.
            val zone = etape.lumiere
            val inA = if (fixe || prev?.etape?.lumiere == zone) 1f else (local.ms / FONDU_LUMIERE_MS).coerceIn(0f, 1f)
            val outA = if (fixe || next == null || next.etape.lumiere == zone) 1f else ((local.duration - local.ms) / 260f).coerceIn(0f, 1f)
            val doigt = doigtA(etape.geste, prev?.etape?.geste?.fin, local)
            CoucheGuide(zone, inA * outA, doigt)
        }
    }
}

/**
 * Instant montré par l'image fixe d'une étape (diapositives, relevés) : juste avant le geste, doigt posé sur
 * sa cible (on voit ce qu'il faut toucher) ; fin de l'étape s'il n'y a pas de geste ponctuel.
 */
fun momentFixe(e: Etape): Float = when (val g = e.geste) {
    is Geste.Toucher -> g.atMs - 40f
    is Geste.Taper -> g.fromMs + (g.points.size - 1) * g.everyMs + g.everyMs * 0.3f
    is Geste.Glisser -> g.toMs
    is Geste.Pincer -> g.toMs
    else -> e.dureeMs.toFloat()
}

/** Format « 0:12 ». */
fun minSec(ms: Int): String {
    val s = (ms + 500) / 1000
    return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
}

/**
 * Écran du lecteur. [lecture] : état (hissé) ; [suite] : titre du tutoriel suivant du parcours (bouton « Ensuite ») ;
 * [onFini] appelé une fois quand la lecture atteint la fin (marque « vu »).
 */
@Composable
fun GuidePlayer(
    lecture: LecturePlayer,
    onClose: () -> Unit,
    onSuite: (() -> Unit)?,
    suiteTitre: String?,
    onFini: () -> Unit,
    horloge: Boolean = true,
    mouvement: Boolean = motionAllowed(),
) {
    val tuto = lecture.tuto
    val ligne = lecture.ligne
    val n = tuto.etapes.size

    if (horloge && mouvement) {
        LaunchedEffect(lecture.lecture, lecture.vitesse) {
            if (!lecture.lecture) return@LaunchedEffect
            var last = withFrameNanos { it }
            while (lecture.lecture) {
                withFrameNanos { now ->
                    val dt = (now - last) / 1_000_000f * lecture.vitesse
                    last = now
                    val p = (lecture.position + dt).coerceAtMost(ligne.duree.toFloat())
                    lecture.position = p
                    if (p >= ligne.duree) lecture.lecture = false
                }
            }
        }
    }
    val finAtteinte = if (mouvement) lecture.fini else lecture.diapo >= n - 1
    LaunchedEffect(finAtteinte) { if (finAtteinte) onFini() }

    Box(Modifier.fillMaxSize().background(TColors.Nuit0)) {
        // Fond : l'illustration du tutoriel, floutée et assombrie.
        Image(
            painterResource(tuto.couverture), contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
                .then(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Modifier.blur(28.dp) else Modifier)
                .graphicsLayer { alpha = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 0.55f else 0.22f },
        )
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0xCC05070D), 0.45f to Color(0x9905070D), 1f to Color(0xF205070D))))

        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            // En-tête : fermer, titre, étape.
            val repere = if (mouvement) ligne.at(lecture.position) else ligne.reperes[lecture.diapo.coerceIn(0, n - 1)]
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 21.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundIconButton(TIcons.Close, stringResource(R.string.guide_fermer), tint = TColors.Texte2, onClick = onClose)
                Column(Modifier.weight(1f).padding(start = 5.dp)) {
                    Text(stringResource(tuto.titre), style = TType.T26.copy(fontSize = 22.sp, lineHeight = 26.sp), maxLines = 2)
                    Text(stringResource(R.string.guide_etape, repere.index + 1, n), style = TType.T11)
                }
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                val w = minOf(maxWidth * 0.8f, (maxHeight - 8.dp) * (PHONE_W / PHONE_H))
                val texte = stringResource(repere.etape.texte)
                val desc = stringResource(R.string.guide_demo_desc, repere.index + 1, n, texte)
                Box(Modifier.clearAndSetSemantics { contentDescription = desc }) {
                    if (mouvement) SceneAt(ligne, lecture.position, w)
                    else SceneAt(ligne, ligne.debutEtape(lecture.diapo).toFloat(), w, fixe = true)
                }
            }
            // Sous-titre (toujours présent), annoncé par TalkBack à chaque étape.
            val sousTitre = stringResource(repere.etape.texte)
            Box(Modifier.fillMaxWidth().height(96.dp).padding(horizontal = 21.dp, vertical = 5.dp), contentAlignment = Alignment.Center) {
                val apparition = if (mouvement) ((lecture.position - repere.debut) / 280f).coerceIn(0f, 1f) else 1f
                Text(
                    sousTitre,
                    style = TType.T16.copy(color = TColors.Ivoire, fontSize = 17.sp, lineHeight = 24.sp),
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .graphicsLayer { alpha = 0.35f + 0.65f * apparition; translationY = (1f - apparition) * 6.dp.toPx() }
                        .clip(RoundedCornerShape(13.dp)).background(Color(0x99060912)).padding(horizontal = 16.dp, vertical = 10.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            if (mouvement) {
                Commandes(lecture)
                if (lecture.fini) FinDeLecture(lecture, onSuite, suiteTitre, onClose)
            } else {
                Diapos(lecture, n, onSuite, suiteTitre, onClose)
            }
            Spacer(Modifier.height(13.dp))
        }
    }
}

/** Barre de progression (repères d'étapes), temps, ±10 s, lecture/pause, vitesse. */
@Composable
private fun Commandes(lecture: LecturePlayer) {
    val ligne = lecture.ligne
    val duree = ligne.duree.toFloat()
    val pos = lecture.position
    val desc = stringResource(R.string.guide_progression_desc, minSec(pos.toInt()), minSec(ligne.duree))
    Column(Modifier.fillMaxWidth().padding(horizontal = 21.dp)) {
        Box(
            Modifier.fillMaxWidth().height(34.dp)
                .semantics { contentDescription = desc }
                .pointerInput(ligne) {
                    detectTapGestures { o -> lecture.chercher(o.x / size.width * duree) }
                }
                .pointerInput(ligne) {
                    detectHorizontalDragGestures { change, _ -> lecture.chercher(change.position.x / size.width * duree) }
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxWidth().height(14.dp)) {
                val y = size.height / 2
                val w = 3.dp.toPx()
                drawLine(TColors.Zinc2.copy(alpha = 0.22f), Offset(0f, y), Offset(size.width, y), w, StrokeCap.Round)
                val x = size.width * (pos / duree).coerceIn(0f, 1f)
                drawLine(TColors.Lueur, Offset(0f, y), Offset(x, y), w, StrokeCap.Round)
                // Repères d'étapes : petits points d'or.
                ligne.reperes.drop(1).forEach { r ->
                    val rx = size.width * r.debut / duree
                    drawCircle(if (rx <= x) TColors.Encre.copy(alpha = 0.6f) else TColors.Or.copy(alpha = 0.55f), 2.dp.toPx(), Offset(rx, y))
                }
                drawCircle(TColors.Halo.copy(alpha = 0.35f), 9.dp.toPx(), Offset(x, y))
                drawCircle(TColors.Coeur, 5.dp.toPx(), Offset(x, y))
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("${minSec(pos.toInt())} / ${minSec(ligne.duree)}", style = TType.Meta, modifier = Modifier.weight(1f))
            Saut(avant = false) { lecture.chercher(pos - 10_000f) }
            val playDesc = stringResource(if (lecture.lecture) R.string.guide_pause else R.string.guide_lecture)
            Box(
                Modifier.padding(horizontal = 8.dp).size(60.dp).clip(CircleShape)
                    .background(Brush.verticalGradient(listOf(TColors.LueurClaire, TColors.Lueur, TColors.LueurSombre)))
                    .clickable(role = Role.Button, onClick = { lecture.basculer() })
                    .semantics { contentDescription = playDesc },
                contentAlignment = Alignment.Center,
            ) {
                TIcon(if (lecture.lecture) TIcons.Pause else TIcons.Play, tint = TColors.Encre, size = 24.dp, filled = true)
            }
            Saut(avant = true) { lecture.chercher(pos + 10_000f) }
            val v = stringResource(if (lecture.vitesse > 1f) R.string.guide_vitesse_15 else R.string.guide_vitesse_1)
            val vDesc = stringResource(R.string.guide_vitesse_desc, v)
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                Box(
                    Modifier.size(56.dp, 48.dp).clip(RoundedCornerShape(24.dp))
                        .clickable(role = Role.Button) { lecture.vitesse = if (lecture.vitesse > 1f) 1f else 1.5f }
                        .semantics { contentDescription = vDesc; stateDescription = v },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        v,
                        style = TType.T13.copy(color = if (lecture.vitesse > 1f) TColors.Lueur else TColors.Texte2, fontWeight = FontWeight.SemiBold),
                        modifier = Modifier.border(1.dp, TColors.FiletChamp, RoundedCornerShape(13.dp)).padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }
        }
    }
}

/** Bouton ±10 s : flèche circulaire et « 10 ». */
@Composable
private fun Saut(avant: Boolean, onClick: () -> Unit) {
    val desc = stringResource(if (avant) R.string.guide_avancer else R.string.guide_reculer)
    Box(
        Modifier.size(56.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = desc },
        contentAlignment = Alignment.Center,
    ) {
        TIcon(TIcons.Undo, tint = TColors.Texte2, size = 30.dp, stroke = 1.5f, modifier = Modifier.graphicsLayer { if (avant) scaleX = -1f })
        Text("10", style = TType.Meta.copy(fontSize = 10.sp, color = TColors.Texte2, fontFamily = InterFamily), modifier = Modifier.padding(top = 17.dp))
    }
}

/** Fin de lecture : Revoir, Ensuite (parcours) ou Terminer. */
@Composable
private fun FinDeLecture(lecture: LecturePlayer, onSuite: (() -> Unit)?, suiteTitre: String?, onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 21.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(13.dp)) {
        GhostButton(stringResource(R.string.guide_revoir), Modifier.weight(1f)) { lecture.chercher(0f); lecture.lecture = true }
        if (onSuite != null && suiteTitre != null) LueurButton(stringResource(R.string.guide_suivant), Modifier.weight(1f), onClick = onSuite)
        else LueurButton(stringResource(R.string.guide_terminer), Modifier.weight(1f), onClick = onClose)
    }
    if (onSuite != null && suiteTitre != null) {
        Text(stringResource(R.string.guide_ensuite, suiteTitre), style = TType.T13, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 21.dp))
    }
}

/** Mode « Supprimer les animations » : une image fixe par étape, Précédent / Suivant. */
@Composable
private fun Diapos(lecture: LecturePlayer, n: Int, onSuite: (() -> Unit)?, suiteTitre: String?, onClose: () -> Unit) {
    Text(stringResource(R.string.guide_diapos), style = TType.Aide, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 21.dp))
    Spacer(Modifier.height(8.dp))
    Row(Modifier.fillMaxWidth().padding(horizontal = 21.dp), horizontalArrangement = Arrangement.spacedBy(13.dp)) {
        GhostButton(stringResource(R.string.guide_precedent), Modifier.weight(1f)) { lecture.diapo = (lecture.diapo - 1).coerceAtLeast(0) }
        val last = lecture.diapo >= n - 1
        when {
            !last -> LueurButton(stringResource(R.string.guide_suivant), Modifier.weight(1f)) { lecture.diapo = lecture.diapo + 1 }
            onSuite != null && suiteTitre != null -> LueurButton(stringResource(R.string.guide_suivant), Modifier.weight(1f), onClick = onSuite)
            else -> LueurButton(stringResource(R.string.guide_terminer), Modifier.weight(1f), onClick = onClose)
        }
    }
    if (lecture.diapo >= n - 1 && onSuite != null && suiteTitre != null) {
        Text(stringResource(R.string.guide_ensuite, suiteTitre), style = TType.T13, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 21.dp, vertical = 5.dp))
    }
}

/** Lecture marquée « vue » (préférences locales). */
@Composable
fun rememberMarquerVu(id: String): () -> Unit {
    val context = LocalContext.current
    return remember(id) { { GuidePrefs.marquerVu(context, id) } }
}

