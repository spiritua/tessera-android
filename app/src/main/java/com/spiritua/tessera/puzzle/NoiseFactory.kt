package com.spiritua.tessera.puzzle

import android.graphics.Bitmap
import kotlin.math.ceil
import kotlin.math.min

/**
 * Bruit visuel dérivé des octets CHIFFRÉS (jamais du clair) : ce que montrent les pièces verrouillées.
 * Image basse résolution (1/3), agrandie sans lissage pour un grain « mosaïque ».
 */
object NoiseFactory {
    // Rampe de couleurs : nuit verte → acier → jade → or ancien.
    private val RAMP = arrayOf(
        intArrayOf(0x10, 0x16, 0x14),
        intArrayOf(0x1F, 0x4C, 0x6E),
        intArrayOf(0x2E, 0xD3, 0xA0),
        intArrayOf(0xD8, 0xBE, 0x7A),
    )

    fun fromCiphertext(ciphertext: ByteArray, width: Int, height: Int): Bitmap {
        val nw = ceil(width / 3f).toInt().coerceAtLeast(1)
        val nh = ceil(height / 3f).toInt().coerceAtLeast(1)
        val src = if (ciphertext.isEmpty()) byteArrayOf(0x5A) else ciphertext
        val len = src.size
        val pixels = IntArray(nw * nh)
        for (j in pixels.indices) {
            val b = src[((j * 7L + (j shr 5)) % len).toInt()].toInt() and 0xFF
            val q = b / 85
            val f = (b % 85) / 85f
            val a = RAMP[min(q, 3)]
            val z = RAMP[min(q + 1, 3)]
            val r = (a[0] + (z[0] - a[0]) * f).toInt()
            val g = (a[1] + (z[1] - a[1]) * f).toInt()
            val bl = (a[2] + (z[2] - a[2]) * f).toInt()
            pixels[j] = (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
        }
        return Bitmap.createBitmap(pixels, nw, nh, Bitmap.Config.ARGB_8888)
    }

    /** Barres d'onde « brouillées » d'un vocal verrouillé (48 barres dans [0,1]). */
    fun waveBars(ciphertext: ByteArray, bars: Int = 48): FloatArray {
        val out = FloatArray(bars)
        if (ciphertext.isEmpty()) return out
        val step = maxOf(1, min(4800, ciphertext.size) / bars)
        var max = 0f
        for (i in 0 until bars) {
            var m = 0f
            var j = 0
            while (j < step) {
                val idx = (i * step + j) % ciphertext.size
                val v = kotlin.math.abs((ciphertext[idx].toInt() and 0xFF) / 127.5f - 1f)
                if (v > m) m = v
                j += 2
            }
            out[i] = m
            if (m > max) max = m
        }
        if (max > 0f) for (i in out.indices) out[i] /= max
        return out
    }
}
