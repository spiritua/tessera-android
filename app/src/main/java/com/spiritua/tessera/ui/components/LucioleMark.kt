package com.spiritua.tessera.ui.components

import android.graphics.BlurMaskFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.core.graphics.PathParser
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Marque Luciole : une luciole dont la traînée lumineuse dessine, d'un seul trait, une bulle de conversation
 * puis un combiné de téléphone (docs/MARQUE.md).
 *
 * Repère commun à toute la marque : le viewport 108 × 108 de l'icône adaptative (mêmes coordonnées que
 * res/drawable/ic_launcher_foreground.xml et que l'icône du splash Android 12+). Ce fichier est la transcription
 * exacte du moteur de référence (canvas HTML) qui a servi aux aperçus : mêmes constantes, même minutage.
 */
object LucioleMark {
    // ===== généré par la chaîne de marque (docs/marque/gen.py) : ne pas modifier à la main =====
    const val PATH = "M31.447,74.288 C33.752,72.624 34.648,66.926 34.648,60.844 L34.648,45.480 C34.648,38.055 40.667,32.036 48.092,32.036 L68.578,32.036 C76.003,32.036 82.022,38.055 82.022,45.480 L82.022,55.723 C82.022,63.148 76.003,69.167 68.578,69.167 L50.013,69.167 C41.690,69.167 44.022,57.180 49.002,52.201 L50.686,50.517 C51.523,49.679 52.880,49.679 53.717,50.517 L55.906,52.706 C56.526,53.326 56.247,53.910 57.253,53.604 C59.835,52.818 65.673,46.980 66.459,44.398 C66.765,43.391 66.181,43.671 65.561,43.051 L63.372,40.862 C62.535,40.025 62.535,38.668 63.372,37.831 L65.056,36.147 C65.893,35.310 67.250,35.310 68.087,36.147 L72.690,40.749 C73.527,41.587 73.366,42.669 73.010,43.797 C71.663,48.064 60.919,58.807 56.653,60.154 C55.524,60.511 54.442,60.672 53.605,59.835 L49.002,55.232 C48.165,54.395 48.165,53.038 49.002,52.201"
    /** Épaisseur du trait (unités du viewport 108). */
    const val STROKE = 2.561f
    /** Longueur du corps de la luciole. */
    const val FLY = 13.444f
    /** Tangente au bout du trait (radians) et écart de la luciole au repos (envol). */
    const val END_ANGLE = -0.7853982f
    const val LIFT = 1.0122910f
    /** Fractions de longueur : début et fin de l'enroulement (passage du jade au vert luciole). */
    const val W0 = 0.57350f
    const val W1 = 0.65971f
    // ===== fin du bloc généré =====

    const val FADE_LEN = 0.35f
    const val FADE_MIN = 0.35f
    const val GHOST = 0.10f
    const val HOT_SPAN = 0.22f
    const val N_FADE = 32
    const val N_GLOW_FADE = 8
    const val N_HOT = 14
    const val OVERLAP = 0.0025f

    val BG = intArrayOf(10, 12, 11)
    val JADE = intArrayOf(46, 211, 160)
    val WARM = intArrayOf(210, 242, 122)
    val JADE_DARK = intArrayOf(17, 137, 106)
    val HOT = intArrayOf(252, 255, 222)
}

internal fun clamp01(x: Float) = x.coerceIn(0f, 1f)
internal fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
internal fun smooth(x: Float): Float { val c = clamp01(x); return c * c * (3 - 2 * c) }
internal fun easeOutCubic(x: Float) = 1f - (1f - clamp01(x)).pow(3)
internal fun easeInOutCubic(x: Float): Float {
    val c = clamp01(x)
    return if (c < 0.5f) 4f * c * c * c else 1f - (-2f * c + 2f).pow(3) / 2f
}

private fun argb(a: Float, rgb: IntArray): Int =
    ((clamp01(a) * 255f).roundToInt() shl 24) or (rgb[0] shl 16) or (rgb[1] shl 8) or rgb[2]

/**
 * Rendu de la marque pour un carré de [sidePx] pixels (viewport 108). Objets graphiques alloués une fois :
 * à garder dans un remember(sidePx).
 */
class LucioleRenderer(sidePx: Float) {
    /** Pixels par unité du viewport. */
    val unit = sidePx / 108f
    private val path: Path = PathParser.createPathFromPathData(LucioleMark.PATH).apply {
        transform(Matrix().apply { setScale(unit, unit) })
    }
    private val measure = PathMeasure(path, false)
    val length = measure.length
    private val seg = Path()
    private val pos = FloatArray(2)
    private val tan = FloatArray(2)
    private val strokePx = LucioleMark.STROKE * unit
    val flyPx = LucioleMark.FLY * unit

    // BlurMaskFilter n'est accéléré par le GPU qu'à partir d'Android 9 : avant, halo en traits larges transparents.
    private val blurOk = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
    private fun blurPaint(sigmaPx: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND
        if (blurOk) maskFilter = BlurMaskFilter(max(0.5f, (sigmaPx - 0.5f) / 0.57735f), BlurMaskFilter.Blur.NORMAL)
    }
    private val glowA = blurPaint(1.5f * strokePx)
    private val glowB = blurPaint(0.55f * strokePx)
    private val core = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; strokeWidth = strokePx }
    private val hot = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.BUTT; strokeWidth = strokePx * 0.30f }

    fun posX(u: Float): Float { measure.getPosTan(clamp01(u) * length, pos, tan); return pos[0] }
    fun posY(u: Float): Float { measure.getPosTan(clamp01(u) * length, pos, tan); return pos[1] }
    fun angle(u: Float): Float { measure.getPosTan(clamp01(u) * length, pos, tan); return atan2(tan[1], tan[0]) }

    private fun segment(c: android.graphics.Canvas, u0: Float, u1: Float, p: Paint) {
        seg.reset()
        if (measure.getSegment(u0 * length, u1 * length, seg, true)) c.drawPath(seg, p)
    }

    private fun colorAt(u: Float, light: Boolean): IntArray {
        if (light) return LucioleMark.JADE_DARK
        val k = smooth((u - LucioleMark.W0) / (LucioleMark.W1 - LucioleMark.W0))
        return IntArray(3) { (LucioleMark.JADE[it] + (LucioleMark.WARM[it] - LucioleMark.JADE[it]) * k).roundToInt() }
    }

    /** Tranches : fines là où la couleur ou l'alpha varient, une seule ailleurs (pas de coutures). */
    private fun pieces(head: Float, fading: Boolean, n: Int): FloatArray {
        val cuts = ArrayList<Float>(2 * n + 6)
        cuts.add(0f); cuts.add(head)
        fun add(a: Float, b: Float) { for (i in 0..n) { val u = a + (b - a) * i / n; if (u > 0f && u < head) cuts.add(u) } }
        add(LucioleMark.W0, LucioleMark.W1)
        if (fading) add(max(0f, head - LucioleMark.FADE_LEN), head)
        cuts.sort()
        val out = ArrayList<Float>(cuts.size)
        for (u in cuts) if (out.isEmpty() || u - out.last() > 1e-5f) out.add(u)
        return out.toFloatArray()
    }

    /**
     * Traînée tracée de 0 à [head] (fraction de longueur). Queue estompée jusqu'à [fadeMin] sur FADE_LEN derrière
     * la tête, par mélange opaque vers le fond (aucune surbrillance aux recouvrements).
     */
    fun drawTrail(
        c: android.graphics.Canvas, head: Float, fadeMin: Float = 1f, alpha: Float = 1f,
        glow: Boolean = true, hotCore: Boolean = true, light: Boolean = false,
    ) {
        if (head <= 0f) return
        val fading = fadeMin < 1f
        fun fa(u: Float): Float { val d = (head - u) / LucioleMark.FADE_LEN; return if (d >= 1f) fadeMin else 1f - (1f - fadeMin) * d }
        val ov = if (alpha < 1f) 0f else LucioleMark.OVERLAP
        if (glow && !light) {
            val p = pieces(head, fading, LucioleMark.N_GLOW_FADE)
            val passes = if (blurOk) arrayOf(Triple(glowA, 1.6f, 0.55f), Triple(glowB, 1.0f, 0.7f))
            else arrayOf(Triple(glowA, 2.7f, 0.10f), Triple(glowB, 1.75f, 0.17f))
            for ((paint, w, a) in passes) {
                paint.strokeWidth = w * strokePx
                for (i in 0 until p.size - 1) {
                    val m = (p[i] + p[i + 1]) / 2f
                    paint.strokeCap = if (i == 0 || i == p.size - 2) Paint.Cap.ROUND else Paint.Cap.BUTT
                    paint.color = argb(a * fa(m) * alpha, colorAt(m, false))
                    segment(c, p[i], min(head, p[i + 1] + ov), paint)
                }
            }
        }
        val p = pieces(head, fading, LucioleMark.N_FADE)
        for (i in 0 until p.size - 1) {
            val m = (p[i] + p[i + 1]) / 2f
            val f = fa(m)
            val col = colorAt(m, light)
            val mixed = if (light) col else IntArray(3) { (LucioleMark.BG[it] + (col[it] - LucioleMark.BG[it]) * f).roundToInt() }
            core.strokeCap = if (i == 0 || i == p.size - 2) Paint.Cap.ROUND else Paint.Cap.BUTT
            core.color = argb(if (light) f * alpha else alpha, mixed)
            segment(c, p[i], min(head, p[i + 1] + ov), core)
        }
        if (hotCore && !light) {
            val a0 = max(0f, head - LucioleMark.HOT_SPAN)
            for (k in 0 until LucioleMark.N_HOT) {
                val q = (k + 0.5f) / LucioleMark.N_HOT
                hot.color = argb(0.6f * q * q * alpha, LucioleMark.HOT)
                segment(c, lerp(a0, head, k / LucioleMark.N_HOT.toFloat()), lerp(a0, head, (k + 1) / LucioleMark.N_HOT.toFloat()), hot)
            }
        }
    }

    // ---------------------------------------------------------------- luciole (repère local, longueur 1)
    private val elytra = Array(2) { i ->
        val sg = if (i == 0) -1f else 1f
        Path().apply {
            moveTo(0.13f, sg * 0.006f)
            cubicTo(0.13f, sg * 0.17f, -0.12f, sg * 0.19f, -0.33f, sg * 0.075f)
            cubicTo(-0.26f, sg * 0.025f, -0.06f, sg * 0.004f, 0.13f, sg * 0.006f)
            close()
        }
    }
    private val pronotum = Path().apply {
        moveTo(0.12f, -0.12f); cubicTo(0.26f, -0.12f, 0.32f, -0.06f, 0.32f, 0f)
        cubicTo(0.32f, 0.06f, 0.26f, 0.12f, 0.12f, 0.12f); close()
    }
    private val gloss = Array(2) { i -> val sg = if (i == 0) -1f else 1f; Path().apply { moveTo(0.07f, sg * 0.09f); quadTo(-0.08f, sg * 0.13f, -0.22f, sg * 0.1f) } }
    private val antennae = Array(2) { i -> val sg = if (i == 0) -1f else 1f; Path().apply { moveTo(0.31f, sg * 0.03f); quadTo(0.42f, sg * 0.05f, 0.50f, sg * 0.14f) } }
    private val wingOval = RectF(0.27f - 0.29f, -0.095f, 0.27f + 0.29f, 0.095f)
    private val lanternOval = RectF(LX - 0.22f, -0.125f, LX + 0.22f, 0.125f)
    private val lanternShader = LinearGradient(LX - 0.22f, 0f, LX + 0.22f, 0f,
        intArrayOf(0xFFFCFFE4.toInt(), 0xFFE2F97A.toInt(), 0xFFA9DE5E.toInt()), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }

    /** Luciole vue de dessus ; (x, y) = centre du corps, [ang] en radians (+x = tête), [s] = longueur en px. */
    fun drawFirefly(c: android.graphics.Canvas, x: Float, y: Float, ang: Float, s: Float, pulse: Float = 0f, alpha: Float = 1f, light: Boolean = false) {
        if (alpha <= 0f) return
        c.save(); c.translate(x, y); c.rotate(Math.toDegrees(ang.toDouble()).toFloat()); c.scale(s, s)
        // halo de la lanterne
        val r = 1.0f + 0.8f * pulse
        val a0 = min(1f, (if (light) 0.5f else 0.62f) * (0.8f + 0.2f * pulse) * (1f + 0.5f * pulse)) * alpha
        fill.color = android.graphics.Color.WHITE
        fill.shader = RadialGradient(LX, 0f, r, intArrayOf(argb(a0, intArrayOf(240, 255, 170)), argb(a0 * 0.5f, intArrayOf(214, 245, 110)), argb(0f, intArrayOf(214, 245, 110))),
            floatArrayOf(0f, 0.3f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(LX, 0f, r, fill); fill.shader = null
        // ailes de vol
        for (sg in floatArrayOf(-1f, 1f)) {
            c.save(); c.translate(0.06f, sg * 0.05f); c.rotate(sg * WING_DEG)
            fill.color = if (light) argb(0.14f * alpha, intArrayOf(40, 70, 64)) else argb(0.20f * alpha, intArrayOf(225, 245, 238))
            c.drawOval(wingOval, fill)
            line.strokeWidth = 0.018f
            line.color = if (light) argb(0.35f * alpha, intArrayOf(25, 50, 42)) else argb(0.5f * alpha, intArrayOf(240, 255, 250))
            c.drawOval(wingOval, line)
            c.restore()
        }
        // lanterne
        fill.color = android.graphics.Color.WHITE; fill.shader = lanternShader; fill.alpha = (alpha * 255).roundToInt(); c.drawOval(lanternOval, fill); fill.shader = null
        if (pulse > 0f) { fill.color = argb(0.55f * pulse * alpha, intArrayOf(255, 255, 240)); c.drawOval(lanternOval, fill) }
        // élytres, pronotum liseré d'or, reflets, antennes
        val ink = if (light) intArrayOf(26, 36, 33) else intArrayOf(30, 39, 36)
        fill.color = argb(alpha, ink)
        c.drawPath(elytra[0], fill); c.drawPath(elytra[1], fill); c.drawPath(pronotum, fill)
        line.strokeWidth = 0.03f; line.color = argb(alpha, intArrayOf(216, 190, 122)); c.drawPath(pronotum, line)
        line.strokeWidth = 0.02f; line.color = argb(0.38f * alpha, intArrayOf(255, 255, 255)); c.drawPath(gloss[0], line); c.drawPath(gloss[1], line)
        line.strokeWidth = 0.022f; line.color = argb(alpha, ink); c.drawPath(antennae[0], line); c.drawPath(antennae[1], line)
        c.restore()
    }

    /** Luciole posée : lanterne sur le point (x, y), corps orienté selon ang − lift. */
    fun drawFireflyAt(c: android.graphics.Canvas, x: Float, y: Float, ang: Float, lift: Float, pulse: Float = 0f, alpha: Float = 1f, light: Boolean = false) {
        val b = ang - lift
        drawFirefly(c, x + cos(b) * flyPx * 0.30f, y + sin(b) * flyPx * 0.30f, b, flyPx, pulse, alpha, light)
    }

    /** Logo statique complet (traînée + luciole au repos). */
    fun drawLogo(c: android.graphics.Canvas, light: Boolean = false, alpha: Float = 1f, fireflyAlpha: Float = alpha, glow: Boolean = true) {
        drawTrail(c, 1f, alpha = alpha, light = light, glow = glow, hotCore = !light)
        drawFireflyAt(c, posX(1f), posY(1f), LucioleMark.END_ANGLE, LucioleMark.LIFT, alpha = fireflyAlpha, light = light)
    }

    private companion object {
        const val LX = -0.34f
        val WING_DEG = (2.45 * 180.0 / PI).toFloat()
    }
}

/** Dessine dans un DrawScope avec le canvas natif (BlurMaskFilter, PathMeasure). */
inline fun DrawScope.withNativeCanvas(block: (android.graphics.Canvas) -> Unit) = drawIntoCanvas { block(it.nativeCanvas) }

/**
 * Logo Luciole statique. Le carré [size] correspond au viewport 108 de l'icône : le dessin occupe environ
 * les deux tiers centraux (comme l'icône du splash).
 */
@Composable
fun LucioleLogo(size: Dp, modifier: Modifier = Modifier, light: Boolean = false) {
    val px = with(LocalDensity.current) { size.toPx() }
    val r = remember(px) { LucioleRenderer(px) }
    Canvas(modifier.size(size).semantics { contentDescription = "Luciole" }) {
        withNativeCanvas { r.drawLogo(it, light = light) }
    }
}
