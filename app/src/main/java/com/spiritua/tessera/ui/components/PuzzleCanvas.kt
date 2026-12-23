package com.spiritua.tessera.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import com.spiritua.tessera.puzzle.PuzzleEngine

/**
 * Affiche un [PuzzleEngine] (dessin natif android.graphics, mis à l'échelle de la vue).
 * [animKey] relance la boucle d'animation (ex. après un appel à reveal()).
 * Révélation sous le doigt quand engine.peekMode est actif.
 */
@Composable
fun PuzzleCanvas(
    engine: PuzzleEngine,
    animKey: Any?,
    modifier: Modifier = Modifier,
    onPeekFraction: (Float) -> Unit = {},
    onRevealed: () -> Unit = {},
) {
    var frame by remember { mutableIntStateOf(0) }

    LaunchedEffect(engine, animKey) {
        var notified = false
        while (true) {
            val nowMs = withFrameNanos { it / 1_000_000L }
            val running = engine.step(nowMs)
            frame++
            if (engine.state == PuzzleEngine.State.OPEN && !notified) {
                notified = true
                onRevealed()
            }
            if (!running) break
        }
    }

    Canvas(
        modifier.pointerInput(engine) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                if (!engine.peekMode || engine.state != PuzzleEngine.State.OPEN) return@awaitEachGesture
                val k = engine.width / size.width.toFloat()
                engine.peekStart(down.position.x * k, down.position.y * k)
                frame++
                val before = engine.peekFraction
                var lastSpan = 0f
                while (true) {
                    val event = awaitPointerEvent()
                    val pressed = event.changes.filter { it.pressed }
                    if (pressed.isEmpty()) break
                    if (pressed.size >= 2) {
                        // Pincement à deux doigts : agrandit ou réduit le cercle (30 % à 90 %).
                        val a = pressed[0].position
                        val b = pressed[1].position
                        val span = (a - b).getDistance()
                        if (lastSpan > 0f && span > 0f) engine.peekScale(span / lastSpan)
                        lastSpan = span
                        engine.peekMove((a.x + b.x) / 2f * k, (a.y + b.y) / 2f * k)
                    } else {
                        lastSpan = 0f
                        engine.peekMove(pressed[0].position.x * k, pressed[0].position.y * k)
                    }
                    event.changes.forEach { it.consume() }
                    frame++
                }
                engine.peekEnd()
                if (engine.peekFraction != before) onPeekFraction(engine.peekFraction)
                frame++
            }
        },
    ) {
        if (frame < 0) return@Canvas // lecture de [frame] : redessine à chaque image
        val scale = size.width / engine.width
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            native.save()
            native.scale(scale, scale)
            engine.draw(native)
            native.restore()
        }
    }
}
