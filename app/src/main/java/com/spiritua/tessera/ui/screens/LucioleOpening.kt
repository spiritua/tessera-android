package com.spiritua.tessera.ui.screens

import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.LucioleMark
import com.spiritua.tessera.ui.components.LucioleRenderer
import com.spiritua.tessera.ui.components.easeInOutCubic
import com.spiritua.tessera.ui.components.easeOutCubic
import com.spiritua.tessera.ui.components.lerp
import com.spiritua.tessera.ui.components.smooth
import com.spiritua.tessera.ui.components.withNativeCanvas
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.sin

/** Minutage de l'ouverture (ms), identique au moteur de référence qui a produit la vidéo d'aperçu. */
private object OT {
    const val DIM_END = 260f
    const val ENTRY0 = 140f
    const val ENTRY1 = 440f
    const val TRACE0 = 440f
    const val TRACE1 = 1400f
    const val SETTLE1 = 1560f
    const val P1 = 1440f
    const val P2 = 1650f
    const val PULSE = 170f
    const val WORD0 = 1620f
    const val WORD1 = 1980f
    const val END = 2150f
}

/** Taille du canevas : celle de l'icône du splash Android 12+ (288 dp, viewport 108) → enchaînement sans saut. */
private val SPLASH_ICON = 288.dp

/**
 * Animation d'ouverture Luciole (2,15 s) : le logo du splash s'éteint, la luciole entre, sa traînée trace la
 * bulle puis le combiné (queue légèrement estompée), la lanterne envoie deux éclats (un signal codé), puis
 * « Luciole » apparaît en Instrument Serif.
 * - Un toucher la passe à tout moment.
 * - « Supprimer les animations » (échelle d'animation à 0) : image finale immédiate.
 */
@Composable
fun LucioleOpening(onDone: () -> Unit) {
    val context = LocalContext.current
    val reduceMotion = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    // Android 12+ : le splash système affiche le logo statique ; l'animation part de ce même logo.
    val fromSplash = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    var t by remember { mutableFloatStateOf(if (reduceMotion) OT.END else 0f) }
    val finish = rememberUpdatedState(onDone)
    val done = remember { booleanArrayOf(false) }
    fun end() { if (!done[0]) { done[0] = true; finish.value() } }

    LaunchedEffect(Unit) {
        if (reduceMotion) { delay(400); end(); return@LaunchedEffect }
        val start = withFrameNanos { it }
        while (t < OT.END) {
            val now = withFrameNanos { it }
            t = (now - start) / 1_000_000f
        }
        end()
    }

    val sidePx = with(LocalDensity.current) { SPLASH_ICON.toPx() }
    val r = remember(sidePx) { LucioleRenderer(sidePx) }

    Backdrop(Modifier.pointerInput(Unit) { detectTapGestures { end() } }.semantics { contentDescription = "Luciole" }) {
        Canvas(Modifier.size(SPLASH_ICON).align(Alignment.Center)) {
            withNativeCanvas { c -> drawOpeningFrame(c, r, t, fromSplash) }
        }
        Text(
            "Luciole",
            style = TType.Display.copy(fontSize = 44.sp, lineHeight = 50.sp, color = TColors.Text),
            modifier = Modifier.align(Alignment.Center).graphicsLayer {
                val w = easeOutCubic((t - OT.WORD0) / (OT.WORD1 - OT.WORD0))
                alpha = w
                translationY = (111.dp + 10.dp * (1f - w)).toPx()
            },
        )
    }
}

private fun bump(x: Float) = if (x > 0f && x < 1f) sin(PI.toFloat() * x) else 0f

/** Une image de l'animation au temps [t] (ms). Même logique que L.frame du moteur de référence. */
private fun drawOpeningFrame(c: android.graphics.Canvas, r: LucioleRenderer, t: Float, fromSplash: Boolean) {
    val ghost = if (fromSplash) (if (t < OT.DIM_END) lerp(1f, LucioleMark.GHOST, easeOutCubic(t / OT.DIM_END)) else LucioleMark.GHOST) else LucioleMark.GHOST
    val ghostFly = if (fromSplash) max(0f, 1f - t / OT.DIM_END) else 0f
    val head = easeInOutCubic((t - OT.TRACE0) / (OT.TRACE1 - OT.TRACE0))
    val settle = easeOutCubic((t - OT.TRACE1) / (OT.SETTLE1 - OT.TRACE1))
    val fadeMin = lerp(LucioleMark.FADE_MIN, 1f, settle)
    val entry = when { t < OT.ENTRY0 -> -1f; t < OT.ENTRY1 -> (t - OT.ENTRY0) / (OT.ENTRY1 - OT.ENTRY0); else -> 2f }
    val pulse = bump((t - OT.P1) / OT.PULSE) + bump((t - OT.P2) / OT.PULSE)

    // fantôme : le logo du splash qui s'éteint, puis reste en filigrane jusqu'à la fin du tracé
    if (ghost > 0f && fadeMin < 1f) {
        val a = ghost * (1f - smooth((t - OT.TRACE1) / 160f))
        if (a > 0f) r.drawTrail(c, 1f, alpha = a, glow = ghost > 0.3f, hotCore = false)
    }
    if (ghostFly > 0f) r.drawFireflyAt(c, r.posX(1f), r.posY(1f), LucioleMark.END_ANGLE, LucioleMark.LIFT, alpha = ghostFly)

    if (entry in 0f..1f) {
        // entrée : vol (Bézier quadratique) depuis le bas-gauche jusqu'à la pointe de la queue
        val u = easeOutCubic(entry)
        val k = r.unit
        val p0x = -24f * k; val p0y = 128f * k; val p1x = 6f * k; val p1y = 96f * k
        val p2x = r.posX(0f); val p2y = r.posY(0f)
        val bx = (1 - u) * (1 - u) * p0x + 2 * (1 - u) * u * p1x + u * u * p2x
        val by = (1 - u) * (1 - u) * p0y + 2 * (1 - u) * u * p1y + u * u * p2y
        val tx = 2 * (1 - u) * (p1x - p0x) + 2 * u * (p2x - p1x)
        val ty = 2 * (1 - u) * (p1y - p0y) + 2 * u * (p2y - p1y)
        r.drawFireflyAt(c, bx, by, atan2(ty, tx), 0f, alpha = smooth(entry * 3f))
    } else if (entry > 1f) {
        if (head > 0f) r.drawTrail(c, head, fadeMin = fadeMin)
        r.drawFireflyAt(c, r.posX(head), r.posY(head), r.angle(head), LucioleMark.LIFT * settle, pulse = pulse)
    }
}
