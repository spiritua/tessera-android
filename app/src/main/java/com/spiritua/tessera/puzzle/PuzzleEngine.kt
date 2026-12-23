package com.spiritua.tessera.puzzle

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Moteur de reconstruction (une instance par média), portage du moteur de la démo :
 *  - pièces verrouillées remplies de bruit dérivé du chiffré ;
 *  - reconstruction animée ≈ 2,3 s : vol en courbe de Bézier quadratique, rotation qui s'amortit,
 *    léger soulèvement (ombre), « clic » d'ajustement, puis fondu vers l'image ;
 *  - révélation sous le doigt (mode « peek ») ;
 *  - mémoire maîtrisée : atlas uniques, recyclés au verrouillage.
 *
 * Coordonnées en pixels du moteur (W×H) ; le dessin est mis à l'échelle par l'appelant.
 */
class PuzzleEngine(
    val width: Int,
    val height: Int,
    pieceCount: Int,
    seed: Long = Random.nextLong(),
) {
    enum class State { LOCKED, REVEALING, OPEN }

    val geometry = PuzzleGeometry(width.toFloat(), height.toFloat(), pieceCount, seed)
    private val n = geometry.count
    private val rnd = Random(seed xor 0x5EED)

    var state: State = State.LOCKED
        private set

    /** Révélation sous le doigt : l'image n'apparaît que dans un cercle autour du doigt. */
    var peekMode: Boolean = false
    private var peekOn = false
    private var peekX = 0f
    private var peekY = 0f
    /** Diamètre du cercle de révélation, en fraction de la petite dimension (0,30 à 0,90 ; 0,55 par défaut). */
    var peekFraction: Float = PeekLensMath.DEFAULT
        set(v) { field = PeekLensMath.clamp(v) }
    private val peekRadius: Float get() = min(width, height) * peekFraction / 2f

    var watermark: String? = null

    private var noiseAtlas: Bitmap? = null
    private var shadowAtlas: Bitmap? = null
    private var realAtlas: Bitmap? = null
    private var source: Bitmap? = null

    private val hx = FloatArray(n) { geometry.homeX(it) }
    private val hy = FloatArray(n) { geometry.homeY(it) }
    private val x = FloatArray(n)
    private val y = FloatArray(n)
    private val r = FloatArray(n)
    private val s = FloatArray(n) { 1f }
    private val sx = FloatArray(n)
    private val sy = FloatArray(n)
    private val sr = FloatArray(n)
    private val cx = FloatArray(n)
    private val cy = FloatArray(n)
    private val t0 = FloatArray(n)
    private val df = FloatArray(n)
    private val wb = FloatArray(n)
    private val moving = BooleanArray(n)

    private var anim0 = 0L
    private var fadeStart = 0L
    private var fade = 0f

    private val piecePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        color = Color.BLACK
        alpha = (0.32f * 255).toInt()
    }
    private val imagePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f
        color = Color.argb(46, 255, 255, 255)
    }
    private val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val markPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(34, 255, 255, 255)
        textSize = max(12f, width / 26f)
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val tmpSrc = Rect()
    private val tmpDst = RectF()
    private val peekPath = Path()

    /** Prépare les pièces verrouillées à partir des octets chiffrés du média. */
    fun prepare(ciphertext: ByteArray) {
        recycleAtlas(noiseAtlas); recycleAtlas(shadowAtlas)
        val noise = NoiseFactory.fromCiphertext(ciphertext, width, height)
        noiseAtlas = buildAtlas(noise, smooth = false)
        noise.recycle()
        shadowAtlas = buildShadowAtlas()
        scatter()
    }

    /** Pièces dispersées au hasard (état verrouillé). */
    fun scatter() {
        val hw = geometry.slotW / 2f
        val hh = geometry.slotH / 2f
        for (i in 0 until n) {
            x[i] = hw + rnd.nextFloat() * max(1f, width - 2 * hw)
            y[i] = hh + rnd.nextFloat() * max(1f, height - 2 * hh)
            r[i] = rnd.nextFloat() * 360f - 180f
            s[i] = 1f
            moving[i] = false
        }
    }

    /** Pièces de bruit posées à leur place (aperçu verrouillé « assemblé »). */
    fun assembleNoise() {
        for (i in 0 until n) { x[i] = hx[i]; y[i] = hy[i]; r[i] = 0f; s[i] = 1f; moving[i] = false }
    }

    /**
     * Lance la reconstruction avec l'image déchiffrée [image] (le moteur en devient propriétaire et la
     * recycle au verrouillage). [nowMs] : horloge des images d'animation.
     */
    fun reveal(image: Bitmap, nowMs: Long, durationMs: Long = 2300L) {
        source?.recycle()
        val img = fitted(image)
        source = img
        recycleAtlas(realAtlas)
        realAtlas = buildAtlas(img, smooth = true)
        val set = SETTLE_MS
        for (i in 0 until n) {
            sx[i] = x[i]; sy[i] = y[i]; sr[i] = r[i]
            val dx = hx[i] - sx[i]
            val dy = hy[i] - sy[i]
            val q = (rnd.nextFloat() - 0.5f) * 0.5f
            cx[i] = sx[i] + dx / 2 - dy * q
            cy[i] = sy[i] + dy / 2 + dx * q
            df[i] = 650f + rnd.nextFloat() * 350f
            t0[i] = rnd.nextFloat() * max(0f, durationMs - df[i] - set)
            wb[i] = (if (rnd.nextFloat() < 0.5f) -1f else 1f) * (2f + rnd.nextFloat() * 2f)
        }
        state = State.REVEALING
        fadeStart = 0L
        fade = 0f
        anim0 = nowMs + 220
    }

    /** Avance l'animation. @return true tant qu'il faut redessiner. */
    fun step(nowMs: Long): Boolean {
        if (state != State.REVEALING) return false
        val t = (nowMs - anim0).toFloat()
        var all = true
        for (i in 0 until n) {
            val lt = t - t0[i]
            val d = df[i]
            when {
                lt <= 0f -> { moving[i] = false; all = false }
                lt < d -> {
                    val e = smoother(lt / d)
                    val u = 1 - e
                    x[i] = u * u * sx[i] + 2 * u * e * cx[i] + e * e * hx[i]
                    y[i] = u * u * sy[i] + 2 * u * e * cy[i] + e * e * hy[i]
                    r[i] = sr[i] * (1 - out3(lt / d))
                    s[i] = 1f + 0.16f * sin(PI.toFloat() * e)
                    moving[i] = true
                    all = false
                }
                lt < d + SETTLE_MS -> {
                    val u = (lt - d) / SETTLE_MS
                    x[i] = hx[i]; y[i] = hy[i]
                    s[i] = 1f - 0.05f * sin(PI.toFloat() * u)
                    r[i] = wb[i] * sin(2 * PI.toFloat() * u) * (1 - u)
                    moving[i] = false
                    all = false
                }
                else -> { x[i] = hx[i]; y[i] = hy[i]; r[i] = 0f; s[i] = 1f; moving[i] = false }
            }
        }
        if (all) {
            if (fadeStart == 0L) fadeStart = nowMs
            fade = min(1f, (nowMs - fadeStart) / 180f)
            if (fade >= 1f) {
                state = State.OPEN
                recycleAtlas(realAtlas); realAtlas = null // l'image entière suffit désormais
                return true
            }
        }
        return true
    }

    fun peekStart(px: Float, py: Float) { peekOn = true; fingerX = px; fingerY = py; place() }
    fun peekMove(px: Float, py: Float) { if (peekOn) { fingerX = px; fingerY = py; place() } }
    /** Pincement : multiplie le diamètre (borné), le cercle reste au-dessus du doigt. */
    fun peekScale(factor: Float) { peekFraction *= factor; place() }
    private var fingerX = 0f
    private var fingerY = 0f
    private fun place() { peekX = fingerX; peekY = fingerY - peekRadius * 0.45f }

    /**
     * Image posée « contenue » (proportions gardées, bandes de fond) dans W×H : plus d'étirement.
     * L'original est recyclé si une copie a été faite.
     */
    private fun fitted(img: Bitmap): Bitmap {
        if (img.width == width && img.height == height) return img
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(BG)
        val k = min(width / img.width.toFloat(), height / img.height.toFloat())
        val w = img.width * k
        val h = img.height * k
        c.drawBitmap(img, null, RectF((width - w) / 2f, (height - h) / 2f, (width + w) / 2f, (height + h) / 2f), Paint(Paint.FILTER_BITMAP_FLAG))
        img.recycle()
        return out
    }
    fun peekEnd() { peekOn = false }
    val isPeeking: Boolean get() = peekOn

    /** Dessine dans [canvas] déjà mis à l'échelle (unités = pixels du moteur). */
    fun draw(canvas: Canvas) {
        canvas.drawColor(BG)
        val src = source
        when (state) {
            State.OPEN -> {
                if (src == null || src.isRecycled) { drawPieces(canvas, noiseAtlas); return }
                if (peekMode) {
                    assembleNoise()
                    drawPieces(canvas, noiseAtlas)
                    if (peekOn) {
                        // Bord adouci : l'image est dessinée dans un calque puis masquée par un dégradé radial.
                        val rad = peekRadius
                        val layer = canvas.saveLayer(peekX - rad, peekY - rad, peekX + rad, peekY + rad, null)
                        peekPath.reset()
                        peekPath.addCircle(peekX, peekY, rad, Path.Direction.CW)
                        canvas.clipPath(peekPath)
                        drawImage(canvas, src, 255)
                        PeekLensMath.softMask(canvas, peekX, peekY, rad, maskPaint)
                        canvas.restoreToCount(layer)
                        canvas.drawCircle(peekX, peekY, rad, ringPaint)
                        drawWatermark(canvas)
                    }
                } else {
                    drawImage(canvas, src, 255)
                    drawWatermark(canvas)
                }
            }
            State.REVEALING -> {
                drawPieces(canvas, if (peekMode) noiseAtlas else realAtlas ?: noiseAtlas)
                if (fade > 0f && !peekMode && src != null && !src.isRecycled) drawImage(canvas, src, (fade * 255).toInt())
            }
            State.LOCKED -> drawPieces(canvas, noiseAtlas)
        }
    }

    private fun drawImage(canvas: Canvas, img: Bitmap, alpha: Int) {
        imagePaint.alpha = alpha
        tmpDst.set(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawBitmap(img, null, tmpDst, imagePaint)
    }

    private fun drawWatermark(canvas: Canvas) {
        val text = watermark ?: return
        canvas.save()
        canvas.rotate(-30f, width / 2f, height / 2f)
        val stepY = markPaint.textSize * 5f
        val stepX = markPaint.measureText(text) + markPaint.textSize * 3f
        var yy = -height.toFloat()
        var row = 0
        while (yy < height * 2f) {
            var xx = -width.toFloat() + (if (row % 2 == 0) 0f else stepX / 2f)
            while (xx < width * 2f) {
                canvas.drawText(text, xx, yy, markPaint)
                xx += stepX
            }
            yy += stepY
            row++
        }
        canvas.restore()
    }

    private fun drawPieces(canvas: Canvas, atlas: Bitmap?) {
        if (atlas == null || atlas.isRecycled) return
        val sw = geometry.slotW
        val sh = geometry.slotH
        val hw = sw / 2f
        val hh = sh / 2f
        val shadow = shadowAtlas
        for (pass in 0..1) {
            for (i in 0 until n) {
                val isMoving = moving[i]
                if ((pass == 1) != isMoving) continue
                val c = i % geometry.cols
                val rr = i / geometry.cols
                tmpSrc.set(c * sw, rr * sh, c * sw + sw, rr * sh + sh)
                if (isMoving && shadow != null && !shadow.isRecycled) {
                    val lift = (s[i] - 1f) / 0.16f
                    canvas.save()
                    canvas.translate(x[i] + lift * 5f, y[i] + lift * 8f)
                    canvas.rotate(r[i])
                    canvas.scale(s[i], s[i])
                    tmpDst.set(-hw, -hh, hw, hh)
                    canvas.drawBitmap(shadow, tmpSrc, tmpDst, shadowPaint)
                    canvas.restore()
                }
                canvas.save()
                canvas.translate(x[i], y[i])
                canvas.rotate(r[i])
                canvas.scale(s[i], s[i])
                tmpDst.set(-hw, -hh, hw, hh)
                canvas.drawBitmap(atlas, tmpSrc, tmpDst, piecePaint)
                canvas.restore()
            }
        }
    }

    private fun buildAtlas(src: Bitmap, smooth: Boolean): Bitmap {
        val g = geometry
        val atlas = Bitmap.createBitmap(g.cols * g.slotW, g.rows * g.slotH, Bitmap.Config.ARGB_8888)
        val c = Canvas(atlas)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = smooth }
        val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 0.8f
            color = Color.argb(102, 0, 0, 0)
        }
        val fx = src.width / width.toFloat()
        val fy = src.height / height.toFloat()
        val srcRect = Rect()
        val dstRect = RectF()
        for (i in 0 until g.count) {
            val col = i % g.cols
            val row = i / g.cols
            val bx = g.boxLeft(i)
            val by = g.boxTop(i)
            c.save()
            c.translate(col * g.slotW - bx, row * g.slotH - by)
            c.clipPath(g.paths[i])
            val x0 = max(0f, bx)
            val y0 = max(0f, by)
            val x1 = min(width.toFloat(), bx + g.slotW)
            val y1 = min(height.toFloat(), by + g.slotH)
            if (x1 > x0 && y1 > y0) {
                srcRect.set((x0 * fx).toInt(), (y0 * fy).toInt(), (x1 * fx).toInt().coerceAtMost(src.width), (y1 * fy).toInt().coerceAtMost(src.height))
                dstRect.set(x0, y0, x1, y1)
                c.drawBitmap(src, srcRect, dstRect, paint)
            }
            c.restore()
            c.save()
            c.translate(col * g.slotW - bx, row * g.slotH - by)
            c.drawPath(g.paths[i], edgePaint)
            c.restore()
        }
        return atlas
    }

    private fun buildShadowAtlas(): Bitmap {
        val g = geometry
        val atlas = Bitmap.createBitmap(g.cols * g.slotW, g.rows * g.slotH, Bitmap.Config.ALPHA_8)
        val c = Canvas(atlas)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
        for (i in 0 until g.count) {
            c.save()
            c.translate((i % g.cols) * g.slotW - g.boxLeft(i), (i / g.cols) * g.slotH - g.boxTop(i))
            c.drawPath(g.paths[i], paint)
            c.restore()
        }
        return atlas
    }

    /** Rebrouillage : efface l'image déchiffrée de la mémoire et redisperse les pièces. */
    fun lock() {
        recycleAtlas(realAtlas); realAtlas = null
        source?.recycle(); source = null
        peekOn = false
        state = State.LOCKED
        fade = 0f
        scatter()
    }

    /** Libère toute la mémoire (à l'abandon de l'écran). */
    fun release() {
        lock()
        recycleAtlas(noiseAtlas); noiseAtlas = null
        recycleAtlas(shadowAtlas); shadowAtlas = null
    }

    private fun recycleAtlas(b: Bitmap?) { if (b != null && !b.isRecycled) b.recycle() }

    companion object {
        private const val SETTLE_MS = 150f
        private val BG = Color.rgb(0x07, 0x09, 0x08)
        fun smoother(t: Float): Float = t * t * t * (t * (t * 6 - 15) + 10)
        fun out3(t: Float): Float { val u = 1 - t; return 1 - u * u * u }
    }
}
