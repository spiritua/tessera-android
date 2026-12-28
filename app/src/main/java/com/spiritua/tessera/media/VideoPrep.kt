@file:OptIn(UnstableApi::class)

package com.spiritua.tessera.media

import com.spiritua.tessera.R
import com.spiritua.tessera.i18n.Tr
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.InAppMp4Muxer
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Préparation d'une vidéo AVANT chiffrement : transcodage Media3 Transformer en H.264/AAC,
 * 720p au plus (petit côté), 60 s au plus, 16 Mio au plus, métadonnées retirées (position GPS,
 * dates, XMP).
 *
 * Transformer n'écrit que dans un fichier : la sortie va dans un fichier temporaire du cache PRIVÉ
 * de l'appli (dossier [TEMP_DIR]), lu puis chiffré aussitôt, et effacé de façon sûre
 * ([secureDelete] : réécriture par des zéros, synchronisation, suppression). Les restes éventuels
 * (appli tuée en plein transcodage) sont effacés au démarrage suivant ([wipeTemp]).
 */
object VideoPrep {
    const val MAX_DURATION_MS = 60_000L
    const val SHORT_SIDE = 720
    /** ≤ 16 Mio de clair : le chiffré par segments (+16 o / 64 Kio) tient dans 64 morceaux de 256 Kio. */
    const val MAX_BYTES: Long = (16L shl 20) - 8192
    private const val VIDEO_BITRATE = 1_800_000   // 60 s × (1,8 + 0,13 Mbit/s) ≈ 14,5 Mo
    private const val VIDEO_BITRATE_LOW = 900_000
    private const val TEMP_DIR = "vscelle"

    class TooLargeException : IllegalArgumentException(Tr.s(R.string.video_trop_lourde_meme_compressee))

    data class Meta(val durationMs: Long, val width: Int, val height: Int, val rotation: Int) {
        /** Largeur et hauteur telles qu'affichées (rotation appliquée). */
        val displayWidth: Int get() = if (rotation % 180 != 0) height else width
        val displayHeight: Int get() = if (rotation % 180 != 0) width else height
    }

    /** Vidéo prête à chiffrer : fichier temporaire privé (à effacer par [secureDelete]). */
    class Prepared(val file: File, val meta: Meta, val clipped: Boolean) {
        val size: Long get() = file.length()
    }

    private fun tempDir(context: Context): File = File(context.cacheDir, TEMP_DIR).apply { mkdirs() }

    /** Préfixe d'au moins 3 lettres, exigé par Android : avec « v », tout envoi de vidéo échouait (24/12/2026). */
    fun newTempFile(context: Context, suffix: String = ".mp4"): File = File.createTempFile("video", suffix, tempDir(context))

    /** Réécrit le fichier par des zéros, force l'écriture, puis le supprime (au mieux sur mémoire flash). */
    fun secureDelete(file: File?) {
        if (file == null || !file.exists()) return
        runCatching {
            RandomAccessFile(file, "rw").use { raf ->
                val zeros = ByteArray(64 * 1024)
                var left = raf.length()
                raf.seek(0)
                while (left > 0) {
                    val n = minOf(left, zeros.size.toLong()).toInt()
                    raf.write(zeros, 0, n)
                    left -= n
                }
                raf.fd.sync()
            }
        }
        file.delete()
    }

    /** Efface les fichiers temporaires vidéo restants (démarrage, effacement total). */
    fun wipeTemp(context: Context) {
        File(context.cacheDir, TEMP_DIR).listFiles()?.forEach { secureDelete(it) }
        // Android 10 et avant : PDF en clair le temps du rendu (MediaPrep.pdfFirstPage), appli tuée au milieu.
        context.noBackupFilesDir.listFiles { f -> f.isFile && f.name.startsWith("piece") && f.name.endsWith(".bin") }?.forEach { secureDelete(it) }
    }

    fun meta(context: Context, uri: Uri): Meta? = runCatching {
        MediaMetadataRetriever().let { r ->
            try {
                r.setDataSource(context, uri)
                readMeta(r)
            } finally {
                r.release()
            }
        }
    }.getOrNull()

    fun meta(file: File): Meta? = runCatching {
        MediaMetadataRetriever().let { r ->
            try {
                r.setDataSource(file.absolutePath)
                readMeta(r)
            } finally {
                r.release()
            }
        }
    }.getOrNull()

    private fun readMeta(r: MediaMetadataRetriever): Meta? {
        val w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: return null
        val h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: return null
        val d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
        return Meta(d, w, h, rot)
    }

    /**
     * Transcode [input] (galerie ou fichier temporaire de la caméra) vers un fichier temporaire privé.
     * Garde [maxMs] au plus à partir de [debutMs]. [onProgress] : pourcentage 0..100. En cas d'échec, aucun fichier ne reste.
     */
    suspend fun prepare(context: Context, input: Uri, debutMs: Long = 0L, maxMs: Long = MAX_DURATION_MS, onProgress: (Int) -> Unit = {}): Prepared {
        val app = context.applicationContext
        val source = withContext(Dispatchers.IO) { meta(app, input) } ?: throw IllegalArgumentException(Tr.s(R.string.video_illisible))
        val clipped = source.durationMs > maxMs + 500
        for (bitrate in intArrayOf(VIDEO_BITRATE, VIDEO_BITRATE_LOW)) {
            val out = withContext(Dispatchers.IO) { newTempFile(app) }
            try {
                transcode(app, input, source, out, bitrate, debutMs, maxMs, onProgress)
                val size = out.length()
                if (size in 1..MAX_BYTES) {
                    val m = withContext(Dispatchers.IO) { meta(out) } ?: source
                    return Prepared(out, m, clipped)
                }
                withContext(Dispatchers.IO) { secureDelete(out) }
            } catch (e: Throwable) {
                withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) { secureDelete(out) }
                throw e
            }
        }
        throw TooLargeException()
    }

    private suspend fun transcode(context: Context, input: Uri, source: Meta, out: File, bitrate: Int, debutMs: Long, maxMs: Long, onProgress: (Int) -> Unit) =
        withContext(Dispatchers.Main) {
            val item = MediaItem.Builder()
                .setUri(input)
                .apply {
                    if (source.durationMs > maxMs) {
                        val debut = debutMs.coerceIn(0L, source.durationMs - maxMs)
                        setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionMs(debut).setEndPositionMs(debut + maxMs).build())
                    }
                }
                .build()
            val shortSide = minOf(source.width, source.height)
            val effects = if (shortSide > SHORT_SIDE) Effects(listOf(), listOf(Presentation.createForShortSide(SHORT_SIDE))) else Effects.EMPTY
            val edited = EditedMediaItem.Builder(item).setEffects(effects).build()
            suspendCancellableCoroutine { cont ->
                val handler = Handler(Looper.getMainLooper())
                val holder = ProgressHolder()
                lateinit var transformer: Transformer
                val poll = object : Runnable {
                    override fun run() {
                        if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress)
                        if (cont.isActive) handler.postDelayed(this, 400)
                    }
                }
                transformer = Transformer.Builder(context)
                    .setVideoMimeType(MimeTypes.VIDEO_H264)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .setEncoderFactory(
                        DefaultEncoderFactory.Builder(context)
                            .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(bitrate).build())
                            .setEnableFallback(true)
                            .build(),
                    )
                    // Aucune métadonnée recopiée de la source (position, dates, XMP…).
                    .setMuxerFactory(InAppMp4Muxer.Factory(InAppMp4Muxer.MetadataProvider { entries -> entries.clear() }))
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            handler.removeCallbacks(poll)
                            if (cont.isActive) cont.resume(Unit)
                        }

                        override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                            handler.removeCallbacks(poll)
                            if (cont.isActive) cont.resumeWithException(IllegalStateException(Tr.s(R.string.compression_video_impossible), exportException))
                        }
                    })
                    .build()
                cont.invokeOnCancellation {
                    handler.post {
                        handler.removeCallbacks(poll)
                        runCatching { transformer.cancel() }
                    }
                }
                transformer.start(edited, out.absolutePath)
                handler.post(poll)
            }
        }
}
