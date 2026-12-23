package com.spiritua.tessera.puzzle

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader

/** Réglages communs du cercle de révélation (photos, textes, fichiers, vidéos scellées). */
object PeekLensMath {
    const val DEFAULT = 0.55f
    const val MIN = 0.30f
    const val MAX = 0.90f
    /** Part du rayon nette avant le fondu du bord. */
    const val SOFT_START = 0.72f

    fun clamp(f: Float): Float = if (f.isNaN()) DEFAULT else f.coerceIn(MIN, MAX)

    /** Masque DST_IN : garde le contenu du calque au centre, l'efface en fondu vers le bord. */
    fun softMask(canvas: Canvas, cx: Float, cy: Float, r: Float, paint: Paint) {
        paint.shader = RadialGradient(
            cx, cy, r,
            intArrayOf(Color.BLACK, Color.BLACK, Color.TRANSPARENT),
            floatArrayOf(0f, SOFT_START, 1f),
            Shader.TileMode.CLAMP,
        )
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        canvas.drawCircle(cx, cy, r, paint)
        paint.xfermode = null
        paint.shader = null
    }
}
