package com.spiritua.tessera.ui.screens

import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.spiritua.tessera.R
import com.spiritua.tessera.ui.components.LucioleMark
import com.spiritua.tessera.ui.components.LucioleRenderer
import com.spiritua.tessera.ui.components.VilleLumiere
import com.spiritua.tessera.ui.components.bump
import com.spiritua.tessera.ui.components.clamp01
import com.spiritua.tessera.ui.components.easeOutCubic
import com.spiritua.tessera.ui.components.inViewport108
import com.spiritua.tessera.ui.components.lerp
import com.spiritua.tessera.ui.components.smooth
import com.spiritua.tessera.ui.components.withNativeCanvas
import kotlinx.coroutines.delay
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** Minutage de l'ouverture (ms), identique à L.T du moteur de référence (docs/marque/luciole.js). */
private object OT {
    const val DIM1 = 320f
    const val ENTRY0 = 100f
    const val ENTRY1 = 520f
    const val TRACE0 = 520f
    const val TRACE1 = 1640f
    const val LAND1 = 1860f
    const val DAMP1 = 2020f
    const val P1 = 1900f
    const val P2 = 2110f
    const val PULSE = 150f
    const val END = 2540f
}

/** Taille du carré du logo : celle de l'icône du splash Android 12+ (288 dp, viewport 108) → enchaînement sans saut. */
private val SPLASH_ICON = 288.dp

/** Cormorant Garamond Regular (OFL), embarquée dans res/font : aucun téléchargement. */
private val Garamond = FontFamily(Font(R.font.cormorant_garamond_regular, FontWeight.Normal))
private val WORD_IVORY = intArrayOf(246, 238, 200)
private val WORD_DIM = intArrayOf(150, 160, 92)

/**
 * Ouverture Luzelle (2,54 s), « photo en pose longue d'une luciole la nuit » : le logo du splash s'efface, une
 * luciole entre par le bas (un éclat qui s'éteint), sa trace lumineuse dessine la bulle puis le combiné avec un vol
 * naturel (vitesse variable, micro-oscillations), elle se pose, la lanterne envoie deux éclats et « Luzelle »
 * s'allume à leur rythme. Fond de nuit avec quelques lucioles lointaines floues.
 * - Un toucher la passe à tout moment.
 * - « Supprimer les animations » (échelle d'animation à 0) : image finale immédiate.
 */
@Composable
fun LucioleOpening(onDone: () -> Unit) {
    val context = LocalContext.current
    val reduceMotion = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    // Android 12+ : le splash système affiche le logo fin (ic_splash_logo) ; l'animation part de cette image.
    val fromSplash = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    // Complète au premier lancement de la journée ; ensuite, seulement les deux éclats et le nom (0,75 s).
    val depart = remember { if (VilleLumiere.premiereOuverture(context)) 0f else 1_790f }
    var t by remember { mutableFloatStateOf(if (reduceMotion) OT.END else depart) }
    val finish = rememberUpdatedState(onDone)
    val done = remember { booleanArrayOf(false) }
    fun end() { if (!done[0]) { done[0] = true; finish.value() } }

    LaunchedEffect(Unit) {
        if (reduceMotion) { delay(400); end(); return@LaunchedEffect }
        val start = withFrameNanos { it }
        while (t < OT.END) {
            val now = withFrameNanos { it }
            t = depart + (now - start) / 1_000_000f
        }
        end()
    }

    val r = remember { LucioleRenderer() }
    val head = remember { FloatArray(4) }

    BoxWithConstraints(
        Modifier.fillMaxSize()
            .pointerInput(Unit) { detectTapGestures { end() } }
            .semantics { contentDescription = "Luzelle" },
    ) {
        val half = maxHeight / 2
        Canvas(Modifier.fillMaxSize()) {
            drawNight(t)
            val side = SPLASH_ICON.toPx()
            withNativeCanvas { c ->
                c.inViewport108(side, size.width / 2 - side / 2, size.height / 2 - side / 2) { drawOpeningFrame(it, r, head, t, fromSplash) }
            }
        }
        // « Luzelle » : s'allume avec les deux éclats, ivoire chaud teinté de la lueur, halo discret, lettres qui se resserrent.
        val w = wordLight(t)
        if (w.a > 0f) {
            val sp = lerp(0.16f, 0.07f, w.e)
            val k = min(1f, w.a + 0.15f * w.flash)
            val col = Color(
                (WORD_DIM[0] + (WORD_IVORY[0] - WORD_DIM[0]) * k) / 255f,
                (WORD_DIM[1] + (WORD_IVORY[1] - WORD_DIM[1]) * k) / 255f,
                (WORD_DIM[2] + (WORD_IVORY[2] - WORD_DIM[2]) * k) / 255f,
            )
            Text(
                "Luzelle",
                style = TextStyle(
                    fontFamily = Garamond, fontWeight = FontWeight.Normal, fontSize = 46.sp, letterSpacing = sp.em, color = col,
                    shadow = Shadow(
                        Color(224 / 255f, 242 / 255f, 150 / 255f, min(1f, 0.32f * w.a + 0.35f * w.flash)),
                        Offset.Zero, (10f + 8f * w.flash) * context.resources.displayMetrics.density,
                    ),
                ),
                modifier = Modifier.align(Alignment.TopCenter)
                    .offset(x = (46f * sp / 2f).dp, y = half + 94.dp + (4f * (1f - w.e)).dp)
                    .graphicsLayer { alpha = smooth(w.a * 1.8f) },
            )
        }
    }
}

private class WordLight(val a: Float, val flash: Float, val e: Float)

/** Allumage du mot (cf. L.wordLight) : un palier au premier éclat, la pleine lumière au second. */
private fun wordLight(t: Float) = WordLight(
    a = 0.5f * smooth((t - OT.P1 + 20f) / 190f) + 0.5f * smooth((t - OT.P2 + 10f) / 330f),
    flash = bump((t - OT.P1) / OT.PULSE) * 0.9f + bump((t - OT.P2) / OT.PULSE),
    e = easeOutCubic((t - OT.P1 + 20f) / 560f),
)

/** Lucioles lointaines (bokeh) : dx, dy depuis le centre (dp), rayon (dp), opacité max, période (ms), phase, dérive (dp/s). */
private val BOKEH = arrayOf(
    floatArrayOf(-150f, -330f, 15f, 0.16f, 2300f, 0.10f, 4f, -2f), floatArrayOf(138f, -250f, 9f, 0.12f, 1900f, 0.55f, -3f, 2f),
    floatArrayOf(-118f, 210f, 22f, 0.10f, 2700f, 0.32f, 3f, -3f), floatArrayOf(160f, 300f, 13f, 0.13f, 2100f, 0.80f, -2f, -2f),
    floatArrayOf(-30f, -420f, 7f, 0.10f, 1700f, 0.68f, 2f, 3f), floatArrayOf(70f, 400f, 28f, 0.07f, 3100f, 0.20f, -3f, 1f),
    floatArrayOf(-180f, 30f, 6f, 0.10f, 1500f, 0.45f, 2f, 2f),
)
private val HALO0 = Color(224 / 255f, 242 / 255f, 150 / 255f)
private val HALO1 = Color(150 / 255f, 204 / 255f, 92 / 255f)

/** Fond de nuit bleutée + bokeh (cf. L.backdrop). */
private fun DrawScope.drawNight(t: Float) {
    val dp = density
    drawRect(Brush.verticalGradient(listOf(Color(LucioleMark.NIGHT0), Color(LucioleMark.NIGHT1))))
    val cx = size.width / 2; val cy = size.height / 2
    drawRect(Brush.radialGradient(listOf(Color(120, 150, 110, (0.07f * 255).toInt()), Color(120, 150, 110, 0)), Offset(cx, cy), 260f * dp))
    val k = smooth((t - 80f) / 700f)
    if (k <= 0f) return
    for (b in BOKEH) {
        val f = (t / b[4] + b[5]) % 1f
        val fl = 0.18f + 0.82f * bump(f / 0.42f).pow(1.5f)
        val x = cx + (b[0] + b[6] * t / 1000f) * dp; val y = cy + (b[1] + b[7] * t / 1000f) * dp; val rad = b[2] * dp
        val a = b[3] * fl * k
        drawCircle(Brush.radialGradient(0f to HALO0.copy(alpha = a), 0.55f to HALO1.copy(alpha = a * 0.55f), 1f to HALO1.copy(alpha = 0f),
            center = Offset(x, y), radius = rad), rad, Offset(x, y))
    }
}

/** Une image du logo animé au temps [t] (ms), dans le repère 108 (cf. L.frame). */
private fun drawOpeningFrame(c: android.graphics.Canvas, r: LucioleRenderer, hd: FloatArray, t: Float, fromSplash: Boolean) {
    val ghost = if (fromSplash) 1f - smooth(t / OT.DIM1) else 0f
    val entry = (t - OT.ENTRY0) / (OT.ENTRY1 - OT.ENTRY0)
    val h = clamp01((t - OT.TRACE0) / (OT.TRACE1 - OT.TRACE0))
    val land = smooth((t - OT.TRACE1) / (OT.LAND1 - OT.TRACE1))
    val amp = 1f - smooth((t - OT.TRACE1 + 60f) / (OT.DAMP1 - OT.TRACE1 + 60f))
    val low = lerp(LucioleMark.LOW, LucioleMark.LOW_LOGO, smooth((t - OT.TRACE1) / (OT.DAMP1 - OT.TRACE1)))
    val floor = lerp(LucioleMark.FLOOR, 1f, smooth((t - OT.TRACE1 + 120f) / (OT.DAMP1 - OT.TRACE1 + 120f)))
    val pulse = bump((t - OT.P1) / OT.PULSE) + bump((t - OT.P2) / OT.PULSE)

    if (ghost > 0f) r.drawLogo(c, alpha = 0.85f * ghost)
    if (entry > 0f) {
        val he = easeOutCubic(min(1f, entry))
        val gone = if (entry > 1f) clamp01((t - OT.ENTRY1) / 380f) else 0f
        r.drawTrail(c, r.entry, min(1f, he), amp = 1.6f, low = 0f, floor = 0f, tau = 0.22f, gone = smooth(gone))
        if (entry <= 1f) {
            r.head(r.entry, he, 1.6f, hd)
            r.drawFireflyAtLantern(c, hd[0], hd[1], hd[2] + 0.06f * sin(t * 0.013f), 0f, t, 0.1f + 0.9f * hd[3], alpha = smooth(entry * 4f))
        }
    }
    if (entry > 1f) {
        val m = r.main
        r.drawTrail(c, m, h, amp = amp, low = low, floor = floor)
        r.head(m, h, amp, hd)
        val a = hd[2] + LucioleMark.REST_TURN * land + 0.07f * (1f - land) * sin(t * 0.017f + 1.0f)
        val lantern = if (h < 1f) 0.15f + 0.85f * hd[3] else lerp(0.15f + 0.85f * m.p[m.n - 1], 0.6f, land) + 0.4f * pulse
        r.drawFireflyAtLantern(c, hd[0], hd[1], a, land, t, min(1.3f, lantern))
    }
}
