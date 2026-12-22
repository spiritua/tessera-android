@file:OptIn(UnstableApi::class)

package com.spiritua.tessera.media

import com.spiritua.tessera.R
import com.spiritua.tessera.i18n.Tr
import android.graphics.Bitmap
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import com.spiritua.tessera.crypto.SegmentedReader
import java.io.IOException
import kotlin.math.max

/**
 * Vidéo scellée ouverte pour la lecture : le CHIFFRÉ est en mémoire (≤ 16 Mio), le clair n'existe
 * jamais en entier — seulement un segment de 64 Kio à la fois dans [reader], plus les tampons du
 * lecteur. Aucun fichier, aucun cache disque. [close] efface clé, segment et chiffré.
 */
class SealedVideo(
    private val ciphertext: ByteArray,
    val plainSize: Long,
    key: ByteArray,
    nonce: ByteArray,
    aad: ByteArray,
    val durationMs: Long,
    val width: Int,
    val height: Int,
) : AutoCloseable {
    val reader = SegmentedReader(ciphertext, plainSize, key, nonce, aad)

    /** Adresse fictive (jamais résolue hors de l'appli) : la donnée vient de [dataSourceFactory]. */
    val uri: Uri = Uri.parse("tessera-scelle://video")

    /** Fabrique de sources Media3 qui déchiffrent à la volée. */
    val dataSourceFactory: DataSource.Factory = DataSource.Factory { SealedVideoDataSource(reader) }

    /**
     * Image-clé à l'instant [timeUs] (pour la reconstruction en pièces de puzzle), lue par
     * MediaMetadataRetriever sur une [MediaDataSource] qui déchiffre à la volée : aucun fichier.
     */
    fun keyFrame(timeUs: Long = 0L, maxDim: Int = 1280): Bitmap? {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(SealedMediaDataSource(reader))
            val raw = r.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return null
            val scale = minOf(1f, maxDim.toFloat() / max(raw.width, raw.height))
            if (scale >= 1f) {
                raw
            } else {
                Bitmap.createScaledBitmap(raw, (raw.width * scale).toInt().coerceAtLeast(1), (raw.height * scale).toInt().coerceAtLeast(1), true)
                    .also { if (it !== raw) raw.recycle() }
            }
        } catch (e: Exception) {
            null
        } finally {
            runCatching { r.release() }
        }
    }

    override fun close() {
        reader.close()
        ciphertext.fill(0)
    }
}

/** Source Media3 sur le clair déchiffré à la volée (lecture séquentielle et sauts). */
class SealedVideoDataSource(private val reader: SegmentedReader) : BaseDataSource(/* isNetwork = */ false) {
    private var uri: Uri? = null
    private var position = 0L
    private var remaining = 0L
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        transferInitializing(dataSpec)
        if (dataSpec.position > reader.plainSize) {
            throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        }
        position = dataSpec.position
        val available = reader.plainSize - position
        remaining = if (dataSpec.length == C.LENGTH_UNSET.toLong()) available else minOf(dataSpec.length, available)
        opened = true
        transferStarted(dataSpec)
        return remaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        val n = try {
            reader.read(position, buffer, offset, minOf(length.toLong(), remaining).toInt())
        } catch (e: Exception) {
            // Segment altéré (authentification GCM) ou lecteur fermé (rebrouillage).
            throw DataSourceException(e, PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
        }
        if (n < 0) return C.RESULT_END_OF_INPUT
        position += n
        remaining -= n
        bytesTransferred(n)
        return n
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        uri = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }
}

/** Même chose pour les API Android (MediaMetadataRetriever) : image-clé sans fichier. */
class SealedMediaDataSource(private val reader: SegmentedReader) : MediaDataSource() {
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (position >= reader.plainSize) return -1
        var done = 0
        while (done < size) {
            val n = try {
                reader.read(position + done, buffer, offset + done, size - done)
            } catch (e: Exception) {
                throw IOException(Tr.s(R.string.segment_illisible), e)
            }
            if (n <= 0) break
            done += n
        }
        return if (done == 0) -1 else done
    }

    override fun getSize(): Long = reader.plainSize

    override fun close() = Unit
}
