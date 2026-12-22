package com.spiritua.tessera.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import com.spiritua.tessera.puzzle.PuzzleGeometry
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.random.Random

/**
 * Plateau du défi puzzle : pièces à tenons (même géométrie que le brouillage), à glisser au doigt,
 * aimantées près de leur place, à faire pivoter d'un toucher en difficile. L'image n'est dessinée
 * en entier qu'une fois toutes les pièces posées.
 */
class ChallengeBoard(private val image: Bitmap, cols: Int, rows: Int, val rotate: Boolean, seed: Long = Random.nextLong()) {
    val width = image.width.toFloat()
    val height = image.height.toFloat()
    private val geo = PuzzleGeometry(width, height, cols * rows, seed, forcedCols = cols, forcedRows = rows)
    val count = geo.count
    private val rnd = Random(seed xor 0x7E55E7A)
    private val sprites: Array<Bitmap>
    val x = FloatArray(count)
    val y = FloatArray(count)
    val rot = IntArray(count)
    val placed = BooleanArray(count)
    /** Ordre d'affichage (dernier = au-dessus). */
    val z = MutableList(count) { it }
    val snap = minOf(geo.cellW, geo.cellH) * 0.3f
    private val startedAt = SystemClock.elapsedRealtime()
    var solvedMs: Long = -1L
        private set

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val guide = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.2f; color = 0x29FFFFFF }

    init {
        val light = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.6f; color = 0x66FFFFFF }
        val dark = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 0.8f; color = 0x8C000000.toInt() }
        sprites = Array(count) { i ->
            val b = Bitmap.createBitmap(geo.slotW, geo.slotH, Bitmap.Config.ARGB_8888)
            val c = AndroidCanvas(b)
            c.translate(-geo.boxLeft(i), -geo.boxTop(i))
            c.save()
            c.clipPath(geo.paths[i])
            c.drawBitmap(image, 0f, 0f, paint)
            c.restore()
            c.drawPath(geo.paths[i], light)
            c.drawPath(geo.paths[i], dark)
            b
        }
        for (i in 0 until count) {
            x[i] = geo.slotW / 2f + rnd.nextFloat() * (width - geo.slotW).coerceAtLeast(1f)
            y[i] = geo.slotH / 2f + rnd.nextFloat() * (height - geo.slotH).coerceAtLeast(1f)
            rot[i] = if (rotate) 90 * rnd.nextInt(4) else 0
        }
        z.shuffle(rnd)
    }

    val placedCount: Int get() = placed.count { it }
    val solved: Boolean get() = placedCount == count

    /** Pièce libre la plus haute sous le point (coordonnées image), ou -1. */
    fun hit(px: Float, py: Float): Int {
        for (k in z.indices.reversed()) {
            val i = z[k]
            if (placed[i]) continue
            val sideways = rot[i] % 180 != 0
            val hw = (if (sideways) geo.cellH else geo.cellW) / 2f + geo.margin * 0.4f
            val hh = (if (sideways) geo.cellW else geo.cellH) / 2f + geo.margin * 0.4f
            if (abs(px - x[i]) <= hw && abs(py - y[i]) <= hh) return i
        }
        return -1
    }

    fun lift(i: Int) {
        z.remove(i)
        z.add(i)
    }

    fun move(i: Int, dx: Float, dy: Float) {
        x[i] = (x[i] + dx).coerceIn(0f, width)
        y[i] = (y[i] + dy).coerceIn(0f, height)
    }

    /** Relâchement : pivot (toucher sans glisser) puis aimantation. @return true si la pièce s'est posée. */
    fun drop(i: Int, tapped: Boolean): Boolean {
        if (tapped && rotate) rot[i] = (rot[i] + 90) % 360
        if (rot[i] == 0 && abs(x[i] - geo.homeX(i)) < snap && abs(y[i] - geo.homeY(i)) < snap) {
            x[i] = geo.homeX(i)
            y[i] = geo.homeY(i)
            placed[i] = true
            z.remove(i)
            z.add(0, i)
            if (solved && solvedMs < 0) solvedMs = SystemClock.elapsedRealtime() - startedAt
            return true
        }
        return false
    }

    fun draw(canvas: AndroidCanvas, scale: Float, showImage: Boolean) {
        canvas.save()
        canvas.scale(scale, scale)
        if (showImage) {
            canvas.drawBitmap(image, 0f, 0f, paint)
        } else {
            for (p in geo.paths) canvas.drawPath(p, guide)
            for (i in z) {
                canvas.save()
                canvas.translate(x[i], y[i])
                canvas.rotate(rot[i].toFloat())
                canvas.drawBitmap(sprites[i], -geo.slotW / 2f, -geo.slotH / 2f, paint)
                canvas.restore()
            }
        }
        canvas.restore()
    }

    /** Efface l'image et les pièces de la mémoire. */
    fun release() {
        sprites.forEach { if (!it.isRecycled) it.recycle() }
        if (!image.isRecycled) image.recycle()
    }
}

@Composable
fun ChallengeBoardView(
    board: ChallengeBoard,
    showImage: Boolean,
    modifier: Modifier = Modifier,
    onProgress: (Int, Int) -> Unit = { _, _ -> },
    onSolved: (Long) -> Unit = {},
) {
    var tick by remember(board) { mutableIntStateOf(0) }
    DisposableEffect(board) { onDispose { board.release() } }
    Canvas(
        modifier
            .aspectRatio(board.width / board.height)
            .pointerInput(board) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    if (board.solved) return@awaitEachGesture
                    val scale = size.width / board.width
                    val i = board.hit(down.position.x / scale, down.position.y / scale)
                    if (i < 0) return@awaitEachGesture
                    down.consume()
                    board.lift(i)
                    tick++
                    var travelled = 0f
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        val delta = change.positionChange()
                        travelled += hypot(delta.x, delta.y)
                        board.move(i, delta.x / scale, delta.y / scale)
                        change.consume()
                        tick++
                    }
                    if (board.drop(i, tapped = travelled < 12f)) {
                        onProgress(board.placedCount, board.count)
                        if (board.solved) onSolved(board.solvedMs)
                    }
                    tick++
                }
            },
    ) {
        if (tick >= 0) drawIntoCanvas { board.draw(it.nativeCanvas, size.width / board.width, showImage) }
    }
}
