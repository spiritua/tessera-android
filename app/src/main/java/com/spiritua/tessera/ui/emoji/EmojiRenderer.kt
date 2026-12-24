package com.spiritua.tessera.ui.emoji

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RectF
import android.util.LruCache

/**
 * Rendu natif (android.graphics) des emojis Luzelle, dans le repère 100 × 100 de la démo.
 * - [draw] : image à l'instant [timeMs] (ms depuis l'apparition de l'emoji, comme une animation CSS),
 *   ou image fixe (sans animation, comme « prefers-reduced-motion ») si [timeMs] est null ;
 * - [bitmap] : image fixe mise en cache (grille qui défile, « Supprimer les animations », texte).
 */
object EmojiRenderer {
    private class Tools {
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        val layer = Paint()
        val t = FloatArray(5)
        val o = FloatArray(1)
        val cm = ColorMatrix()
    }
    private val tools = ThreadLocal.withInitial { Tools() }
    private val layerBounds = RectF(-30f, -30f, 130f, 130f)

    /** Dessine [emoji] dans [canvas], dans un carré de [sizePx] dont le coin haut gauche est l'origine. */
    fun draw(canvas: Canvas, emoji: LucioleEmoji, sizePx: Float, timeMs: Long?) {
        val nodes = EmojiCatalog.data().nodes
        val save = canvas.save()
        canvas.scale(sizePx / 100f, sizePx / 100f)
        node(canvas, nodes, emoji.root, timeMs, 1f, tools.get()!!)
        canvas.restoreToCount(save)
    }

    private fun node(c: Canvas, nodes: Array<EmojiNode>, i: Int, t: Long?, alpha: Float, k: Tools) {
        when (val n = nodes[i]) {
            is ShapeNode -> shape(c, n, alpha, k)
            is GroupNode -> {
                val save = c.save()
                n.matrix?.let { c.concat(it) }
                var op = n.opacity
                var br = 1f
                val a = n.anim
                if (a != null && t != null && t >= n.delayMs) {
                    val p = ((t - n.delayMs) % a.durationMs).toFloat() / a.durationMs
                    if (a.sample(a.transform, p, k.t)) {
                        val v = k.t
                        // Origine sur la boîte englobante (transform-box: fill-box), fonctions T·R·S.
                        c.translate(n.ox + v[0], n.oy + v[1])
                        if (v[2] != 0f) c.rotate(v[2])
                        if (v[3] != 1f || v[4] != 1f) c.scale(v[3], v[4])
                        c.translate(-n.ox, -n.oy)
                    }
                    if (a.sample(a.opacity, p, k.o)) op = k.o[0]
                    if (a.sample(a.brightness, p, k.o)) br = k.o[0]
                }
                if (op <= 0.002f) { c.restoreToCount(save); return }
                val layered = br != 1f || (op < 0.999f && n.multiLeaf)
                var childAlpha = alpha * op
                if (layered) {
                    k.layer.alpha = (alpha * op * 255).toInt().coerceIn(0, 255)
                    if (br != 1f) {
                        k.cm.setScale(br, br, br, 1f)
                        k.layer.colorFilter = ColorMatrixColorFilter(k.cm)
                    } else {
                        k.layer.colorFilter = null
                    }
                    c.saveLayer(layerBounds, k.layer)
                    childAlpha = 1f
                }
                for (ch in n.children) node(c, nodes, ch, t, childAlpha, k)
                c.restoreToCount(save)
            }
        }
    }

    private fun shape(c: Canvas, n: ShapeNode, alpha: Float, k: Tools) {
        val p = n.paint
        val a = alpha * p.opacity
        if (a <= 0.002f) return
        val save = n.matrix?.let { val s = c.save(); c.concat(it); s }
        p.fill?.let { col ->
            k.fill.color = withAlpha(col, a)
            c.drawPath(n.path, k.fill)
        }
        p.stroke?.let { col ->
            if (p.strokeWidth > 0f) {
                k.stroke.color = withAlpha(col, a)
                k.stroke.strokeWidth = p.strokeWidth
                k.stroke.strokeCap = when (p.cap) { 1 -> Paint.Cap.ROUND; 2 -> Paint.Cap.SQUARE; else -> Paint.Cap.BUTT }
                k.stroke.strokeJoin = when (p.join) { 1 -> Paint.Join.ROUND; 2 -> Paint.Join.BEVEL; else -> Paint.Join.MITER }
                k.stroke.strokeMiter = p.miter
                c.drawPath(n.path, k.stroke)
            }
        }
        if (save != null) c.restoreToCount(save)
    }

    private fun withAlpha(argb: Int, mul: Float): Int {
        if (mul >= 0.999f) return argb
        val a = ((argb ushr 24) * mul).toInt().coerceIn(0, 255)
        return (a shl 24) or (argb and 0xFFFFFF)
    }

    // ------------------------------------------------------------------ cache d'images fixes

    private val cache = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    /** Image fixe de [emoji] à [sizePx] pixels, mise en cache. */
    fun bitmap(emoji: LucioleEmoji, sizePx: Int): Bitmap {
        val px = sizePx.coerceIn(8, 512)
        val key = "${emoji.root}@$px"
        cache.get(key)?.let { return it }
        val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        draw(Canvas(b), emoji, px.toFloat(), null)
        cache.put(key, b)
        return b
    }
}
