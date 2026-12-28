package com.spiritua.tessera.puzzle

import android.graphics.Bitmap
import android.graphics.BitmapFactory

/**
 * Décodage économe en mémoire des images déchiffrées : lecture des dimensions d'abord, puis
 * sous-échantillonnage (inSampleSize, puissance de 2) pour ne jamais dépasser [maxDim] px de côté.
 * En cas de mémoire insuffisante, on réessaie deux fois plus petit (pas d'OOM).
 */
object BitmapLoader {

    fun sampleSizeFor(srcW: Int, srcH: Int, maxDim: Int): Int {
        var sample = 1
        while (srcW / (sample * 2) >= maxDim || srcH / (sample * 2) >= maxDim) sample *= 2
        if (maxOf(srcW, srcH) / sample > maxDim * 2) sample *= 2
        return sample
    }

    /**
     * Image REÇUE : Luzelle n'envoie que du JPEG réduit. Tout autre format est refusé (les décodeurs WebP, GIF ou HEIF d'un
     * téléphone qui n'est plus mis à jour ont eu des failles), comme une image aux dimensions démesurées.
     */
    fun decodeRecue(bytes: ByteArray, maxDim: Int = 1280): Bitmap? = if (recevable(bytes)) decode(bytes, maxDim) else null

    fun recevable(bytes: ByteArray): Boolean {
        val d = dimensionsJpeg(bytes) ?: return false
        return d.first in 1..8_192 && d.second in 1..8_192
    }

    /** Dimensions annoncées par l'en-tête JPEG, lues sans décodeur natif ; null si ce n'en est pas un. */
    internal fun dimensionsJpeg(b: ByteArray): Pair<Int, Int>? {
        fun u(i: Int) = b[i].toInt() and 0xFF
        if (b.size < 4 || u(0) != 0xFF || u(1) != 0xD8) return null
        var i = 2
        while (i + 8 < b.size) {
            if (u(i) != 0xFF) return null
            val marque = u(i + 1)
            if (marque == 0xFF) { i++; continue }
            if (marque in 0xC0..0xCF && marque != 0xC4 && marque != 0xC8 && marque != 0xCC) return (u(i + 7) shl 8 or u(i + 8)) to (u(i + 5) shl 8 or u(i + 6))
            val long = u(i + 2) shl 8 or u(i + 3)
            if (long < 2 || marque == 0xD9 || marque == 0xDA) return null
            i += 2 + long
        }
        return null
    }

    fun decode(bytes: ByteArray, maxDim: Int = 1280): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = sampleSizeFor(bounds.outWidth, bounds.outHeight, maxDim)
        repeat(3) {
            try {
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            } catch (oom: OutOfMemoryError) {
                sample *= 2
            }
        }
        return null
    }
}
