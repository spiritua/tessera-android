package com.spiritua.tessera.ui.components

import android.graphics.Bitmap
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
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
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Marque Luzelle v2 (docs/MARQUE.md) : la trace d'une luciole photographiée en pose longue dessine, d'un seul
 * trait, une bulle de conversation puis un combiné. Trait fin et calligraphique (pleins et déliés), pulsé par
 * les éclats de la lanterne, halo doux, persistance qui s'efface vers la queue.
 *
 * Repère : viewport 108 × 108 de l'icône adaptative. Transcription du moteur de référence docs/marque/luciole.js
 * (mêmes constantes, même échantillonnage, même minutage).
 * Performances : aucune couche floue (pas de BlurMaskFilter, donc rien à replier sous Android 9) ; le halo est
 * fait de tampons d'un petit sprite à dégradé radial, le cœur de segments opaques (drawLine). Objets alloués une fois.
 */
object LucioleMark {
    // ===== généré par la chaîne de marque (docs/marque/gen.py) : ne pas modifier à la main =====
    const val PATH = "M31.447,74.288 C33.752,72.624 34.648,66.926 34.648,60.844 L34.648,45.480 C34.648,38.055 40.667,32.036 48.092,32.036 L68.578,32.036 C76.003,32.036 82.022,38.055 82.022,45.480 L82.022,55.723 C82.022,63.148 76.003,69.167 68.578,69.167 L50.013,69.167 C41.690,69.167 44.022,57.180 49.002,52.201 L50.686,50.517 C51.523,49.679 52.880,49.679 53.717,50.517 L55.906,52.706 C56.526,53.326 56.247,53.910 57.253,53.604 C59.835,52.818 65.673,46.980 66.459,44.398 C66.765,43.391 66.181,43.671 65.561,43.051 L63.372,40.862 C62.535,40.025 62.535,38.668 63.372,37.831 L65.056,36.147 C65.893,35.310 67.250,35.310 68.087,36.147 L72.690,40.749 C73.527,41.587 73.366,42.669 73.010,43.797 C71.663,48.064 60.919,58.807 56.653,60.154 C55.524,60.511 54.442,60.672 53.605,59.835 L49.002,55.232 C48.165,54.395 48.165,53.038 49.002,52.201"
    // ===== fin du bloc généré =====

    const val DS = 0.35f          // pas d'échantillonnage le long du trait
    const val W_THIN = 0.30f      // délié
    const val W_THICK = 1.22f     // plein
    const val NIB = -0.62f        // angle de la plume (rad)
    const val PER = 13.5f         // période des éclats le long du trait
    const val DUTY = 0.60f        // part allumée d'une période
    const val LOW = 0.20f         // intensité entre deux éclats, pendant le vol
    const val LOW_LOGO = 0.56f    // ... sur le logo final
    const val FLOOR = 0.42f       // persistance : intensité minimale de la queue
    const val TAU = 0.30f         // constante de temps de la persistance (fraction du tracé)
    const val AMP = 0.40f         // amplitude des micro-oscillations du vol
    const val HALO_R = 3.1f
    const val HALO_EVERY = 3
    const val HALO_A = 0.13f
    const val FLY = 6.2f          // longueur de la luciole
    const val LANT = -0.52f       // position de la lanterne dans le repère de la luciole
    const val REST_TURN = -0.30f  // posée, la luciole s'écarte un peu du trait (rad)

    val CORE = intArrayOf(208, 236, 104)
    val HOT = intArrayOf(255, 251, 230)
    val HALO0 = intArrayOf(224, 242, 150)
    val HALO1 = intArrayOf(150, 204, 92)
    val GOLD = intArrayOf(217, 195, 138)
    val INK = intArrayOf(12, 14, 20)
    val INK_LIGHT = intArrayOf(28, 40, 36)
    val NIGHT = intArrayOf(7, 10, 15)
    val PAPER = intArrayOf(246, 243, 236)
    const val NIGHT0 = 0xFF080B12.toInt()
    const val NIGHT1 = 0xFF030407.toInt()
}

internal fun clamp01(x: Float) = x.coerceIn(0f, 1f)
internal fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
internal fun smooth(x: Float): Float { val c = clamp01(x); return c * c * (3 - 2 * c) }
internal fun easeOutCubic(x: Float) = 1f - (1f - clamp01(x)).pow(3)
internal fun bump(x: Float) = if (x > 0f && x < 1f) sin(PI.toFloat() * x) else 0f

internal fun argb(a: Float, rgb: IntArray): Int =
    ((clamp01(a) * 255f).roundToInt() shl 24) or (rgb[0].coerceIn(0, 255) shl 16) or (rgb[1].coerceIn(0, 255) shl 8) or rgb[2].coerceIn(0, 255)
private fun rgb(r: Float, g: Float, b: Float): Int =
    (0xFF shl 24) or (r.roundToInt().coerceIn(0, 255) shl 16) or (g.roundToInt().coerceIn(0, 255) shl 8) or b.roundToInt().coerceIn(0, 255)

/** Bruit lissé : écart latéral du vol en fonction de l'abscisse s. */
internal fun flightNoise(s: Float) = 0.55f * sin(s * 0.273f + 0.6f) + 0.30f * sin(s * 0.571f + 2.1f) + 0.15f * sin(s * 1.13f + 4.0f)

/** Motif des éclats le long du trait (phase légèrement irrégulière). */
internal fun pulseAt(s: Float): Float {
    val ph = s / LucioleMark.PER + 0.16f * sin(s / 13.7f + 1.3f) + 0.08f * sin(s / 5.3f + 0.4f)
    val f = ph - floor(ph)
    if (f > LucioleMark.DUTY) return 0f
    return sin(PI.toFloat() * f / LucioleMark.DUTY).pow(0.6f)
}

/** Piste échantillonnée à pas constant, avec toutes les grandeurs pré-calculées (cf. L.track). */
class Track(val px: FloatArray, val py: FloatArray, val ds: Float, withSpeed: Boolean) {
    val n = px.size
    val ang = FloatArray(n)
    val nz = FloatArray(n)
    val damp = FloatArray(n)
    val p = FloatArray(n)
    val w = FloatArray(n)
    val e = FloatArray(n)
    val t = FloatArray(n)
    val len = ds * (n - 1)

    init {
        for (i in 0 until n) {
            val a = max(0, i - 1); val b = min(n - 1, i + 1)
            ang[i] = atan2(py[b] - py[a], px[b] - px[a])
        }
        val k = FloatArray(n)
        val twoPi = (2 * PI).toFloat()
        for (i in 0 until n) {
            val a = max(0, i - 1); val b = min(n - 1, i + 1)
            var d = ang[b] - ang[a]
            while (d > PI) d -= twoPi
            while (d < -PI) d += twoPi
            k[i] = abs(d) / ((b - a) * ds)
        }
        val v = FloatArray(n)
        for (i in 0 until n) {
            var acc = 0f; var m = 0
            for (j in max(0, i - 6)..min(n - 1, i + 6)) { acc += k[j]; m++ }
            val s = i * ds; val u = s / len
            var vi = 1f / sqrt(1f + 2.4f * acc / m)
            if (withSpeed) {
                vi *= 1f - 0.62f * exp(-((u - 0.235f) / 0.018f).pow(2)) - 0.55f * exp(-((u - 0.60f) / 0.016f).pow(2))
                vi *= 0.72f + 0.28f * smooth(u / 0.05f)
                vi *= 0.30f + 0.70f * smooth((1f - u) / 0.09f)
                vi *= 1f + 0.10f * sin(s * 0.19f + 0.7f)
            }
            v[i] = vi
        }
        var acc = 0f
        for (i in 1 until n) { acc += ds * 2f / (v[i] + v[i - 1]); t[i] = acc }
        for (i in 0 until n) {
            t[i] /= acc
            val s = i * ds
            nz[i] = flightNoise(s)
            damp[i] = smooth((len - s) / 5.0f) * smooth(s / 2.0f)
            p[i] = pulseAt(s)
            e[i] = min(1.45f, (1f / v[i]).pow(0.45f))
            val cal = LucioleMark.W_THIN + (LucioleMark.W_THICK - LucioleMark.W_THIN) * abs(sin(ang[i] - LucioleMark.NIB))
            w[i] = cal * (0.80f + 0.20f * p[i])
        }
    }

    fun ox(i: Int, amp: Float) = px[i] - sin(ang[i]) * LucioleMark.AMP * amp * nz[i] * damp[i]
    fun oy(i: Int, amp: Float) = py[i] + cos(ang[i]) * LucioleMark.AMP * amp * nz[i] * damp[i]

    /** Indice k et fraction f de la tête à l'instant normalisé h. */
    fun headIndex(h: Float, out: FloatArray) {
        if (h <= 0f) { out[0] = 0f; out[1] = 0f; return }
        if (h >= 1f) { out[0] = (n - 1).toFloat(); out[1] = 0f; return }
        var lo = 0; var hi = n - 1
        while (hi - lo > 1) { val mid = (lo + hi) ushr 1; if (t[mid] <= h) lo = mid else hi = mid }
        out[0] = lo.toFloat(); out[1] = (h - t[lo]) / (t[lo + 1] - t[lo])
    }
}

/**
 * Rendu de la marque dans le repère 108 (le canvas doit déjà être mis à l'échelle, voir [inViewport108]).
 * À garder dans un remember : tout est alloué une fois.
 */
class LucioleRenderer {
    val main: Track
    val entry: Track
    private val hk = FloatArray(2)
    private var bufX = FloatArray(0)
    private var bufY = FloatArray(0)
    private var bufI = FloatArray(0)

    init {
        val path: Path = PathParser.createPathFromPathData(LucioleMark.PATH)
        val pm = PathMeasure(path, false)
        val len = pm.length
        val n = ceil(len / LucioleMark.DS).toInt() + 1
        val ds = len / (n - 1)
        val px = FloatArray(n); val py = FloatArray(n); val pos = FloatArray(2)
        for (i in 0 until n) { pm.getPosTan(i * ds, pos, null); px[i] = pos[0]; py[i] = pos[1] }
        main = Track(px, py, ds, true)
        // entrée : approche par le bas à gauche, qui rejoint la pointe de la queue dans l'axe du trait
        val a0 = main.ang[0]
        val e = arrayOf(floatArrayOf(-30f, 150f), floatArrayOf(-2f, 126f),
            floatArrayOf(px[0] - cos(a0) * 14f, py[0] - sin(a0) * 14f), floatArrayOf(px[0], py[0]))
        val m = 90; val ex = FloatArray(m); val ey = FloatArray(m)
        for (i in 0 until m) {
            val u = i / (m - 1f); val q = 1 - u
            ex[i] = q * q * q * e[0][0] + 3 * q * q * u * e[1][0] + 3 * q * u * u * e[2][0] + u * u * u * e[3][0]
            ey[i] = q * q * q * e[0][1] + 3 * q * q * u * e[1][1] + 3 * q * u * u * e[2][1] + u * u * u * e[3][1]
        }
        entry = Track(ex, ey, hypot(ex[1] - ex[0], ey[1] - ey[0]), false)
        for (i in 0 until m) entry.p[i] = bump((entry.t[i] - 0.38f) / 0.36f) // un seul éclat pendant l'approche
    }

    // ---------------------------------------------------------------- halo : sprite à dégradé radial
    private val sprite: Bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).also { b ->
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = RadialGradient(32f, 32f, 32f,
            intArrayOf(argb(1f, LucioleMark.HALO0), argb(0.55f, LucioleMark.HALO0), argb(0.16f, LucioleMark.HALO1), argb(0f, LucioleMark.HALO1)),
            floatArrayOf(0f, 0.18f, 0.5f, 1f), Shader.TileMode.CLAMP)
        android.graphics.Canvas(b).drawRect(0f, 0f, 64f, 64f, p)
    }
    private val spritePaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val dst = RectF()
    private val core = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }

    /** Position (x, y), angle et éclat de la tête à l'instant h. */
    fun head(tr: Track, h: Float, amp: Float, out: FloatArray) {
        tr.headIndex(h, hk); val k = hk[0].toInt(); val f = hk[1]; val k1 = min(tr.n - 1, k + 1)
        out[0] = lerp(tr.ox(k, amp), tr.ox(k1, amp), f); out[1] = lerp(tr.oy(k, amp), tr.oy(k1, amp), f)
        out[2] = tr.ang[k]; out[3] = tr.p[k]
    }

    /** Traînée jusqu'à l'instant h (cf. L.trail). */
    fun drawTrail(
        c: android.graphics.Canvas, tr: Track, h: Float, amp: Float = 0f, low: Float = LucioleMark.LOW_LOGO, floor: Float = 1f,
        tau: Float = LucioleMark.TAU, alpha: Float = 1f, light: Boolean = false, halo: Boolean = true,
        hot: Boolean = true, gone: Float = 0f,
    ) {
        if (h <= 0f || alpha <= 0f) return
        tr.headIndex(h, hk); val k = hk[0].toInt(); val f = hk[1]
        val last = if (f > 0f) k + 1 else k
        if (bufX.size < tr.n) { bufX = FloatArray(tr.n); bufY = FloatArray(tr.n); bufI = FloatArray(tr.n) }
        val xs = bufX; val ys = bufY; val ins = bufI
        for (i in 0..last) {
            xs[i] = tr.ox(i, amp); ys[i] = tr.oy(i, amp)
            val ti = min(tr.t[i], h)
            val pers = floor + (1f - floor) * exp(-(h - ti) / tau)
            ins[i] = (low + (1f - low) * tr.p[i]) * tr.e[i] * pers * alpha * (1f - gone)
        }
        if (f > 0f) { xs[last] = lerp(xs[k], xs[last], f); ys[last] = lerp(ys[k], ys[last], f) }
        if (halo && !light) {
            var i = 0
            while (i <= last) {
                val a = min(1f, LucioleMark.HALO_A * ins[i])
                if (a >= 0.002f) {
                    val r = LucioleMark.HALO_R * (0.75f + 0.35f * tr.p[i])
                    dst.set(xs[i] - r, ys[i] - r, xs[i] + r, ys[i] + r)
                    spritePaint.alpha = (a * 255f).roundToInt()
                    c.drawBitmap(sprite, null, dst, spritePaint)
                }
                i += LucioleMark.HALO_EVERY
            }
        }
        // cœur : segments opaques à bouts ronds, mélangés vers la teinte du fond (aucune couture)
        val base = if (light) LucioleMark.PAPER else LucioleMark.NIGHT
        val col = if (light) LucioleMark.INK_LIGHT else LucioleMark.CORE
        for (i in 0 until last) {
            val a = min(1f, ins[i]); if (a < 0.01f) continue
            val m = if (light) min(1f, 0.40f + 0.60f * a) else min(1f, 0.06f + 0.84f * a.pow(1.35f))
            core.strokeWidth = tr.w[i]
            core.color = rgb(base[0] + (col[0] - base[0]) * m, base[1] + (col[1] - base[1]) * m, base[2] + (col[2] - base[2]) * m)
            c.drawLine(xs[i], ys[i], xs[i + 1], ys[i + 1], core)
        }
        if (hot && !light) { // filet chaud au cœur, d'autant plus blanc que l'éclat est fort
            val cc = LucioleMark.CORE; val nn = LucioleMark.NIGHT; val hh = LucioleMark.HOT
            for (i in 0 until last) {
                val a = min(1f, ins[i]); if (a < 0.02f) continue
                val h2 = clamp01((ins[i] - 0.22f) / 0.85f).pow(1.2f)
                val b = min(1f, 0.06f + 0.84f * a.pow(1.35f))
                val kk = 0.25f * b + 0.75f * h2
                val u0 = nn[0] + (cc[0] - nn[0]) * b; val u1 = nn[1] + (cc[1] - nn[1]) * b; val u2 = nn[2] + (cc[2] - nn[2]) * b
                core.strokeWidth = tr.w[i] * 0.42f
                core.color = rgb(u0 + (hh[0] - u0) * kk, u1 + (hh[1] - u1) * kk, u2 + (hh[2] - u2) * kk)
                c.drawLine(xs[i], ys[i], xs[i + 1], ys[i + 1], core)
            }
        }
    }

    // ---------------------------------------------------------------- la luciole (repère local, longueur 1)
    private val wing = Path().apply { moveTo(0f, 0f); cubicTo(0.10f, -0.075f, 0.52f, -0.085f, 0.66f, -0.01f); cubicTo(0.56f, 0.055f, 0.14f, 0.05f, 0f, 0f) }
    private val elytron = Path().apply {
        moveTo(0f, 0f); cubicTo(-0.06f, 0.13f, -0.42f, 0.15f, -0.60f, 0.05f); cubicTo(-0.62f, 0.02f, -0.60f, 0f, -0.58f, -0.005f)
        lineTo(0f, -0.005f); close()
    }
    private val sheen = Path().apply { moveTo(-0.08f, 0.075f); cubicTo(-0.22f, 0.10f, -0.38f, 0.10f, -0.50f, 0.07f) }
    private val prono = Path().apply {
        moveTo(0.10f, -0.145f); cubicTo(0.25f, -0.16f, 0.40f, -0.10f, 0.40f, 0f); cubicTo(0.40f, 0.10f, 0.25f, 0.16f, 0.10f, 0.145f)
        quadTo(0.085f, 0f, 0.10f, -0.145f); close()
    }
    private val pronoEdge = Path().apply { moveTo(0.10f, -0.145f); cubicTo(0.25f, -0.16f, 0.40f, -0.10f, 0.40f, 0f); cubicTo(0.40f, 0.10f, 0.25f, 0.16f, 0.10f, 0.145f) }
    private val spot = Path().apply { moveTo(0.11f, -0.10f); cubicTo(0.22f, -0.115f, 0.335f, -0.06f, 0.34f, 0f); cubicTo(0.335f, 0.06f, 0.22f, 0.115f, 0.11f, 0.10f); close() }
    private val antennae = Array(2) { i ->
        val sg = if (i == 0) -1f else 1f
        Path().apply { moveTo(0.39f, sg * 0.035f); cubicTo(0.50f, sg * 0.05f, 0.58f, sg * 0.11f, 0.66f, sg * 0.22f) }
    }
    private val legPath = Path()
    private val abdomen = RectF(-0.24f - 0.36f, -0.105f, -0.24f + 0.36f, 0.105f)
    private val lanternOval = RectF(LucioleMark.LANT - 0.12f, -0.092f, LucioleMark.LANT + 0.12f, 0.092f)
    private val elytraDark = LinearGradient(0f, -0.01f, -0.05f, 0.14f,
        intArrayOf(0xFF0B0D14.toInt(), 0xFF171631.toInt(), 0xFF12282C.toInt(), 0xFF0A0C12.toInt()), floatArrayOf(0f, 0.55f, 0.8f, 1f), Shader.TileMode.CLAMP)
    private val elytraLight = LinearGradient(0f, -0.01f, -0.05f, 0.14f, 0xFF1B2622.toInt(), 0xFF2A3632.toInt(), Shader.TileMode.CLAMP)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val legs = arrayOf(floatArrayOf(0.10f, 0.9f, 0.3f, 0.10f, 0.08f), floatArrayOf(0.0f, 1.45f, -0.2f, 0.11f, 0.09f), floatArrayOf(-0.08f, 2.0f, -0.5f, 0.12f, 0.11f))
    private val sides = floatArrayOf(-1f, 1f)

    private fun deg(rad: Float) = (rad * 180.0 / PI).toFloat()

    /**
     * Luciole ; (x, y) = base des ailes, [ang] en radians (+x = tête), [s] = longueur (unités 108).
     * [fold] 0 en vol, 1 posée ; [beatMs] temps du battement ; [lantern] 0..1,3.
     */
    fun drawFirefly(
        c: android.graphics.Canvas, x: Float, y: Float, ang: Float, s: Float, fold: Float = 0f, beatMs: Float = 0f,
        lantern: Float = 0.4f, alpha: Float = 1f, light: Boolean = false,
    ) {
        if (alpha <= 0f) return
        val layer = if (alpha < 1f) c.saveLayerAlpha(null, (alpha * 255f).roundToInt()) else -1
        c.save(); c.translate(x, y); c.rotate(deg(ang)); c.scale(s, s)
        val lx = LucioleMark.LANT
        val ink = argb(1f, if (light) LucioleMark.INK_LIGHT else LucioleMark.INK)
        // lueur de la lanterne
        run {
            val r = 0.55f + 0.45f * lantern
            val a = (if (light) 0.35f else 0.75f) * (0.15f + 0.85f * lantern)
            fill.shader = RadialGradient(lx, 0f, r, intArrayOf(argb(a, LucioleMark.HOT), argb(a * 0.45f, LucioleMark.HALO0), argb(0f, LucioleMark.HALO1)),
                floatArrayOf(0f, 0.22f, 1f), Shader.TileMode.CLAMP)
            c.drawCircle(lx, 0f, r, fill); fill.shader = null
        }
        // ailes membraneuses : éventail translucide = flou de battement
        val open = 1f - fold
        if (open > 0.02f) {
            fill.color = if (light) argb(0.035f, intArrayOf(40, 60, 70)) else argb(0.034f, intArrayOf(206, 220, 238))
            for (sg in sides) for (j in 0 until 7) {
                val ph = sin(beatMs * 0.09f + j * 2.3f + (if (sg > 0) 0.9f else 0f))
                val th = sg * (2.15f + 0.50f * ((j / 6f) - 0.5f) * (0.8f + 0.2f * ph))
                c.save(); c.translate(0.05f, sg * 0.03f); c.rotate(deg(th)); c.scale(open * (0.96f + 0.04f * ph), open)
                c.drawPath(wing, fill); c.restore()
            }
        }
        // abdomen puis lanterne
        fill.color = ink; c.drawOval(abdomen, fill)
        run {
            val b = 0.25f + 0.75f * lantern
            fun lc(v: IntArray) = intArrayOf((60 + (v[0] - 60) * b).roundToInt(), (60 + (v[1] - 60) * b).roundToInt(), (60 + (v[2] - 60) * b).roundToInt())
            fill.shader = LinearGradient(lx - 0.12f, 0f, lx + 0.13f, 0f,
                intArrayOf(argb(1f, lc(LucioleMark.HOT)), argb(1f, lc(LucioleMark.CORE)), argb(1f, lc(intArrayOf(150, 190, 80)))),
                floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
            c.drawOval(lanternOval, fill); fill.shader = null
        }
        // pattes (repliées en vol)
        line.strokeWidth = 0.016f; line.color = ink
        for (sg in sides) for (l in legs) {
            val ext = 0.45f + 0.55f * fold; val k1 = sg * l[1]
            val kx = l[0] + cos(k1) * l[3] * ext; val ky = sin(k1) * l[3] * ext
            val k2 = k1 + sg * l[2] * (0.4f + 0.6f * fold) - sg * 0.6f * open
            legPath.reset(); legPath.moveTo(l[0], sg * 0.05f); legPath.lineTo(kx, ky)
            legPath.lineTo(kx + cos(k2) * l[4] * ext, ky + sin(k2) * l[4] * ext)
            c.drawPath(legPath, line)
        }
        // élytres : noir bleuté à reflets irisés, filet d'or pâle
        for (sg in sides) {
            c.save(); c.translate(0.11f, sg * 0.012f); c.rotate(deg(sg * (0.36f * open + 0.015f))); c.scale(1f, sg)
            fill.color = 0xFFFFFFFF.toInt(); fill.shader = if (light) elytraLight else elytraDark; c.drawPath(elytron, fill); fill.shader = null
            line.strokeWidth = 0.018f
            line.color = if (light) argb(0.10f, intArrayOf(255, 255, 255)) else argb(0.14f, intArrayOf(170, 190, 255))
            c.drawPath(sheen, line)
            line.strokeWidth = 0.008f; line.color = argb(if (light) 0.9f else 0.85f, LucioleMark.GOLD); c.drawPath(elytron, line)
            c.restore()
        }
        // pronotum : marges d'or translucide, tache centrale sombre
        fill.color = if (light) argb(0.85f, intArrayOf(150, 124, 72)) else argb(0.55f, intArrayOf(150, 128, 86)); c.drawPath(prono, fill)
        fill.color = ink; c.drawPath(spot, fill)
        line.strokeWidth = 0.009f; line.color = argb(0.9f, LucioleMark.GOLD); c.drawPath(pronoEdge, line)
        // antennes filiformes
        line.strokeWidth = 0.013f; line.color = if (light) argb(0.9f, LucioleMark.INK_LIGHT) else argb(0.55f, LucioleMark.GOLD)
        c.drawPath(antennae[0], line); c.drawPath(antennae[1], line)
        c.restore()
        if (layer >= 0) c.restoreToCount(layer)
    }

    /** Luciole dont la lanterne est en (x, y) : le corps est en avant de la lanterne, selon [ang] (cf. L.bodyAt). */
    fun drawFireflyAtLantern(
        c: android.graphics.Canvas, x: Float, y: Float, ang: Float, fold: Float, beatMs: Float, lantern: Float,
        alpha: Float = 1f, light: Boolean = false,
    ) {
        val s = LucioleMark.FLY
        drawFirefly(c, x - cos(ang) * LucioleMark.LANT * s, y - sin(ang) * LucioleMark.LANT * s, ang, s, fold, beatMs, lantern, alpha, light)
    }

    /** Logo statique : trace complète, pointillé discret, luciole posée sur l'extrémité (cf. L.logo). */
    fun drawLogo(c: android.graphics.Canvas, light: Boolean = false, alpha: Float = 1f) {
        val m = main
        drawTrail(c, m, 1f, light = light, alpha = alpha)
        drawFireflyAtLantern(c, m.px[m.n - 1], m.py[m.n - 1], m.ang[m.n - 1] + LucioleMark.REST_TURN, 1f, 0f, 0.6f, alpha, light)
    }
}

/** Dessine dans un DrawScope avec le canvas natif. */
inline fun DrawScope.withNativeCanvas(block: (android.graphics.Canvas) -> Unit) = drawIntoCanvas { block(it.nativeCanvas) }

/** Dessine dans le repère 108 d'un carré de [sidePx] pixels posé en (left, top). */
inline fun android.graphics.Canvas.inViewport108(sidePx: Float, left: Float = 0f, top: Float = 0f, block: (android.graphics.Canvas) -> Unit) {
    val k = save(); translate(left, top); scale(sidePx / 108f, sidePx / 108f); block(this); restoreToCount(k)
}

/**
 * Logo Luzelle statique. Le carré [size] correspond au viewport 108 de l'icône : le dessin occupe environ
 * les deux tiers centraux (comme l'icône du splash).
 */
@Composable
fun LucioleLogo(size: Dp, modifier: Modifier = Modifier, light: Boolean = false) {
    val px = with(LocalDensity.current) { size.toPx() }
    val r = remember { LucioleRenderer() }
    Canvas(modifier.size(size).semantics { contentDescription = "Luzelle" }) {
        withNativeCanvas { c -> c.inViewport108(px) { r.drawLogo(it, light = light) } }
    }
}
