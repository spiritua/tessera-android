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
fun PuzzleCanvas(engine: PuzzleEngine, animKey: Any?, modifier: Modifier = Modifier, onRevealed: () -> Unit = {}) {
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
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull() ?: break
                    if (!change.pressed) break
                    engine.peekMove(change.position.x * k, change.position.y * k)
                    change.consume()
                    frame++
                }
                engine.peekEnd()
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
