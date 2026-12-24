package com.spiritua.tessera.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/** Le geste « cercle » : un tour complet, fermé, assez grand, à un doigt. */
object GesteCercle {
    private fun ecart(a: Float, b: Float): Float {
        var d = b - a
        if (d > PI) d -= (2 * PI).toFloat()
        if (d < -PI) d += (2 * PI).toFloat()
        return d
    }

    /** Somme signée des changements de direction : un défilement reste proche de 0, un cercle approche 2π. */
    fun courbure(p: List<Offset>): Float {
        var s = 0f
        for (i in 2 until p.size) {
            val a = p[i - 1] - p[i - 2]
            val b = p[i] - p[i - 1]
            s += ecart(atan2(a.y, a.x), atan2(b.y, b.x))
        }
        return s
    }

    fun estCercle(p: List<Offset>, minPx: Float): Boolean {
        if (p.size < 10) return false
        val x0 = p.minOf { it.x }; val x1 = p.maxOf { it.x }
        val y0 = p.minOf { it.y }; val y1 = p.maxOf { it.y }
        val w = x1 - x0
        val h = y1 - y0
        if (minOf(w, h) < minPx || w / h > 2.2f || h / w > 2.2f) return false
        val cx = (x0 + x1) / 2
        val cy = (y0 + y1) / 2
        var tour = 0f
        for (i in 1 until p.size) tour += ecart(atan2(p[i - 1].y - cy, p[i - 1].x - cx), atan2(p[i].y - cy, p[i].x - cx))
        // Au moins 300° autour du centre, pas plus d'un tour et demi, et jamais près du centre (ni gribouillis ni trait).
        return abs(tour) in 5.2f..9f && p.all { hypot((it.x - cx) / w, (it.y - cy) / h) > 0.24f }
    }
}

/**
 * Observe un doigt sans gêner l'écran : défilement et touches marchent normalement. Dès que le trait
 * s'enroule comme un cercle, le reste du geste est absorbé (rien n'est ouvert ni défilé par erreur).
 */
fun Modifier.gesteCercle(actif: Boolean, onTrace: (List<Offset>?) -> Unit, onCercle: () -> Unit): Modifier =
    if (!actif) this else pointerInput(Unit) {
        val pas = 7.dp.toPx()
        val min = 80.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val points = arrayListOf(down.position)
            var arme = false
            var seul = true
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Initial)
                val c = e.changes.firstOrNull { it.id == down.id }
                if (e.changes.size > 1) seul = false
                if (c != null && seul && (c.position - points.last()).getDistance() >= pas && points.size < 600) {
                    points += c.position
                    if (!arme && abs(GesteCercle.courbure(points)) > 3.4f &&
                        minOf(points.maxOf { it.x } - points.minOf { it.x }, points.maxOf { it.y } - points.minOf { it.y }) > min * 0.8f
                    ) arme = true
                    if (arme) onTrace(points.toList())
                }
                if (arme && seul) e.changes.forEach { it.consume() }
                if (e.changes.none { it.pressed }) break
            }
            onTrace(null)
            if (arme && seul && GesteCercle.estCercle(points, min)) onCercle()
        }
    }
