package com.spiritua.tessera.data

import com.spiritua.tessera.R
import com.spiritua.tessera.i18n.Tr
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import java.io.ByteArrayOutputStream
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/**
 * Médias de démonstration générés sur le téléphone (aucun fichier réel) : une photo « Marée haute »
 * et une voix de synthèse. Ils sont chiffrés en AES-256-GCM comme de vrais médias avant d'être brouillés.
 */
object DemoMedia {

    fun sceneJpeg(width: Int = 900, height: Int = 1125, title: String = Tr.s(R.string.maree_haute), sub: String = Tr.s(R.string.ce_soir_21_h)): ByteArray {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val w = width.toFloat()
        val h = height.toFloat()
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 0f, h * 0.62f,
            intArrayOf(0xFF0E1F1A.toInt(), 0xFF1F6B52.toInt(), 0xFFD8BE7A.toInt()),
            floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, p)
        p.shader = null
        p.color = 0xFFF3E3B0.toInt()
        c.drawCircle(w * 0.68f, h * 0.45f, w * 0.12f, p)
        fun hill(base: Float, a: Float, color: Int) {
            val path = Path()
            path.moveTo(0f, h)
            var x = 0f
            while (x <= w) {
                path.lineTo(x, base + sin(x / w * a) * h * 0.035f + sin(x / w * a * 2.7f) * h * 0.018f)
                x += w / 40f
            }
            path.lineTo(w, h)
            path.close()
            p.color = color
            c.drawPath(path, p)
        }
        hill(h * 0.55f, 9f, 0xFF16352B.toInt())
        hill(h * 0.62f, 6f, 0xFF0F241D.toInt())
        p.shader = LinearGradient(0f, h * 0.66f, 0f, h, 0xFF2F6FB8.toInt(), 0xFF0E2747.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, h * 0.66f, w, h, p)
        p.shader = null
        p.color = 0x8CF3E3B0.toInt()
        for (i in 0 until 14) {
            c.drawRect(w * 0.58f + sin(i.toFloat()) * w * 0.05f, h * (0.68f + i * 0.018f),
                w * 0.58f + sin(i.toFloat()) * w * 0.05f + w * 0.2f - i * w * 0.01f, h * (0.686f + i * 0.018f), p)
        }
        p.color = 0xFFF3F5F4.toInt()
        p.textAlign = Paint.Align.CENTER
        p.typeface = Typeface.create(Typeface.SERIF, Typeface.NORMAL)
        p.textSize = w * 0.095f
        c.drawText(title, w / 2, h * 0.2f, p)
        p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        p.textSize = w * 0.045f
        c.drawText(sub, w / 2, h * 0.27f, p)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 88, out)
        bmp.recycle()
        return out.toByteArray()
    }

    /** Voix de synthèse (syllabes chantonnées, formants), PCM 16 bits mono 16 kHz, 6 s. */
    fun voicePcm(rate: Int = 16_000, seconds: Int = 6): ShortArray {
        val n = rate * seconds
        val out = ShortArray(n)
        val syl = arrayOf(
            floatArrayOf(220f, 700f, 1200f), floatArrayOf(200f, 300f, 2300f), floatArrayOf(240f, 500f, 900f),
            floatArrayOf(210f, 400f, 2000f), floatArrayOf(230f, 650f, 1100f), floatArrayOf(190f, 350f, 2400f),
            floatArrayOf(250f, 600f, 1000f), floatArrayOf(205f, 450f, 1800f), floatArrayOf(235f, 700f, 1200f),
            floatArrayOf(200f, 300f, 2200f), floatArrayOf(180f, 500f, 900f),
        )
        var ph = 0.0
        for (i in 0 until n) {
            val t = i.toDouble() / rate
            val k = ((t / 0.5).toInt()) % syl.size
            val lt = (t % 0.5) / 0.5
            val (f0, f1, f2) = Triple(syl[k][0].toDouble(), syl[k][1].toDouble(), syl[k][2].toDouble())
            val f = f0 * (1 + 0.08 * sin(t * 3))
            val env = Math.pow(sin(PI * min(1.0, lt * 1.25)), 1.5) * (if (t > seconds - 0.4) 0.0 else 1.0)
            ph += f / rate
            var v = 0.0
            for (hm in 1 until 24) {
                val fh = hm * f
                val a = exp(-((fh - f1) / 180).let { it * it }) + 0.6 * exp(-((fh - f2) / 260).let { it * it }) + 0.05 / hm
                v += a * sin(2 * PI * hm * ph)
            }
            out[i] = (v * 0.12 * env * 32767).coerceIn(-32767.0, 32767.0).toInt().toShort()
        }
        return out
    }

    fun shortsToBytes(pcm: ShortArray): ByteArray {
        val b = ByteArray(pcm.size * 2)
        for (i in pcm.indices) {
            b[2 * i] = (pcm[i].toInt() and 0xFF).toByte()
            b[2 * i + 1] = ((pcm[i].toInt() shr 8) and 0xFF).toByte()
        }
        return b
    }

    fun bytesToShorts(b: ByteArray): ShortArray {
        val out = ShortArray(b.size / 2)
        for (i in out.indices) out[i] = ((b[2 * i].toInt() and 0xFF) or (b[2 * i + 1].toInt() shl 8)).toShort()
        return out
    }
}
