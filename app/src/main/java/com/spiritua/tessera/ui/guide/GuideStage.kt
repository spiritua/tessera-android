package com.spiritua.tessera.ui.guide

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.spiritua.tessera.ui.components.LocalNavBarShown
import com.spiritua.tessera.ui.components.LocalSkyMoment
import com.spiritua.tessera.ui.components.SkyMoment
import com.spiritua.tessera.ui.theme.LocalMotion
import com.spiritua.tessera.ui.theme.TColors
import kotlin.math.roundToInt
import kotlin.math.sin

// =====================================================================================================
// Scène du lecteur : le téléphone miniature (vrais composants rendus à 412 × 915 dp puis réduits), la zone mise
// en lumière et le doigt fantôme (une petite luciole). Tout se calcule à partir du temps : aucun état caché.
// =====================================================================================================

/** Ciel figé des démonstrations : 23 h, lune croissante, graine fixe (les lucioles lointaines suivent [timeMs]). */
val CielGuide = SkyMoment(hour = 23f, dayOfYear = 357, moonAge = 4.5f, seed = 42L, timeMs = 4_200L)

/**
 * Conversion des rectangles « boundsInRoot » (repère de la fenêtre, réduction comprise) vers le repère du
 * téléphone miniature (px non réduits). Utile aux vues qui placent une couche d'après la position d'une bulle.
 */
class ReperePhone {
    var coords: LayoutCoordinates? = null
    fun versPhone(r: Rect): Rect {
        val c = coords ?: return r
        if (!c.isAttached) return r
        val root = c.findRootCoordinates()
        val tl = c.localPositionOf(root, r.topLeft)
        val br = c.localPositionOf(root, r.bottomRight)
        return Rect(tl, br)
    }
}

val LocalReperePhone = compositionLocalOf { ReperePhone() }

/**
 * Téléphone miniature de largeur [width] : contenu mesuré à 412 × 915 dp, réduit d'un bloc (une couche),
 * coins arrondis, filet de verre, petite caméra. Aucune interaction ni lecture TalkBack à l'intérieur : la
 * description de l'étape est portée par le lecteur.
 */
@Composable
fun MiniPhone(
    width: Dp,
    modifier: Modifier = Modifier,
    skyTimeMs: Long = 4_200L,
    navBar: Boolean = false,
    content: @Composable () -> Unit,
) {
    val scale = width.value / PHONE_W
    val height = (PHONE_H * scale).dp
    val repere = remember { ReperePhone() }
    val shape = RoundedCornerShape((34f * scale + 6f).dp)
    Box(
        modifier
            .size(width, height)
            .shadow(21.dp, shape, clip = false, ambientColor = Color.Black.copy(alpha = 0.6f), spotColor = Color.Black.copy(alpha = 0.6f))
            .clip(shape)
            .background(TColors.Nuit0)
            .border(1.dp, Color(0x2ED6E0F0), shape),
    ) {
        Box(
            Modifier.layout { measurable, _ ->
                val w = (PHONE_W.dp.toPx()).roundToInt()
                val h = (PHONE_H.dp.toPx()).roundToInt()
                val placeable = measurable.measure(Constraints.fixed(w, h))
                layout((w * scale).roundToInt(), (h * scale).roundToInt()) {
                    placeable.placeWithLayer(0, 0) {
                        scaleX = scale
                        scaleY = scale
                        transformOrigin = TransformOrigin(0f, 0f)
                    }
                }
            },
        ) {
            Box(
                Modifier.fillMaxSize()
                    .consumeWindowInsets(WindowInsets.safeDrawing)
                    .onGloballyPositioned { repere.coords = it },
            ) {
                CompositionLocalProvider(
                    LocalMotion provides false,
                    LocalSkyMoment provides CielGuide.copy(timeMs = skyTimeMs),
                    LocalNavBarShown provides navBar,
                    LocalReperePhone provides repere,
                ) { content() }
            }
        }
        // Caméra du téléphone (repère discret, hors contenu).
        Canvas(Modifier.size(width, (14f * scale + 8f).dp)) {
            drawCircle(Color(0xFF02030A), radius = (4f * scale + 1.5f).dp.toPx(), center = Offset(size.width / 2, size.height / 2 + 2.dp.toPx()))
        }
    }
}

// ------------------------------------------------------------------------------------------------- Lumière

/**
 * Zone mise en lumière : le reste de l'écran est voilé, la zone reçoit un filet de lueur et un halo.
 * [alpha] 0..1 (fondu d'entrée et de sortie).
 */
fun DrawScope.miseEnLumiere(zone: Rect, alpha: Float) {
    if (alpha <= 0.01f) return
    val k = density
    val r = Rect(zone.left * k, zone.top * k, zone.right * k, zone.bottom * k).inflate(6f * k)
    val radius = CornerRadius(18f * k)
    val voile = Path().apply {
        fillType = PathFillType.EvenOdd
        addRect(Rect(Offset.Zero, size))
        addRoundRect(RoundRect(r.left, r.top, r.right, r.bottom, radius.x, radius.y))
    }
    drawPath(voile, Color(0xFF03050A).copy(alpha = 0.58f * alpha))
    // Halo doux autour de la zone, puis filet de lueur.
    for (i in 1..3) {
        val g = r.inflate(i * 4f * k)
        drawRoundRect(TColors.Halo.copy(alpha = 0.06f * alpha / i), g.topLeft, g.size, CornerRadius(radius.x + i * 4f * k), style = Stroke(5f * k))
    }
    drawRoundRect(TColors.Lueur.copy(alpha = 0.85f * alpha), r.topLeft, r.size, radius, style = Stroke(2f * k))
}

// ------------------------------------------------------------------------------------------------- Doigt fantôme

/** État du doigt à un instant : position (dp, repère téléphone), visibilité, appui (0..1), onde de touche. */
class Doigt(val pos: Offset, val alpha: Float, val appui: Float, val onde: Float, val revelation: Boolean, val second: Offset? = null)

private const val ARRIVEE_MS = 650f
private const val ONDE_MS = 420f
private val REPOS = Offset(330f, 980f) // hors écran, en bas à droite : le doigt « entre » dans l'écran

/** Position du doigt pour [geste] au temps local [t], en partant de [depart] (fin de l'étape précédente). */
fun doigtA(geste: Geste, depart: Offset?, t: StepTime): Doigt {
    val ms = t.ms
    fun aller(from: Offset, to: Offset, finMs: Float): Offset {
        val x = StepTime.ease((ms / finMs.coerceAtLeast(1f)).coerceIn(0f, 1f))
        return from + (to - from) * x
    }
    fun ondeA(touche: Float): Float = if (ms >= touche && ms < touche + ONDE_MS) (ms - touche) / ONDE_MS else 0f
    fun appuiA(touche: Float): Float {
        val d = ms - touche
        return when {
            d < -120f || d > 260f -> 0f
            d < 0f -> (d + 120f) / 120f
            else -> 1f - d / 260f
        }
    }
    val entree = if (depart == null) (ms / 300f).coerceIn(0f, 1f) else 1f
    val from = depart ?: REPOS
    return when (geste) {
        Geste.Aucun -> {
            val p = depart ?: return Doigt(REPOS, 0f, 0f, 0f, false)
            Doigt(p, 1f - (ms / 350f).coerceIn(0f, 1f), 0f, 0f, false)
        }
        is Geste.Montrer -> {
            val respire = 0.85f + 0.15f * sin(ms / 400f)
            Doigt(aller(from, geste.at, ARRIVEE_MS + 250f), entree * respire, 0f, 0f, false)
        }
        is Geste.Toucher -> {
            val arrivee = (geste.atMs - 200f).coerceAtLeast(200f)
            Doigt(aller(from, geste.at, arrivee), entree, appuiA(geste.atMs), ondeA(geste.atMs), false)
        }
        is Geste.Taper -> {
            val pts = geste.points
            if (pts.isEmpty()) return Doigt(from, 0f, 0f, 0f, false)
            if (ms < geste.fromMs) {
                Doigt(aller(from, pts[0], (geste.fromMs - 150f).coerceAtLeast(150f)), entree, appuiA(geste.fromMs), 0f, false)
            } else {
                val i = ((ms - geste.fromMs) / geste.everyMs).toInt().coerceAtMost(pts.lastIndex)
                val tI = geste.fromMs + i * geste.everyMs
                val next = pts.getOrNull(i + 1)
                val pos = if (next != null && ms > tI + geste.everyMs * 0.45f) {
                    val x = StepTime.ease(((ms - tI - geste.everyMs * 0.45f) / (geste.everyMs * 0.5f)).coerceIn(0f, 1f))
                    pts[i] + (next - pts[i]) * x
                } else pts[i]
                Doigt(pos, 1f, appuiA(tI), ondeA(tI), false)
            }
        }
        is Geste.Pincer -> {
            if (ms < geste.fromMs - 200f) {
                Doigt(aller(from, geste.centre, (geste.fromMs - 350f).coerceAtLeast(150f)), entree, 0f, 0f, false)
            } else {
                // Deux doigts de part et d'autre du centre, en diagonale (pouce en bas à gauche, index en haut à droite).
                val e = geste.ecart(t) / 2f
                val d = Offset(e * 0.6f, -e * 0.8f)
                val leve = if (ms > geste.toMs + 300f) (1f - (ms - geste.toMs - 300f) / 250f).coerceIn(0f, 1f) else 1f
                Doigt(geste.centre + d, leve, 1f, 0f, true, second = geste.centre - d)
            }
        }
        is Geste.Glisser -> {
            when {
                ms < geste.fromMs -> Doigt(aller(from, geste.from, (geste.fromMs - 150f).coerceAtLeast(150f)), entree, 0f, 0f, false)
                ms <= geste.toMs -> {
                    val x = StepTime.ease(((ms - geste.fromMs) / (geste.toMs - geste.fromMs)).coerceIn(0f, 1f))
                    Doigt(geste.from + (geste.to - geste.from) * x, 1f, 1f, 0f, true)
                }
                else -> Doigt(geste.to, 1f, (1f - (ms - geste.toMs) / 200f).coerceIn(0f, 1f), 0f, false)
            }
        }
    }
}

/** Dessine la luciole-doigt : halo, corps de lueur, cœur chaud ; onde de touche ; disque plus large si appui. */
fun DrawScope.dessinerDoigt(d: Doigt) {
    if (d.alpha <= 0.01f) return
    val k = density
    val c = Offset(d.pos.x * k, d.pos.y * k)
    val a = d.alpha
    if (d.onde > 0f) {
        val r = (14f + 46f * d.onde) * k
        drawCircle(TColors.Halo.copy(alpha = 0.55f * (1f - d.onde) * a), r, c, style = Stroke(2.5f * k))
        drawCircle(TColors.Lueur.copy(alpha = 0.18f * (1f - d.onde) * a), r * 0.9f, c)
    }
    // Halo large (plus présent à l'appui, comme une pulpe de doigt lumineuse).
    val halo = (34f + 8f * d.appui) * k
    drawCircle(
        Brush.radialGradient(
            0f to TColors.Halo.copy(alpha = (0.42f + 0.2f * d.appui) * a),
            0.45f to TColors.HaloVert.copy(alpha = 0.16f * a),
            1f to Color.Transparent,
            center = c, radius = halo,
        ),
        halo, c,
    )
    // Disque de verre de la pulpe pendant l'appui.
    if (d.appui > 0f) drawCircle(TColors.Ivoire.copy(alpha = 0.10f * d.appui * a), 22f * k, c)
    drawCircle(TColors.Lueur.copy(alpha = 0.95f * a), (7.5f - 1.5f * d.appui) * k, c)
    drawCircle(TColors.Coeur.copy(alpha = a), 3.2f * k, c)
    d.second?.let { dessinerDoigt(Doigt(it, d.alpha, d.appui, 0f, d.revelation)) }
}

/** Couche du doigt et de la lumière, dessinée dans le repère du téléphone (au-dessus de l'écran). */
@Composable
fun CoucheGuide(lumiere: Rect?, lumiereAlpha: Float, doigt: Doigt?, modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxSize()) {
        if (lumiere != null) miseEnLumiere(lumiere, lumiereAlpha)
        if (doigt != null) dessinerDoigt(doigt)
    }
}

/** Taille d'écran du repère, en dp (utile aux scènes qui dessinent elles-mêmes). */
val TaillePhone = Size(PHONE_W, PHONE_H)

/** Petit état mutable mémorisé (bornes de bulles, etc.) partagé entre une vue et sa couche. */
class Boite<T>(initial: T) { var v by mutableStateOf(initial) }
