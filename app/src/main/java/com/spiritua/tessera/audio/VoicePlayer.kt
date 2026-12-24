package com.spiritua.tessera.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * Lecture des vocaux. Verrouillé : on n'entend qu'un bruit brouillé dérivé des octets CHIFFRÉS
 * (aucun clair). Ouvert : la voix déchiffrée. La capture du son par d'autres applis est interdite
 * (ALLOW_CAPTURE_BY_NONE, Android 10+), en plus de allowAudioPlaybackCapture=false dans le manifeste.
 */
object VoicePlayer {
    const val RATE = 16_000

    /** Pause, reprise et saut pendant l'écoute ; à la fin, la lecture se met en pause au début, prête à rejouer. */
    class Commande(private val onFin: () -> Unit) {
        @Volatile var enPause = false
        /** Position demandée (0 à 1). */
        @Volatile var saut: Float? = null
        internal fun finie() { enPause = true; onFin() }
    }

    /** Bruit « grésillement haché » tiré des octets chiffrés, portage de la démo. */
    fun scrambledNoise(ciphertext: ByteArray, seconds: Float): ShortArray {
        val n = (RATE * seconds).toInt()
        val out = ShortArray(n)
        if (ciphertext.isEmpty()) return out
        val len = ciphertext.size
        var lp = 0f
        for (i in 0 until n) {
            val by = ciphertext[((i * 13L + (i shr 9)) % len).toInt()].toInt() and 0xFF
            val gate = if ((ciphertext[((i shr 11) % len)].toInt() and 3) != 0) 1f else 0.15f
            val x = by / 127.5f - 1f
            lp += (x - lp) * 0.35f
            val ramp = if (i < 800) i / 800f else 1f
            val v = (lp * 0.7f + x * 0.3f) * 0.22f * gate * ramp
            out[i] = (v * 32767f).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    /**
     * Joue [pcm] (16 bits mono 16 kHz) jusqu'au bout ou jusqu'à annulation de la coroutine.
     * Avec une [commande], elle dure jusqu'à annulation (pause, saut, réécoute). [onProgress] reçoit l'avancement dans [0,1].
     */
    suspend fun play(pcm: ShortArray, commande: Commande? = null, onProgress: (Float) -> Unit = {}): Unit = withContext(Dispatchers.IO) {
        val attrsBuilder = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            attrsBuilder.setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_NONE)
        }
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(RATE)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()
        val minBuf = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val track = AudioTrack.Builder()
            .setAudioAttributes(attrsBuilder.build())
            .setAudioFormat(format)
            .setBufferSizeInBytes(maxOf(minBuf, 4096))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        try {
            track.play()
            val chunk = 1600
            var pos = 0
            while (isActive) {
                if (commande != null) {
                    commande.saut?.let { s ->
                        commande.saut = null
                        pos = (s.coerceIn(0f, 1f) * pcm.size).toInt()
                        track.pause(); track.flush(); track.play()
                        onProgress(pos / pcm.size.toFloat())
                    }
                    if (commande.enPause) {
                        track.pause()
                        while (commande.enPause && commande.saut == null && isActive) delay(40)
                        if (!commande.enPause) track.play()
                        continue
                    }
                }
                if (pos >= pcm.size) {
                    if (commande == null) break
                    // Fin : on laisse sortir les derniers sons, puis on attend une éventuelle réécoute.
                    delay(250)
                    commande.finie()
                    pos = 0
                    continue
                }
                val count = minOf(chunk, pcm.size - pos)
                val written = track.write(pcm, pos, count)
                if (written <= 0) break
                pos += written
                onProgress(pos / pcm.size.toFloat())
            }
        } finally {
            runCatching { track.stop() }
            track.release()
        }
    }
}
