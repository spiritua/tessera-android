package com.spiritua.tessera.puzzle

import android.graphics.Path
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Découpe d'une image W×H en pièces de puzzle à tenons (courbes de Bézier cubiques), portage fidèle
 * du moteur de la démo web. Chaque bord intérieur est partagé par deux pièces : le tenon de l'une
 * est exactement le creux de l'autre.
 */
class PuzzleGeometry(
    val width: Float,
    val height: Float,
    requestedPieces: Int,
    seed: Long = Random.nextLong(),
    /** Grille imposée (ex. 2×2 pour le logo) ; sinon calculée à partir de [requestedPieces]. */
    forcedCols: Int = 0,
    forcedRows: Int = 0,
    /** Tenons réguliers (logo) au lieu de légèrement aléatoires. */
    regular: Boolean = false,
) {
    val cols: Int
    val rows: Int
    val cellW: Float
    val cellH: Float
    /** Marge autour d'une cellule pour contenir les tenons. */
    val margin: Float
    /** Taille d'une case de l'atlas (cellule + marges). */
    val slotW: Int
    val slotH: Int
    val count: Int get() = cols * rows
    val paths: Array<Path>

    private class Tab(val k: Float, val c: Float, val z: Float)

    init {
        cols = if (forcedCols > 0) forcedCols else max(4, sqrt(requestedPieces * width / height).roundToInt())
        rows = if (forcedRows > 0) forcedRows else max(4, (requestedPieces / cols.toFloat()).roundToInt())
        cellW = width / cols
        cellH = height / rows
        val s = min(cellW, cellH)
        margin = ceil(s * 0.34f) + 1f
        slotW = ceil(cellW + 2 * margin).toInt() + 2
        slotH = ceil(cellH + 2 * margin).toInt() + 2

        val rnd = Random(seed)
        fun tab(): Tab = if (regular) Tab(1f, 0.5f, 1f) else
            Tab(if (rnd.nextFloat() < 0.5f) 1f else -1f, 0.5f + (rnd.nextFloat() - 0.5f) * 0.14f, 0.88f + rnd.nextFloat() * 0.24f)
        val hT = Array(rows + 1) { Array(cols + 1) { tab() } }
        val vT = Array(rows + 1) { Array(cols + 1) { tab() } }

        paths = Array(cols * rows) { i ->
            val c = i % cols
            val r = i / cols
            val x0 = c * cellW
            val y0 = r * cellH
            val x1 = x0 + cellW
            val y1 = y0 + cellH
            val p = Path()
            p.moveTo(x0, y0)
            if (r == 0) p.lineTo(x1, y0) else edge(p, x0, y0, x1, y0, 0f, 1f, hT[r][c], s, false)
            if (c == cols - 1) p.lineTo(x1, y1) else edge(p, x1, y0, x1, y1, 1f, 0f, vT[r][c + 1], s, false)
            if (r == rows - 1) p.lineTo(x0, y1) else edge(p, x1, y1, x0, y1, 0f, 1f, hT[r + 1][c], s, true)
            if (c == 0) p.lineTo(x0, y0) else edge(p, x0, y1, x0, y0, 1f, 0f, vT[r][c], s, true)
            p.close()
            p
        }
    }

    /** Coin haut-gauche (coordonnées image) de la boîte englobante de la pièce [i] dans l'atlas. */
    fun boxLeft(i: Int): Float = (i % cols) * cellW - margin - 1f
    fun boxTop(i: Int): Float = (i / cols) * cellH - margin - 1f

    /** Centre « au repos » de la pièce [i] (coordonnées image). */
    fun homeX(i: Int): Float = boxLeft(i) + slotW / 2f
    fun homeY(i: Int): Float = boxTop(i) + slotH / 2f

    private fun edge(
        p: Path, ax0: Float, ay0: Float, bx0: Float, by0: Float,
        nx: Float, ny: Float, t: Tab, s: Float, rev: Boolean,
    ) {
        var ax = ax0; var ay = ay0; var bx = bx0; var by = by0
        if (rev) { ax = bx0; bx = ax0; ay = by0; by = ay0 }
        val len = hypot(bx - ax, by - ay)
        val dx = (bx - ax) / len
        val dy = (by - ay) / len
        val px = FloatArray(13)
        val py = FloatArray(13)
        for (i in 0 until 13) {
            var u = SHAPE_U[i]
            if (i in 1..11) u = t.c + (u - 0.5f) * t.z
            val vv = SHAPE_V[i] * s * t.z * t.k
            px[i] = ax + dx * u * len + nx * vv
            py[i] = ay + dy * u * len + ny * vv
        }
        if (rev) { px.reverse(); py.reverse() }
        var i = 1
        while (i < 13) {
            p.cubicTo(px[i], py[i], px[i + 1], py[i + 1], px[i + 2], py[i + 2])
            i += 3
        }
    }

    companion object {
        // Profil d'un bord à tenon (u le long du bord, v vers l'extérieur), repris de la démo.
        private val SHAPE_U = floatArrayOf(0f, .30f, .42f, .40f, .34f, .37f, .50f, .63f, .66f, .60f, .58f, .70f, 1f)
        private val SHAPE_V = floatArrayOf(0f, 0f, .02f, .10f, .20f, .30f, .30f, .30f, .20f, .10f, .02f, 0f, 0f)
    }
}
