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
