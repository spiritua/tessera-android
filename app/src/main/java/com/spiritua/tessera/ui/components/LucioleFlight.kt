package com.spiritua.tessera.ui.components

import android.content.Context
import android.content.SharedPreferences
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import com.spiritua.tessera.ui.theme.Ambiance
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.TimeZone
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

// =====================================================================================================
// « Nuit de Paris » B1 : l'envoi (la bulle se scelle d'or, une luciole l'emporte), l'essaim d'un proche et la
// luciole dorée rare. Planche « Principes » : la règle du pic et de la fin, des surprises rares et douces,
// l'essaim d'un proche (il ne s'éteint jamais, ne se compare pas). Vocabulaire : lucioles, jamais d'étoiles.
// =====================================================================================================

/** Règles pures (testées en JVM) : luciole dorée et luciole de l'essaim. */
object EssaimRules {
    /** Environ un envoi sur quarante. */
    const val GOLD_ODDS = 40L

    /** Numéro du jour local (change à minuit, heure du téléphone). */
    fun dayIndex(epochMs: Long, tz: TimeZone = TimeZone.getDefault()): Long = Math.floorDiv(epochMs + tz.getOffset(epochMs), 86_400_000L)

    /**
     * Luciole dorée : environ un envoi sur quarante, au plus une par jour, jamais annoncée ni comptée.
     * Déterministe : même graine (par installation), même jour, même rang d'envoi → même réponse.
     */
    fun isGolden(seed: Long, day: Long, sendIndex: Int, goldAlreadyToday: Boolean): Boolean {
        if (goldAlreadyToday) return false
        val h = mix64(seed xor mix64(day * -0x61c8864680b583ebL) xor (sendIndex.toLong() * 0x2545F4914F6CDD1DL))
        return java.lang.Long.remainderUnsigned(h, GOLD_ODDS) == 0L
    }

    /** SplitMix64 (finaliseur). */
    fun mix64(z0: Long): Long {
        var z = z0
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        return z xor (z ushr 31)
    }

    /**
     * Une luciole de plus dans l'essaim d'un proche : au premier envoi du jour vers une personne qui vous a écrit
     * (ses messages ont moins de 24 h). Une par jour au plus : l'essaim grandit doucement, il ne s'éteint jamais.
     */
    fun earnsLuciole(lastEarnedDay: Long, today: Long, peerWroteRecently: Boolean): Boolean = peerWroteRecently && lastEarnedDay != today
}

/**
 * Essaim de chaque proche (compteur local) et tirage de la luciole dorée. Préférences d'affichage dédiées, rien de
 * sensible : l'identifiant du proche n'y figure jamais en clair (empreinte SHA-256 tronquée).
 */
object Essaim {
    private const val PREFS = "essaim"
    private const val K_SEED = "graine"
    private const val K_DAY = "jour"
    private const val K_SENDS = "envois"
    private const val K_GOLD = "doree"
    private const val K_LAST = "dernier"
    private const val K_LAST_DAY = "dernierJour"

    @Volatile private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs != null) return
        synchronized(this) {
            if (prefs == null) prefs = runCatching { (context.applicationContext ?: context).getSharedPreferences(PREFS, Context.MODE_PRIVATE) }.getOrNull()
        }
    }

    /** Empreinte stable et non réversible de l'identifiant d'un proche. */
    fun keyOf(linkId: String): String {
        val d = MessageDigest.getInstance("SHA-256").digest("luciole.essaim:$linkId".toByteArray(Charsets.UTF_8))
        return d.take(12).joinToString("") { "%02x".format(it) }
    }

    fun count(linkId: String): Int = prefs?.getInt("n_" + keyOf(linkId), 0) ?: 0

    class Latest(val key: String, val count: Int)

    /** Dernière luciole gagnée, si c'était aujourd'hui (sinon rien : pas de rappel, pas de série à entretenir). */
    fun latestToday(nowMs: Long = System.currentTimeMillis()): Latest? {
        val p = prefs ?: return null
        val key = p.getString(K_LAST, null) ?: return null
        if (p.getLong(K_LAST_DAY, Long.MIN_VALUE) != EssaimRules.dayIndex(nowMs)) return null
        return Latest(key, p.getInt("n_$key", 0))
    }

    /**
     * Envoi réussi vers [linkId] : met l'essaim à jour et renvoie vrai si la luciole qui emporte ce message est dorée.
     */
    fun onSent(linkId: String, peerWroteRecently: Boolean, nowMs: Long = System.currentTimeMillis()): Boolean {
        val p = prefs ?: return false
        synchronized(this) {
            val today = EssaimRules.dayIndex(nowMs)
            val e = p.edit()
            var seed = p.getLong(K_SEED, 0L)
            if (seed == 0L) { seed = SecureRandom().nextLong() or 1L; e.putLong(K_SEED, seed) }
            val sameDay = p.getLong(K_DAY, Long.MIN_VALUE) == today
            val sends = if (sameDay) p.getInt(K_SENDS, 0) else 0
            val goldUsed = sameDay && p.getBoolean(K_GOLD, false)
            val golden = EssaimRules.isGolden(seed, today, sends, goldUsed)
            e.putLong(K_DAY, today).putInt(K_SENDS, sends + 1).putBoolean(K_GOLD, goldUsed || golden)
            val key = keyOf(linkId)
            if (EssaimRules.earnsLuciole(p.getLong("d_$key", Long.MIN_VALUE), today, peerWroteRecently)) {
                e.putInt("n_$key", p.getInt("n_$key", 0) + 1).putLong("d_$key", today).putString(K_LAST, key).putLong(K_LAST_DAY, today)
            }
            e.apply()
            return golden
        }
    }
}

// ------------------------------------------------------------------------------------------------- Le vol

/** Minutage de l'envoi (planche « Mouvement ») : 200 ms de scellé (ressort), 900 ms de vol, trace éteinte en 1,3 s. */
object EnvoiTiming {
    const val SEAL_MS = 200f
    const val FLY_MS = 900f
    const val FADE_MS = 1300f
    const val ARRIVAL_MS = SEAL_MS + FLY_MS
    const val TOTAL_MS = ARRIVAL_MS + FADE_MS
}

/** Une luciole qui emporte un message : point de départ (pixels, repère de la couche) et couleur. */
class Flight(
    val id: Long, val start: Offset, val golden: Boolean,
    /** Fenêtre d'où part la luciole (message reçu) : remplace [start]. */
    val depuis: Int? = null,
    /** Fenêtre où elle porte le message (message envoyé). */
    val vers: Int? = null,
    /** Point d'arrivée (message reçu : la fenêtre du proche dans la liste). */
    val arrivee: Offset? = null,
)

/** Taille d'une unité du repère de la marque pour le vol (1 unité = 1,8 dp) : trait de 0,5 à 2,2 dp, luciole de 11 dp. */
private const val UNIT_DP = 1.8f

/** Courbe de Bézier du vol, du haut de la bulle vers le coin haut droit (hors écran), échantillonnée à pas constant. */
internal fun flightTrack(start: Offset, widthPx: Float, unitPx: Float, end: Offset? = null): Track {
    val sx = start.x / unitPx; val sy = start.y / unitPx
    // sortie par le bord droit, un peu plus haut (comme le chemin de la planche : M30 70 C70 60 90 20 140 22 s50-14 60-22)
    val ex = end?.let { it.x / unitPx } ?: (widthPx / unitPx + 8f)
    val ey = end?.let { it.y / unitPx } ?: (sy - 62f)
    val dx = ex - sx; val dy = ey - sy
    // Vers une fenêtre : la luciole monte d'abord au-dessus des toits, puis redescend s'y poser.
    val haut = kotlin.math.min(sy, ey) - 26f
    val p = if (end != null) arrayOf(floatArrayOf(sx, sy), floatArrayOf(sx + 0.10f * dx, haut), floatArrayOf(sx + 0.80f * dx, haut), floatArrayOf(ex, ey))
    else arrayOf(floatArrayOf(sx, sy), floatArrayOf(sx + 0.25f * dx, sy + 0.12f * dy), floatArrayOf(sx + 0.42f * dx, sy + 0.82f * dy), floatArrayOf(ex, ey))
    val m = 240
    val bx = FloatArray(m); val by = FloatArray(m); val acc = FloatArray(m)
    for (i in 0 until m) {
        val u = i / (m - 1f); val q = 1 - u
        bx[i] = q * q * q * p[0][0] + 3 * q * q * u * p[1][0] + 3 * q * u * u * p[2][0] + u * u * u * p[3][0]
        by[i] = q * q * q * p[0][1] + 3 * q * q * u * p[1][1] + 3 * q * u * u * p[2][1] + u * u * u * p[3][1]
        if (i > 0) acc[i] = acc[i - 1] + hypot(bx[i] - bx[i - 1], by[i] - by[i - 1])
    }
    val len = acc[m - 1].coerceAtLeast(1f)
    val n = (len / LucioleMark.DS).toInt().coerceIn(8, 4000) + 1
    val ds = len / (n - 1)
    val px = FloatArray(n); val py = FloatArray(n)
    var j = 0
    for (i in 0 until n) {
        val s = i * ds
        while (j < m - 2 && acc[j + 1] < s) j++
        val f = ((s - acc[j]) / (acc[j + 1] - acc[j]).coerceAtLeast(1e-4f)).coerceIn(0f, 1f)
        px[i] = bx[j] + (bx[j + 1] - bx[j]) * f
        py[i] = by[j] + (by[j + 1] - by[j]) * f
    }
    return Track(px, py, ds, false)
}

/**
 * La traînée est composée en mode additif sur le ciel : seule la lumière s'ajoute (les passages sombres du moteur,
 * prévus pour un fond de nuit uni, disparaissent au lieu de faire un trait sombre sur les toits ou les bulles).
 */
private val ADD_PAINT = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD) }

/** Teinte dorée de la luciole rare : luminance vers l'or réverbère, un quart de la couleur d'origine gardée. */
private val GOLD_PAINT = Paint().apply {
    xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
    colorFilter = ColorMatrixColorFilter(
        ColorMatrix(
            floatArrayOf(
                0.493f, 0.478f, 0.089f, 0f, 0f,
                0.207f, 0.657f, 0.076f, 0f, 0f,
                0.140f, 0.274f, 0.301f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f,
            ),
        ),
    )
}

private fun easeInOutCubic(x: Float): Float { val c = clamp01(x); return if (c < 0.5f) 4 * c * c * c else 1 - (-2 * c + 2).let { it * it * it } / 2 }

/** Une image du vol au temps [t] (ms depuis le scellé). Moteur de LucioleOpening : traînée pulsée, luciole en vol. */
/** Lueur de la lanterne en vol (cœur chaud et halo, comme le point « luciole » de la planche) : sprite calculé une fois. */
private class FlightGlow {
    val sprite: Bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).also { b ->
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = RadialGradient(
            32f, 32f, 32f,
            intArrayOf(argb(1f, LucioleMark.HOT), argb(0.85f, LucioleMark.HOT), argb(0.45f, LucioleMark.HALO0), argb(0.12f, LucioleMark.HALO1), argb(0f, LucioleMark.HALO1)),
            floatArrayOf(0f, 0.07f, 0.16f, 0.45f, 1f), Shader.TileMode.CLAMP,
        )
        android.graphics.Canvas(b).drawRect(0f, 0f, 64f, 64f, p)
    }
    val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    val dst = RectF()
}

private fun drawFlightFrame(c: android.graphics.Canvas, r: LucioleRenderer, g: FlightGlow, tr: Track, hd: FloatArray, t: Float, unitPx: Float, golden: Boolean) {
    if (t < EnvoiTiming.SEAL_MS || t > EnvoiTiming.TOTAL_MS) return
    val h = easeInOutCubic((t - EnvoiTiming.SEAL_MS) / EnvoiTiming.FLY_MS)
    val gone = smooth((t - EnvoiTiming.ARRIVAL_MS) / EnvoiTiming.FADE_MS)
    val layer = c.saveLayer(null, if (golden) GOLD_PAINT else ADD_PAINT)
    c.scale(unitPx, unitPx)
    r.drawTrail(c, tr, h, amp = 1f, low = 0.32f, floor = 0.12f, tau = 0.38f, gone = gone)
    if (h < 1f) {
        r.head(tr, h, 1f, hd)
        val a = smooth((t - EnvoiTiming.SEAL_MS) / 90f)
        val lantern = min(1.3f, 0.45f + 0.85f * hd[3])
        val rad = 6.5f * (0.8f + 0.2f * lantern)
        g.dst.set(hd[0] - rad, hd[1] - rad, hd[0] + rad, hd[1] + rad)
        g.paint.alpha = (255f * a * (0.7f + 0.3f * lantern / 1.3f)).toInt().coerceIn(0, 255)
        c.drawBitmap(g.sprite, null, g.dst, g.paint)
        r.drawFireflyAtLantern(c, hd[0], hd[1], hd[2] + 0.06f * sin(t * 0.013f), 0f, t, lantern, alpha = a)
    }
    c.restoreToCount(layer)
}

private fun piste(f: Flight, w: Float, h: Float, unitPx: Float): Track {
    val c = VilleLumiere.cadre ?: VilleMath.cadre(w, h)
    return flightTrack(f.depuis?.let { c.lumiere(it) } ?: f.start, w, unitPx, f.vers?.let { c.lumiere(it) } ?: f.arrivee)
}

/**
 * Couche du vol d'envoi, plein écran, au-dessus de la conversation. [frameMs] fige une image (captures) ;
 * sinon l'animation part à l'apparition de [flight] et appelle [onDone] à la fin. Vibration « soft » à l'arrivée
 * (réglage Ambiance → Vibrations). Ne pas l'afficher si « Supprimer les animations » est actif.
 */
@Composable
fun LucioleFlightLayer(flight: Flight?, onDone: (Flight) -> Unit, modifier: Modifier = Modifier, frameMs: Float? = null) {
    if (flight == null) return
    val view = LocalView.current
    val unitPx = with(LocalDensity.current) { UNIT_DP * density }
    val r = remember { LucioleRenderer() }
    val hd = remember { FloatArray(4) }
    val glow = remember { FlightGlow() }
    var t by remember(flight.id) { mutableFloatStateOf(frameMs ?: 0f) }
    val done = rememberUpdatedState(onDone)
    if (frameMs == null) {
        LaunchedEffect(flight.id) {
            val start = withFrameNanos { it }
            var arrived = false
            while (t < EnvoiTiming.TOTAL_MS) {
                t = (withFrameNanos { it } - start) / 1_000_000f + EnvoiTiming.SEAL_MS
                if (!arrived && t >= EnvoiTiming.ARRIVAL_MS) {
                    arrived = true
                    flight.vers?.let { VilleLumiere.visiter(it) }
                    Ambiance.soft(view)
                }
            }
            done.value(flight)
        }
    }
    val trackHolder = remember(flight.id) { arrayOfNulls<Track>(1) }
    Canvas(modifier.fillMaxSize()) {
        val tr = trackHolder[0] ?: piste(flight, size.width, size.height, unitPx).also { trackHolder[0] = it }
        withNativeCanvas { c -> drawFlightFrame(c, r, glow, tr, hd, t, unitPx, flight.golden) }
    }
}
