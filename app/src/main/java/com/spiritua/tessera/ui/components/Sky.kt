package com.spiritua.tessera.ui.components

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas as GCanvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.spiritua.tessera.ui.theme.Ambiance
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.ambianceState
import com.spiritua.tessera.ui.theme.motionAllowed
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

// =====================================================================================================
// Ciel vivant « Nuit de Paris » : la nuit suit l'heure réelle (crépuscule, nuit, aube) et la Lune calculée
// localement ; une graine du jour (date + appareil) place 5 à 9 lucioles lointaines qui clignotent entre 0,4 et
// 1,2 Hz ; toits de zinc en filigrane, reflets de Seine. Lueur au toucher, parallaxe désactivable.
// Performances : un seul Canvas, sprites pré-rendus (lucioles, toits, pavés, Lune), aucune couche floue animée,
// boucle d'images seulement quand l'écran est au premier plan. Tout s'arrête avec « Supprimer les animations ».
// =====================================================================================================

/** Instant du ciel : heure locale décimale, jour de l'année, âge de la Lune (jours), graine du jour. */
data class SkyMoment(val hour: Float, val dayOfYear: Int, val moonAge: Float, val seed: Long, val timeMs: Long = 4_200L)

/** Surcharge (tests de capture, aperçus) : ciel figé à un instant donné. */
val LocalSkyMoment = compositionLocalOf<SkyMoment?> { null }

/** Parallaxe partagée (−1..1 sur chaque axe) : le ciel bouge de 2 dp, les toits de 5 dp, les cartes de 8 dp. */
@Stable
class ParallaxState {
    var x by mutableFloatStateOf(0f)
    var y by mutableFloatStateOf(0f)
}

val LocalParallax = staticCompositionLocalOf { ParallaxState() }

/** Calculs purs (testables sur JVM). */
object SkyMath {
    const val SYNODIC = 29.530588853
    /** Nouvelle Lune de référence : 6 janv. 2000, 18 h 14 UTC. */
    private const val NEW_MOON_2000_MS = 947_182_440_000L

    fun moonAge(epochMs: Long): Float {
        val days = (epochMs - NEW_MOON_2000_MS) / 86_400_000.0
        val a = days % SYNODIC
        return (if (a < 0) a + SYNODIC else a).toFloat()
    }

    /** Fraction éclairée (0 nouvelle Lune → 1 pleine Lune). */
    fun illumination(age: Float): Float = ((1 - cos(2 * PI * age / SYNODIC)) / 2).toFloat()

    fun waxing(age: Float): Boolean = age < SYNODIC / 2

    /** Lever et coucher approximatifs à Paris (heure légale), d'après le jour de l'année. */
    fun sunset(doy: Int): Float = 19.5f + 2.45f * sin(2 * PI.toFloat() * (doy - 80) / 365f)
    fun sunrise(doy: Int): Float = 7.25f - 1.45f * sin(2 * PI.toFloat() * (doy - 80) / 365f)

    /** Froid de saison : 1 mi-janvier, −1 mi-juillet. */
    fun winter(doy: Int): Float = cos(2 * PI.toFloat() * (doy - 15) / 365f)

    fun now(deviceSeed: Long, nowMs: Long = System.currentTimeMillis(), tz: TimeZone = TimeZone.getDefault()): SkyMoment {
        val c = Calendar.getInstance(tz).apply { timeInMillis = nowMs }
        val hour = c.get(Calendar.HOUR_OF_DAY) + c.get(Calendar.MINUTE) / 60f
        val day = c.get(Calendar.YEAR) * 1000L + c.get(Calendar.DAY_OF_YEAR)
        return SkyMoment(hour, c.get(Calendar.DAY_OF_YEAR), moonAge(nowMs), mix(day, deviceSeed))
    }

    fun mix(a: Long, b: Long): Long {
        var z = a * -0x61c8864680b583ebL + b
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        return z xor (z ushr 31)
    }

    /** Poids (crépuscule, aube, jour) ; le reste est la nuit. */
    fun weights(hour: Float, doy: Int): FloatArray {
        val ss = sunset(doy); val sr = sunrise(doy)
        fun bump(x: Float, a: Float, peak: Float, b: Float): Float = when {
            x <= a || x >= b -> 0f
            x < peak -> smoothF((x - a) / (peak - a))
            else -> smoothF((b - x) / (b - peak))
        }
        val dusk = bump(hour, ss - 0.9f, ss + 0.2f, ss + 1.4f)
        val dawn = bump(hour, sr - 1.4f, sr - 0.2f, sr + 0.9f)
        val day = when {
            hour <= sr || hour >= ss -> 0f
            else -> min(smoothF((hour - sr) / 0.9f), smoothF((ss - hour) / 0.9f))
        } * (1f - max(dusk, dawn))
        return floatArrayOf(dusk, dawn, day)
    }

    fun palette(m: SkyMoment): SkyPalette {
        val w = weights(m.hour, m.dayOfYear)
        var top = NIGHT.top; var mid = NIGHT.mid; var bot = NIGHT.bottom
        var glow = NIGHT.glow; var glowA = NIGHT.glowAlpha
        for ((i, p) in listOf(DUSK, DAWN, DAY).withIndex()) {
            val k = w[i]
            if (k <= 0f) continue
            top = lerp(top, p.top, k); mid = lerp(mid, p.mid, k); bot = lerp(bot, p.bottom, k)
            glow = lerp(glow, p.glow, k); glowA += (p.glowAlpha - glowA) * k
        }
        // Pleine Lune : ciel 8 % plus clair la nuit.
        val lift = 0.08f * smoothF((illumination(m.moonAge) - 0.6f) / 0.4f) * (1f - w[2])
        val lift3 = Color(0xFF2A3552)
        return SkyPalette(lerp(top, lift3, lift), lerp(mid, lift3, lift * 0.7f), bot, glow, glowA, w[2])
    }

    private val NIGHT = SkyPalette(Color(0xFF0B1222), Color(0xFF080C18), Color(0xFF05070D), Color(0xFFE8C77E), 0.16f, 0f)
    private val DUSK = SkyPalette(Color(0xFF151B34), Color(0xFF221F38), Color(0xFF34243A), Color(0xFFD49A6A), 0.30f, 0f)
    private val DAWN = SkyPalette(Color(0xFF121B34), Color(0xFF1E2A48), Color(0xFF2E3650), Color(0xFFC9B9A0), 0.24f, 0f)
    private val DAY = SkyPalette(Color(0xFF17213C), Color(0xFF0F1629), Color(0xFF090D17), Color(0xFFE8C77E), 0.08f, 0f)

    /** Nombre de lucioles lointaines : 5 à 9, plus rares à la pleine Lune. */
    fun fireflyCount(m: SkyMoment): Int {
        val base = 5 + Math.floorMod(m.seed, 5L).toInt()
        val fewer = (2f * smoothF((illumination(m.moonAge) - 0.7f) / 0.3f)).roundToInt()
        return (base - fewer).coerceIn(5, 9)
    }

    fun fireflies(m: SkyMoment): List<FarFirefly> {
        val r = Random(m.seed)
        return List(fireflyCount(m)) {
            FarFirefly(
                x = 0.05f + 0.9f * r.nextFloat(),
                y = 0.07f + 0.70f * r.nextFloat(),
                radiusDp = 6f + 12f * r.nextFloat(),
                hz = 0.4f + 0.8f * r.nextFloat(),
                phase = r.nextFloat(),
                alpha = 0.35f + 0.45f * r.nextFloat(),
                driftDp = 3f + 5f * r.nextFloat(),
                driftPeriodMs = 14_000f + 12_000f * r.nextFloat(),
            )
        }
    }

    /** Éclat d'une luciole (0..1) au temps t : flash court puis pénombre, jamais au-delà de 1,2 Hz. */
    fun flash(f: FarFirefly, tMs: Long): Float {
        val p = ((tMs / 1000.0 * f.hz + f.phase) % 1.0).toFloat()
        val fl = if (p < 0.38f) sin(PI.toFloat() * p / 0.38f).pow(1.5f) else 0f
        return 0.22f + 0.78f * fl
    }

    internal fun smoothF(x: Float): Float { val c = x.coerceIn(0f, 1f); return c * c * (3 - 2 * c) }
}

data class SkyPalette(val top: Color, val mid: Color, val bottom: Color, val glow: Color, val glowAlpha: Float, val day: Float)

data class FarFirefly(
    val x: Float, val y: Float, val radiusDp: Float, val hz: Float, val phase: Float, val alpha: Float,
    val driftDp: Float, val driftPeriodMs: Float,
)

/** Hauteur des toits selon la place qu'on leur laisse. */
enum class Toits(val alpha: Float) { Aucun(0f), Bas(0.28f), Haut(0.5f) }

private class Glow(val x: Float, val y: Float, val t0: Long)

private const val GLOW_MS = 380L

/** Graine propre à l'appareil (aléatoire, locale, jamais transmise). */
private fun deviceSeed(context: Context): Long = runCatching {
    val p = context.applicationContext.getSharedPreferences("ambiance", Context.MODE_PRIVATE)
    if (p.contains("graine")) p.getLong("graine", 7L) else Random.nextLong().also { p.edit().putLong("graine", it).apply() }
}.getOrDefault(7L)

/**
 * Fond vivant de toute l'appli. [toits] : filigrane des toits de zinc ; [seine] : reflets dorés en bas ;
 * [paves] : texture de pavés en éventail ; [lune] : la Lune du jour en haut à droite.
 */
@Composable
fun SkyBackdrop(
    modifier: Modifier = Modifier,
    toits: Toits = Toits.Bas,
    seine: Boolean = false,
    lune: Boolean = true,
    paves: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val override = LocalSkyMoment.current
    val motionOk = motionAllowed() && override == null
    val living by ambianceState(Ambiance.livingSky)
    val parallaxOn by ambianceState(Ambiance.parallax)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lifeState by lifecycle.currentStateAsState()
    val resumed = lifeState.isAtLeast(Lifecycle.State.RESUMED)

    val seedDevice = remember { deviceSeed(context) }
    // Instant recalculé toutes les 5 minutes (heure, Lune) : la boucle d'images ne recalcule rien de lourd.
    var minuteBucket by remember { mutableLongStateOf(System.currentTimeMillis() / 300_000L) }
    val moment = override ?: remember(minuteBucket, seedDevice) { SkyMath.now(seedDevice) }
    val palette = remember(moment) { SkyMath.palette(moment) }
    val flies = remember(moment.seed, moment.moonAge.toInt()) { SkyMath.fireflies(moment) }
    val sprite = remember(density.density) { fireflySprite(density) }

    var frame by remember { mutableLongStateOf(override?.timeMs ?: 4_200L) }
    val glows = remember { mutableStateListOf<Glow>() }
    var glowing by remember { mutableStateOf(false) }
    val parallax = remember { ParallaxState() }

    val animate = motionOk && resumed && (living || glowing)
    LaunchedEffect(animate) {
        if (!animate) return@LaunchedEffect
        val t0 = withFrameNanos { it }
        val base = frame
        while (true) {
            withFrameNanos { now ->
                frame = base + (now - t0) / 1_000_000L
                if (override == null) {
                    val b = System.currentTimeMillis() / 300_000L
                    if (b != minuteBucket) minuteBucket = b
                }
                if (glowing && glows.none { frame - it.t0 < GLOW_MS }) {
                    glowing = false
                }
            }
            if (!living && !glowing) break
        }
    }

    // Parallaxe : gravité (ou accéléromètre), passe-bas 0,15, recentrée lentement sur la position de repos.
    val sensorOn = motionOk && parallaxOn && living && resumed
    DisposableEffect(sensorOn) {
        if (!sensorOn) {
            parallax.x = 0f; parallax.y = 0f
            return@DisposableEffect onDispose { }
        }
        val sm = context.getSystemService(SensorManager::class.java)
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val rest = floatArrayOf(Float.NaN, Float.NaN)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val gx = e.values[0] / SensorManager.GRAVITY_EARTH
                val gy = e.values[1] / SensorManager.GRAVITY_EARTH
                if (rest[0].isNaN()) { rest[0] = gx; rest[1] = gy }
                rest[0] += (gx - rest[0]) * 0.01f; rest[1] += (gy - rest[1]) * 0.01f
                val tx = ((gx - rest[0]) * 3f).coerceIn(-1f, 1f)
                val ty = ((gy - rest[1]) * 3f).coerceIn(-1f, 1f)
                parallax.x += (-tx - parallax.x) * 0.15f
                parallax.y += (ty - parallax.y) * 0.15f
            }
            override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        }
        if (sensor != null) sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        onDispose { sm?.unregisterListener(listener) }
    }

    CompositionLocalProvider(LocalParallax provides parallax) {
        Box(
            modifier
                .fillMaxSize()
                .pointerInput(motionOk) {
                    if (!motionOk) return@pointerInput
                    awaitPointerEventScope {
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            for (c in ev.changes) {
                                if (c.pressed && !c.previousPressed) {
                                    glows.removeAll { frame - it.t0 >= GLOW_MS }
                                    glows.add(Glow(c.position.x, c.position.y, frame))
                                    glowing = true
                                }
                            }
                        }
                    }
                },
        ) {
            SkyCanvas(palette, moment, flies, sprite, toits, seine, lune, paves, { frame }, glows, parallax)
            content()
        }
    }
}

@Composable
private fun SkyCanvas(
    palette: SkyPalette,
    moment: SkyMoment,
    flies: List<FarFirefly>,
    sprite: ImageBitmap,
    toits: Toits,
    seine: Boolean,
    lune: Boolean,
    paves: Boolean,
    time: () -> Long,
    glows: List<Glow>,
    parallax: ParallaxState,
) {
    val density = LocalDensity.current
    val winter = remember(moment.dayOfYear) { SkyMath.winter(moment.dayOfYear) }
    val litSeed = moment.seed xor (moment.hour.toInt() / 2).toLong()
    // Caches de sprites (pas d'état Compose : écrits pendant le dessin sans redemander de dessin).
    val roofCache = remember(litSeed, winter) { arrayOfNulls<ImageBitmap>(1) }
    val cache = remember { arrayOfNulls<ImageBitmap>(2) }

    Canvas(Modifier.fillMaxSize()) {
        val w = size.width; val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas
        val t = time()
        val dp = density.density
        val px = parallax.x; val py = parallax.y

        // 1. Dégradé du ciel (heure réelle)
        drawRect(Brush.verticalGradient(0f to palette.top, 0.55f to palette.mid, 1f to palette.bottom))
        // 2. Lumière de Lune en haut à droite, chaleur des réverbères en bas à gauche, horizon (crépuscule, aube)
        val moonK = SkyMath.illumination(moment.moonAge)
        drawRect(
            Brush.radialGradient(
                listOf(TColors.Ivoire.copy(alpha = 0.06f + 0.06f * moonK), Color.Transparent),
                center = Offset(w * 0.78f, -h * 0.08f), radius = max(w, h) * 0.62f,
            ),
        )
        drawRect(
            Brush.radialGradient(
                listOf(palette.glow.copy(alpha = palette.glowAlpha), Color.Transparent),
                center = Offset(w * 0.2f, h * 1.08f), radius = w * 1.05f,
            ),
        )

        // 3. Poussière de lumière (statique, pré-rendue) et Lune — parallaxe 2 dp
        val d = cache[0]?.takeIf { it.width == w.roundToInt() && it.height == h.roundToInt() }
            ?: renderDust(w.roundToInt(), h.roundToInt(), dp).also { cache[0] = it }
        drawImage(d, topLeft = Offset(px * 2 * dp, py * 2 * dp))
        if (lune) drawMoon(Offset(w - 49 * dp + px * 2 * dp, 70 * dp + py * 2 * dp), 15 * dp, moment.moonAge, palette.top)

        // 4. Lucioles lointaines (sprites) — parallaxe 3 dp
        for (f in flies) {
            val ph = 2 * PI.toFloat() * (t / f.driftPeriodMs + f.phase * 7f)
            val cx = f.x * w + sin(ph) * f.driftDp * dp + px * 3 * dp
            val cy = f.y * h + cos(ph * 0.8f) * f.driftDp * 0.6f * dp + py * 3 * dp
            val a = (f.alpha * SkyMath.flash(f, t) * (1f - 0.45f * palette.day)).coerceIn(0f, 1f)
            val r = f.radiusDp * dp
            drawImage(
                sprite, IntOffset.Zero, IntSize(sprite.width, sprite.height),
                IntOffset((cx - r).roundToInt(), (cy - r).roundToInt()), IntSize((2 * r).roundToInt(), (2 * r).roundToInt()),
                alpha = a,
            )
        }

        // 5. Toits de zinc en filigrane — parallaxe 5 dp
        if (toits != Toits.Aucun) {
            val rh = (260f * w / 412f)
            val rb = roofCache[0]?.takeIf { it.width == w.roundToInt() }
                ?: renderRoofs(w.roundToInt(), rh.roundToInt(), litSeed, winter).also { roofCache[0] = it }
            drawImage(rb, topLeft = Offset(px * 5 * dp, h - rb.height + py * 3 * dp), alpha = toits.alpha)
        }

        // 6. Reflets de Seine
        if (seine) drawSeine(t, dp)

        // 7. Pavés en éventail (texture à 3,5 %)
        if (paves) {
            val tl = cache[1] ?: paveTile(dp).also { cache[1] = it }
            drawRect(ShaderBrush(ImageShader(tl, TileMode.Repeated, TileMode.Repeated)), alpha = 0.035f)
        }

        // 8. Lueur au toucher : rayon 0 → 89 dp, opacité 0,18 → 0, 380 ms, ease-out
        for (g in glows) {
            val k = (t - g.t0) / GLOW_MS.toFloat()
            if (k < 0f || k >= 1f) continue
            val e = 1f - (1f - k).pow(3)
            val r = max(1f, 89 * dp * e)
            drawCircle(
                Brush.radialGradient(
                    listOf(TColors.Halo.copy(alpha = 0.18f * (1f - e)), TColors.HaloVert.copy(alpha = 0f)),
                    center = Offset(g.x, g.y), radius = r,
                ),
                radius = r, center = Offset(g.x, g.y),
            )
        }
    }
}

/** Lune du jour : halo, disque cendré à peine visible, partie éclairée (croissant ou gibbeuse) selon l'âge. */
private fun DrawScope.drawMoon(c: Offset, r: Float, age: Float, sky: Color) {
    val k = SkyMath.illumination(age)
    if (k < 0.03f) return
    drawCircle(Brush.radialGradient(listOf(TColors.Ivoire.copy(alpha = 0.07f * (0.4f + k)), Color.Transparent), c, r * 6f), r * 6f, c)
    drawCircle(Brush.radialGradient(listOf(TColors.Ivoire.copy(alpha = 0.22f * (0.5f + k)), Color.Transparent), c, r * 2.4f), r * 2.4f, c)
    drawCircle(lerp(sky, Color(0xFF1C2540), 0.65f), r, c)
    val lit = Color(0xFFEFE4BC)
    if (k > 0.97f) { drawCircle(lit, r, c); return }
    val rx = r * abs(1f - 2f * k)
    val disc = Rect(c.x - r, c.y - r, c.x + r, c.y + r)
    val ell = Rect(c.x - rx, c.y - r, c.x + rx, c.y + r)
    val p = Path().apply {
        moveTo(c.x, c.y - r)
        if (SkyMath.waxing(age)) {
            arcTo(disc, -90f, 180f, false)
            arcTo(ell, 90f, if (k < 0.5f) -180f else 180f, false)
        } else {
            arcTo(disc, -90f, -180f, false)
            arcTo(ell, 90f, if (k < 0.5f) 180f else -180f, false)
        }
        close()
    }
    drawPath(p, lit.copy(alpha = 0.92f))
}

/** Reflets dorés sur l'eau : 89 dp en bas, lignes fines masquées par une ellipse, légère houle. */
private fun DrawScope.drawSeine(t: Long, dp: Float) {
    val h = size.height; val w = size.width
    val top = h - 89 * dp
    drawRect(
        Brush.verticalGradient(listOf(Color(0x0005070D), Color(0xD905070D)), startY = top, endY = h),
        topLeft = Offset(0f, top), size = Size(w, 89 * dp),
    )
    drawRect(
        Brush.radialGradient(listOf(TColors.Or.copy(alpha = 0.10f), Color.Transparent), Offset(w * 0.7f, h), w * 0.42f),
        topLeft = Offset(0f, top), size = Size(w, 89 * dp),
    )
    var y = top + 21 * dp + 7 * dp
    var i = 0
    val cx = w * 0.68f
    while (y < h) {
        val vy = ((h - y) / (89 * dp * 0.8f)).coerceIn(0f, 1f)
        val span = w * 0.45f * kotlin.math.sqrt(max(0f, 1f - vy * vy))
        if (span > 2f) {
            val sway = sin(t / 1400f + i * 0.9f) * 3f * dp
            drawLine(
                Brush.horizontalGradient(
                    listOf(TColors.Or.copy(alpha = 0f), TColors.Or.copy(alpha = 0.09f), TColors.Or.copy(alpha = 0f)),
                    startX = cx - span + sway, endX = cx + span + sway,
                ),
                Offset(cx - span + sway, y), Offset(cx + span + sway, y), strokeWidth = dp,
            )
        }
        y += 8 * dp; i++
    }
}

private inline fun bitmap(w: Int, h: Int, crossinline block: DrawScope.() -> Unit): ImageBitmap {
    val bmp = ImageBitmap(max(1, w), max(1, h))
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, GCanvas(bmp), Size(w.toFloat(), h.toFloat())) { block() }
    return bmp
}

/** Sprite d'une luciole lointaine (bokeh doux + cœur chaud), dessiné une fois. */
private fun fireflySprite(density: Density): ImageBitmap {
    val s = (36 * density.density).roundToInt().coerceAtLeast(16)
    return bitmap(s, s) {
        val c = Offset(s / 2f, s / 2f)
        drawCircle(
            Brush.radialGradient(
                0f to Color(0x8CE0F296), 0.4f to Color(0x2EC6E07A), 1f to Color(0x0096CC5C),
                center = c, radius = s / 2f,
            ),
            s / 2f, c,
        )
        drawCircle(Color(0xB3FFFBE6), max(1f, s * 0.045f), c)
    }
}

/** Poussière de lumière, très discrète (jamais d'« étoiles » : des grains de lumière dans la nuit). */
private fun renderDust(w: Int, h: Int, dp: Float): ImageBitmap = bitmap(w, h) {
    val r = Random(23)
    repeat(46) {
        val x = r.nextFloat() * w
        val y = r.nextFloat() * h * 0.62f
        val a = (0.12f + 0.4f * r.nextFloat()) * (1f - y / (h * 0.8f))
        val s = listOf(0.5f, 0.6f, 0.7f, 0.9f)[r.nextInt(4)] * dp
        drawCircle(TColors.Ivoire.copy(alpha = a.coerceIn(0f, 1f)), s, Offset(x, y))
    }
}

/** Tuile de pavés en éventail (48 × 24 dp). */
private fun paveTile(dp: Float): ImageBitmap {
    val tw = (48 * dp).roundToInt(); val th = (24 * dp).roundToInt()
    return bitmap(tw, th) {
        scale(dp, dp, Offset.Zero) {
            val st = Stroke(0.6f)
            for ((ox, oy) in listOf(0f to 24f, 48f to 24f, 24f to 12f, 0f to 0f, 48f to 0f)) {
                for (rr in listOf(6f, 12f, 18f, 24f)) {
                    drawArc(Color(0xFF8A9AAE), 180f, 180f, false, Offset(ox - rr, oy - rr), Size(2 * rr, 2 * rr), style = st)
                }
            }
        }
    }
}

/**
 * Toits haussmanniens (port du générateur des maquettes, lucgen/assets.py) : rangée lointaine, mansardes de zinc,
 * lucarnes, cheminées, balcon filant, tour au loin. La forme est fixe (on la reconnaît) ; les fenêtres allumées
 * changent avec la graine du jour et l'heure. Hiver : zinc plus froid ; été : lumières plus chaudes.
 */
internal fun renderRoofs(wPx: Int, hPx: Int, litSeed: Long, winter: Float): ImageBitmap = bitmap(wPx, hPx) {
    val s = wPx / 412f
    val W = 412f; val H = 260f
    val cold = winter.coerceIn(-1f, 1f)
    val zincTop = lerp(Color(0xFF2A3446), if (cold > 0) Color(0xFF283650) else Color(0xFF2E3444), abs(cold) * 0.6f)
    val warm = lerp(Color(0xFFE8C77E), if (cold < 0) Color(0xFFF0BE6E) else Color(0xFFE6CF96), abs(cold) * 0.6f)
    val shape = Random(7)
    val lit = Random(litSeed)
    scale(s, s, Offset.Zero) {
        // Tour au loin, très discrète
        val tx = 318f; val base = H - 92f
        val tower = Path().apply {
            moveTo(tx - 22, base); cubicTo(tx - 12, base - 22, tx - 6, base - 50, tx - 3, base - 80)
            lineTo(tx - 1.4f, base - 104); lineTo(tx, base - 116); lineTo(tx + 1.4f, base - 104); lineTo(tx + 3, base - 80)
            cubicTo(tx + 6, base - 50, tx + 12, base - 22, tx + 22, base); lineTo(tx + 12, base)
            cubicTo(tx + 8, base - 14, tx - 8, base - 14, tx - 12, base); close()
        }
        drawPath(tower, Color(0xCC1B2436))
        drawRect(Color(0xCC1B2436), Offset(tx - 9, base - 31), Size(18f, 2f))
        drawRect(Color(0xCC1B2436), Offset(tx - 5, base - 62), Size(10f, 1.6f))
        drawCircle(warm.copy(alpha = 0.7f), 1.3f, Offset(tx, base - 118))
        // Rangée lointaine
        var x = -10f
        while (x < W) {
            val w = shape.nextInt(46, 81).toFloat(); val h = shape.nextInt(70, 111).toFloat(); val y = H - h
            val p = Path().apply { moveTo(x, H); lineTo(x, y + 14); lineTo(x + 6, y); lineTo(x + w - 6, y); lineTo(x + w, y + 14); lineTo(x + w, H); close() }
            drawPath(p, Brush.verticalGradient(listOf(Color(0xFF1A2232), Color(0xFF0A0F18)), startY = y, endY = H))
            repeat(shape.nextInt(0, 3)) {
                val cx = x + shape.nextInt(6, max(7, (w - 10).toInt()))
                drawRect(Color(0xFF141B28), Offset(cx, y - 9), Size(6f, 10f))
            }
            x += w
        }
        // Rangée proche : mansardes de zinc
        x = -6f
        while (x < W) {
            val w = shape.nextInt(64, 105).toFloat(); val h = shape.nextInt(40, 67).toFloat(); val y = H - h
            val slope = shape.nextInt(9, 15).toFloat()
            val p = Path().apply {
                moveTo(x, H); lineTo(x, y + slope); lineTo(x + slope * .55f, y); lineTo(x + w - slope * .55f, y); lineTo(x + w, y + slope); lineTo(x + w, H); close()
            }
            drawPath(p, Brush.verticalGradient(listOf(zincTop, Color(0xFF0E1420)), startY = y, endY = H))
            var k = x + 5
            while (k < x + w - 3) { drawLine(Color(0x8C3A475C), Offset(k, y + 2), Offset(k, y + slope + 6), 0.5f); k += 5 }
            drawLine(Color(0xB356667E), Offset(x + slope * .55f, y), Offset(x + w - slope * .55f, y), 0.8f)
            val n = shape.nextInt(2, 4); val step = w / (n + 1)
            for (i in 0 until n) {
                val cx = x + step * (i + 1); val ly = y + slope + 3
                val dormer = Path().apply {
                    moveTo(cx - 5, ly + 12); lineTo(cx - 5, ly + 3); quadraticTo(cx, ly - 3, cx + 5, ly + 3); lineTo(cx + 5, ly + 12); close()
                }
                drawPath(dormer, Color(0xFF202A3B))
                drawPath(dormer, Color(0xFF3E4C62), style = Stroke(0.6f))
                shape.nextFloat()
                if (lit.nextFloat() < 0.28f) {
                    drawCircle(Brush.radialGradient(listOf(warm.copy(alpha = 0.32f), warm.copy(alpha = 0f)), Offset(cx, ly + 7), 11f), 11f, Offset(cx, ly + 7))
                    drawRoundRect(warm.copy(alpha = 0.85f), Offset(cx - 3, ly + 3.5f), Size(6f, 7.5f), androidx.compose.ui.geometry.CornerRadius(2.6f))
                } else {
                    drawRoundRect(Color(0xFF0C111B), Offset(cx - 3, ly + 3.5f), Size(6f, 7.5f), androidx.compose.ui.geometry.CornerRadius(2.6f))
                }
            }
            repeat(shape.nextInt(1, 3)) {
                val cx = x + shape.nextInt(8, max(9, (w - 18).toInt())); val cw = shape.nextInt(10, 17); val ch = shape.nextInt(10, 17)
                drawRect(Color(0xFF1C2433), Offset(cx, y - ch), Size(cw.toFloat(), ch + 2f))
                for (j in 0 until cw / 4) drawRoundRect(Color(0xFF3B2F2C), Offset(cx + 1 + j * 4, y - ch - 5), Size(2.6f, 5f), androidx.compose.ui.geometry.CornerRadius(0.6f))
            }
            val fy = y + slope + 18
            if (fy < H) {
                drawRect(Brush.verticalGradient(listOf(Color(0xFF0B101A), Color(0xFF070A12)), startY = fy, endY = H), Offset(x, fy), Size(w, H - fy))
                drawLine(Color(0x9946546A), Offset(x, fy + 1), Offset(x + w, fy + 1), 0.6f)
                var b = x + 2
                while (b < x + w) { drawLine(Color(0xFF2C374A), Offset(b, fy + 1), Offset(b, fy + 5), 0.5f, StrokeCap.Butt); b += 3 }
                for (i in 0 until n) {
                    val cx = x + step * (i + 1)
                    shape.nextFloat()
                    if (lit.nextFloat() < 0.35f) {
                        drawRect(warm.copy(alpha = 0.55f), Offset(cx - 4, fy + 8), Size(8f, 14f))
                        drawCircle(Brush.radialGradient(listOf(warm.copy(alpha = 0.16f), warm.copy(alpha = 0f)), Offset(cx, fy + 15), 14f), 14f, Offset(cx, fy + 15))
                    } else {
                        drawRect(Color(0xFF0D131E), Offset(cx - 4, fy + 8), Size(8f, 14f))
                    }
                }
            }
            x += w
        }
    }
}
