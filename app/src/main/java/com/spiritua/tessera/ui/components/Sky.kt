package com.spiritua.tessera.ui.components

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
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
// Ciel vivant « Paris, ville lumière » : le ciel suit l'heure réelle (aube rose, jour bleu, soir doré, nuit étoilée)
// et la Lune calculée localement ; plus Paris s'allume, plus l'horizon se réchauffe. Le tableau de la ville et ses
// lumières sont dans Ville.kt. Une graine du jour (date + appareil) place 5 à 9 lucioles lointaines qui clignotent
// entre 0,4 et 1,2 Hz. Lueur au toucher, parallaxe désactivable.
// Performances : un seul Canvas, images et sprites décodés une fois, aucune couche floue animée, boucle d'images
// seulement quand l'écran est au premier plan. Tout s'arrête avec « Supprimer les animations ».
// =====================================================================================================

/** Instant du ciel : heure locale décimale, jour de l'année, âge de la Lune (jours), graine du jour. */
data class SkyMoment(val hour: Float, val dayOfYear: Int, val moonAge: Float, val seed: Long, val timeMs: Long = 4_200L, val attendues: Set<Int> = emptySet())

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

    /** Horloge (remplacée dans les tests). */
    internal var horloge: () -> Long = System::currentTimeMillis

    fun now(deviceSeed: Long, nowMs: Long = horloge(), tz: TimeZone = TimeZone.getDefault()): SkyMoment {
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
        var p = NIGHT
        for ((i, q) in listOf(DUSK, DAWN, DAY).withIndex()) if (w[i] > 0f) p = p.vers(q, w[i])
        // Pleine Lune : ciel un peu plus clair la nuit.
        val lift = 0.08f * smoothF((illumination(m.moonAge) - 0.6f) / 0.4f) * (1f - w[2])
        return p.copy(top = lerp(p.top, Color(0xFF33457A), lift), mid = lerp(p.mid, Color(0xFF33457A), lift * 0.7f))
    }

    private val NIGHT = SkyPalette(
        Color(0xFF0D1734), Color(0xFF2A2456), Color(0xFFB06F78), Color(0xFFF0A890), 0.62f, 1f, 0f, 0f, 0f, Color3(1f, 1f, 1f, 0f),
    )
    private val DUSK = SkyPalette(
        Color(0xFF232B58), Color(0xFF84507A), Color(0xFFEE9F5E), Color(0xFFFFC98A), 0.95f, 0.22f, 0f, 1f, 0.10f, Color3(1.5f, 1.2f, 1.04f, 4f),
    )
    private val DAWN = SkyPalette(
        Color(0xFF283668), Color(0xFF86699A), Color(0xFFEDAF98), Color(0xFFFFD9C4), 0.85f, 0.15f, 0f, 1f, 0.12f, Color3(1.5f, 1.34f, 1.32f, 5f),
    )
    private val DAY = SkyPalette(
        Color(0xFF235088), Color(0xFF4A82B8), Color(0xFFA9C8DE), Color(0xFFFFFFFF), 0.85f, 0f, 1f, 1f, 0.24f, Color3(2.1f, 1.95f, 1.72f, 9f),
    )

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

/**
 * Couleurs d'une heure. [chaud] : 1 si l'horizon garde toute sa couleur même ville éteinte (la nuit, il se réchauffe
 * avec les fenêtres). [voile] : assombrissement de base qui garde les textes clairs lisibles (fort en plein jour).
 */
data class SkyPalette(
    val top: Color, val mid: Color, val horizon: Color, val nuage: Color, val nuageAlpha: Float, val etoiles: Float,
    val day: Float, val chaud: Float, val voile: Float, val ville: Color3,
) {
    fun vers(o: SkyPalette, k: Float): SkyPalette {
        fun f(a: Float, b: Float) = a + (b - a) * k
        return SkyPalette(
            lerp(top, o.top, k), lerp(mid, o.mid, k), lerp(horizon, o.horizon, k), lerp(nuage, o.nuage, k), f(nuageAlpha, o.nuageAlpha),
            f(etoiles, o.etoiles), f(day, o.day), f(chaud, o.chaud), f(voile, o.voile), ville.vers(o.ville, k),
        )
    }
}

data class FarFirefly(
    val x: Float, val y: Float, val radiusDp: Float, val hz: Float, val phase: Float, val alpha: Float,
    val driftDp: Float, val driftPeriodMs: Float,
)

/**
 * Place de la ville : [Aucun] (vidéo), [Bas] (écrans de lecture et réglages, sous un voile), [Conversation] (voile
 * intermédiaire), [Haut] (accueil, liste des messages, connexion, appels : la ville en pleine lumière).
 */
enum class Toits(val voile: Float, val voileJour: Float) { Aucun(0f, 0f), Bas(0.46f, 0.56f), Conversation(0.34f, 0.50f), Haut(0f, 0.05f) }

private class Glow(val x: Float, val y: Float, val t0: Long)

private const val GLOW_MS = 380L

/** Graine propre à l'appareil (aléatoire, locale, jamais transmise). */
private fun deviceSeed(context: Context): Long = runCatching {
    val p = context.applicationContext.getSharedPreferences("ambiance", Context.MODE_PRIVATE)
    if (p.contains("graine")) p.getLong("graine", 7L) else Random.nextLong().also { p.edit().putLong("graine", it).apply() }
}.getOrDefault(7L)

/**
 * Fond vivant de toute l'appli. [toits] : place laissée à la ville ; [lune] : la Lune du jour en haut à droite ;
 * [proches] : montre les fenêtres des proches dont un message attend (jamais sur les écrans verrouillés).
 */
@Composable
fun SkyBackdrop(
    modifier: Modifier = Modifier,
    toits: Toits = Toits.Bas,
    lune: Boolean = true,
    proches: Boolean = true,
    /** Faux pendant un appel : décor immobile, toute la puissance va au son et à l'image. */
    anime: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val override = LocalSkyMoment.current
    val motionOk = motionAllowed() && override == null
    val vivant by ambianceState(Ambiance.livingSky)
    val living = vivant && anime && !VilleLumiere.couverte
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

    // Première ouverture du jour : la luciole fait sa ronde et allume les réverbères (l'écran reste utilisable).
    LaunchedEffect(motionOk, living, resumed) {
        if (motionOk && living && resumed && toits != Toits.Aucun) VilleLumiere.commencerRonde(context, SkyMath.weights(moment.hour, moment.dayOfYear)[2] < 0.3f)
    }
    val animate = motionOk && resumed && (living || glowing)
    LaunchedEffect(animate) {
        if (!animate) return@LaunchedEffect
        val t0 = withFrameNanos { it }
        val base = frame
        while (true) {
            withFrameNanos { now ->
                // 30 images par seconde suffisent au ciel ; plein rythme pour une lueur au toucher ou la ronde du soir.
                val f = base + (now - t0) / 1_000_000L
                if (f - frame >= 32 || glowing || VilleLumiere.ronde > 0L) frame = f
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
            SkyCanvas(palette, moment, flies, sprite, toits, lune, proches && override == null, !(motionOk && living), { frame }, glows, parallax)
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
    lune: Boolean,
    proches: Boolean,
    fige: Boolean,
    time: () -> Long,
    glows: List<Glow>,
    parallax: ParallaxState,
) {
    val density = LocalDensity.current
    val res = LocalContext.current.resources
    val cible = remember(moment) { VilleMath.ambiance(moment) }
    // Alerte du Guetteur : la nuit tombe d'un coup, puis se lève doucement (sans animation : immédiat).
    val eteinte = VilleLumiere.eteinte
    val sombre by animateFloatAsState(if (eteinte) 1f else 0f, if (fige) snap() else tween(if (eteinte) 160 else 900), label = "sombre")
    // Lus ici pour redessiner même quand le ciel est figé.
    val attendues = VilleLumiere.attendues
    val visites = VilleLumiere.visites.size
    // Cache d'image (pas d'état Compose : écrit pendant le dessin sans redemander de dessin).
    val cache = remember { arrayOfNulls<ImageBitmap>(1) }
    val plein = remember { FloatArray(2) }

    Canvas(Modifier.fillMaxSize()) {
        val w = size.width; val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas
        val t = time()
        val dp = density.density
        val px = parallax.x; val py = parallax.y

        // Le clavier réduit la page : la ville garde sa taille et sa place (dessinée sur la pleine hauteur connue).
        if (plein[0] != w) { plein[0] = w; plein[1] = 0f }
        if (h > plein[1]) plein[1] = h
        val c = VilleMath.cadre(w, plein[1]).also { VilleLumiere.cadre = it }
        val ville = toits != Toits.Aucun
        val part = if (ville) VilleLumiere.avancer(cible, proches && (attendues.isNotEmpty() || visites > 0), fige) else 0f

        // 1. Ciel : dégradé jusqu'à l'horizon du tableau ; la nuit, il se réchauffe avec la ville
        val hz = ((c.y + VilleMath.HORIZON * c.k) / h).coerceIn(0.2f, 1f)
        val chaleur = max(palette.chaud, 0.35f + 0.65f * (part * 1.5f).coerceAtMost(1f))
        val horizon = lerp(palette.mid, palette.horizon, chaleur)
        drawRect(
            Brush.verticalGradient(
                0f to palette.top, hz * 0.55f to palette.mid, hz * 0.82f to lerp(palette.mid, horizon, 0.45f), hz to horizon, 1f to horizon,
            ),
        )

        // 2. Étoiles (elles scintillent), nuages, Lune : parallaxe 2 dp
        if (palette.etoiles > 0.02f) {
            val d = cache[0]?.takeIf { it.width == w.roundToInt() && it.height == h.roundToInt() }
                ?: renderEtoiles(w.roundToInt(), h.roundToInt(), hz, dp).also { cache[0] = it }
            drawImage(d, topLeft = Offset(px * 2 * dp, py * 2 * dp), alpha = palette.etoiles)
            for (e in SCINTILLANTES) {
                val a = palette.etoiles * (0.55f + 0.45f * sin(t * e[3] + e[2]))
                drawCircle(Color(0xFFFFF1D2).copy(alpha = a.coerceIn(0f, 1f)), e[4] * dp, Offset(e[0] * w + px * 2 * dp, e[1] * hz * h + py * 2 * dp))
            }
            if (!fige) drawFilante(t, hz * h, dp, palette.etoiles)
        }
        if (lune) drawMoon(Offset(w - 49 * dp + px * 2 * dp, 70 * dp + py * 2 * dp), 15 * dp, moment.moonAge, palette.top)
        if (ville) drawNuages(DecorImages.nuages(res), c, palette.nuage, palette.nuageAlpha * 0.8f * (0.55f + 0.45f * chaleur), t)

        // 3. Lucioles lointaines (sprites) — parallaxe 3 dp
        for (f in flies) {
            val ph = 2 * PI.toFloat() * (t / f.driftPeriodMs + f.phase * 7f)
            val cx = f.x * w + sin(ph) * f.driftDp * dp + px * 3 * dp
            val cy = f.y * hz * h + cos(ph * 0.8f) * f.driftDp * 0.6f * dp + py * 3 * dp
            val a = (f.alpha * SkyMath.flash(f, t) * (1f - 0.8f * palette.day)).coerceIn(0f, 1f)
            val r = f.radiusDp * dp
            drawImage(
                sprite, IntOffset.Zero, IntSize(sprite.width, sprite.height),
                IntOffset((cx - r).roundToInt(), (cy - r).roundToInt()), IntSize((2 * r).roundToInt(), (2 * r).roundToInt()),
                alpha = a,
            )
        }

        // 4. Paris : la ville et ses lumières (parallaxe 4 dp), la ronde du soir, puis le voile de lecture
        if (ville) {
            translate(px * 4 * dp, py * 2 * dp) {
                drawVille(DecorImages, res, c, palette.ville, t, fige)
                if (!fige) drawRonde(sprite, c, dp)
            }
            // Bas de page fondu : la capsule de navigation et le champ de saisie restent nets.
            drawRect(Brush.verticalGradient(listOf(Color(0x0005070D), Color(0xB305070D)), startY = h * 0.86f, endY = h), Offset(0f, h * 0.86f), Size(w, h * 0.14f))
        }
        val base = toits.voile + (toits.voileJour - toits.voile) * max(palette.day, palette.voile * 2f).coerceAtMost(1f)
        drawVoile(base)
        // Titres en haut : un peu plus sombre quand le ciel est clair
        if (palette.voile > 0f) {
            drawRect(Brush.verticalGradient(listOf(Color(0xFF05070D).copy(alpha = palette.voile * 1.5f), Color(0x0005070D)), endY = h * 0.42f), size = Size(w, h * 0.42f))
        }
        if (sombre > 0.01f) drawVoile(0.62f * sombre)

        // 5. Lueur au toucher : rayon 0 → 89 dp, opacité 0,18 → 0, 380 ms, ease-out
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

/** Étoiles fixes de la nuit de Paris (pré-rendues). */
private fun renderEtoiles(w: Int, h: Int, hz: Float, dp: Float): ImageBitmap = bitmap(w, h) {
    val r = Random(23)
    repeat(120) {
        val y = r.nextFloat() * hz * 0.9f
        val a = (0.25f + 0.65f * r.nextFloat()) * (1f - y / hz)
        val s = (0.45f + 0.75f * r.nextFloat().pow(3)) * dp
        drawCircle((if (r.nextInt(4) == 0) Color(0xFFFFE3B0) else Color(0xFFDCE8FF)).copy(alpha = a.coerceIn(0f, 1f)), s, Offset(r.nextFloat() * w, y * h))
    }
}

/** Étoiles qui scintillent : x, y (part du ciel), phase, vitesse, rayon (dp). */
private val SCINTILLANTES: List<FloatArray> = Random(5).let { r ->
    List(16) { floatArrayOf(r.nextFloat(), 0.04f + 0.7f * r.nextFloat(), 6.3f * r.nextFloat(), 0.0007f + 0.0016f * r.nextFloat(), 0.8f + 0.7f * r.nextFloat()) }
}

/** Une étoile filante, rare (toutes les 40 s environ). */
private fun DrawScope.drawFilante(t: Long, ciel: Float, dp: Float, force: Float) {
    val c = (t + 25_000L) % 41_000L
    if (c >= 900L) return
    val u = c / 900f; val n = ((t + 25_000L) / 41_000L).toInt()
    val x = size.width * (0.95f - 0.12f * (n % 4) - 0.45f * u); val y = ciel * (0.34f + 0.07f * (n % 3) + 0.10f * u)
    val q = Offset(x + 62 * dp, y - 20 * dp)
    drawLine(Brush.linearGradient(listOf(Color(0xFFFFF6DC).copy(alpha = force * sin(u * PI.toFloat())), Color(0x00FFF6DC)), Offset(x, y), q), Offset(x, y), q, 1.4f * dp, StrokeCap.Round)
}
