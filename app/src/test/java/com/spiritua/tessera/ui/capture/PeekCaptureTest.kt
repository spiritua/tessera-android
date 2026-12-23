package com.spiritua.tessera.ui.capture

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import com.spiritua.tessera.puzzle.PeekLensMath
import com.spiritua.tessera.puzzle.PuzzleEngine
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.random.Random

/**
 * Cercle de révélation d'une photo : avant (rayon 18 %, bord net) et après (diamètre 55 % de la petite
 * dimension, bord adouci, pincement borné 30–90 %). Photo aux proportions de l'écran (plein écran).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [30], application = Application::class)
class PeekCaptureTest {
    private val out = File("build/nuit-captures").apply { mkdirs() }
    private val w = 412
    private val h = 915

    private fun photo(): Bitmap {
        val b = Bitmap.createBitmap(800, 1000, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 0f, 1000f, Color.rgb(255, 160, 90), Color.rgb(60, 40, 120), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, 800f, 1000f, p)
        p.shader = null
        p.color = Color.rgb(255, 230, 150); c.drawCircle(560f, 300f, 110f, p)
        p.color = Color.rgb(20, 30, 40); c.drawRect(0f, 700f, 800f, 1000f, p)
        p.color = Color.rgb(46, 211, 160); p.textSize = 90f; c.drawText("Rendez-vous 19h", 60f, 860f, p)
        return b
    }

    private fun openEngine(): PuzzleEngine {
        val e = PuzzleEngine(w, h, 400, seed = 7L)
        e.prepare(Random(3).nextBytes(4096))
        e.peekMode = true
        e.reveal(photo(), 0L)
        var t = 0L
        while (e.step(t) && t < 20_000L) t += 16L
        assertEquals(PuzzleEngine.State.OPEN, e.state)
        return e
    }

    private fun save(name: String, b: Bitmap) { File(out, name).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }

    @Test fun peekBeforeAfter() {
        val e = openEngine()
        val fx = w / 2f
        val fy = h * 0.55f
        // Après : défaut 55 %.
        e.peekStart(fx, fy)
        val after = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        e.draw(Canvas(after))
        save("peek_apres_55.png", after)
        // Pincement : bornes 30 % et 90 %.
        e.peekScale(10f); assertEquals(PeekLensMath.MAX, e.peekFraction, 1e-4f)
        val big = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); e.draw(Canvas(big)); save("peek_apres_pince_90.png", big)
        e.peekScale(0.01f); assertEquals(PeekLensMath.MIN, e.peekFraction, 1e-4f)
        e.peekEnd()
        // Avant : reproduction de l'ancien rendu (rayon 18 % de la petite dimension, découpe nette).
        val before = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(before)
        e.draw(c) // bruit seul (doigt levé)
        val r = minOf(w, h) * 0.18f
        val cy = fy - r * 0.6f
        c.save()
        c.clipPath(Path().apply { addCircle(fx, cy, r, Path.Direction.CW) })
        val src = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(src).drawBitmap(photo(), null, android.graphics.RectF(0f, 0f, w.toFloat(), h.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
        c.drawBitmap(src, 0f, 0f, null)
        c.restore()
        c.drawCircle(fx, cy, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.5f; color = Color.argb(140, 255, 255, 255) })
        save("peek_avant_18.png", before)
        e.release()
    }
}
