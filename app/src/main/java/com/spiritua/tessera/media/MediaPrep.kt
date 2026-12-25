package com.spiritua.tessera.media

import com.spiritua.tessera.R
import com.spiritua.tessera.i18n.Tr
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.pdf.PdfRenderer
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.system.Os
import android.system.OsConstants
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.spiritua.tessera.audio.VoicePlayer
import com.spiritua.tessera.puzzle.BitmapLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.max

/**
 * Préparation des pièces jointes AVANT chiffrement, entièrement en mémoire :
 * photos réencodées (taille raisonnable, métadonnées EXIF — dont la position — supprimées),
 * fichiers lus avec un plafond, rendu d'un PDF en image pour le moteur puzzle.
 */
object MediaPrep {
    const val MAX_IMAGE_DIM = 1600
    const val JPEG_QUALITY = 82

    class Picked(val bytes: ByteArray, val name: String, val mime: String)

    class TooLargeException : IllegalArgumentException(Tr.s(R.string.fichier_trop_gros_16_mio))

    /** Réduit et réencode en JPEG (aucune métadonnée conservée). */
    fun jpeg(bmp: Bitmap, maxDim: Int = MAX_IMAGE_DIM, quality: Int = JPEG_QUALITY): ByteArray {
        val scale = minOf(1f, maxDim.toFloat() / max(bmp.width, bmp.height))
        val src = if (scale < 1f) {
            Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt().coerceAtLeast(1), (bmp.height * scale).toInt().coerceAtLeast(1), true)
        } else {
            bmp
        }
        val out = ByteArrayOutputStream()
        src.compress(Bitmap.CompressFormat.JPEG, quality, out)
        if (src !== bmp) src.recycle()
        return out.toByteArray()
    }

    /** Image quelconque (galerie) → JPEG réduit, orientation EXIF appliquée (Android 9+). */
    fun compressImage(bytes: ByteArray): ByteArray? {
        val bmp = image(bytes, MAX_IMAGE_DIM) ?: return null
        return try {
            jpeg(bmp)
        } finally {
            bmp.recycle()
        }
    }

    /** Image quelconque réduite à [maxDim], en mémoire seulement ; null si elle est illisible. */
    fun image(bytes: ByteArray, maxDim: Int): Bitmap? {
        val decoded: Bitmap? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
                    val w = info.size.width
                    val h = info.size.height
                    val scale = minOf(1f, maxDim.toFloat() / max(w, h))
                    if (scale < 1f) decoder.setTargetSize((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            }.getOrNull()
        } else {
            null
        }
        return decoded ?: BitmapLoader.decode(bytes, maxDim)
    }

    /** Lit un document choisi par l'utilisateur (sélecteur système), sans dépasser [maxBytes]. */
    fun readUri(context: Context, uri: Uri, maxBytes: Int): Picked {
        val resolver = context.contentResolver
        var name = "fichier"
        var declared = -1L
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val si = c.getColumnIndex(OpenableColumns.SIZE)
                if (ni >= 0) c.getString(ni)?.let { name = com.spiritua.tessera.security.InputRules.fileName(it) }
                if (si >= 0 && !c.isNull(si)) declared = c.getLong(si)
            }
        }
        if (declared > maxBytes) throw TooLargeException()
        val mime = resolver.getType(uri) ?: "application/octet-stream"
        val out = ByteArrayOutputStream()
        resolver.openInputStream(uri)?.use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                if (out.size() + n > maxBytes) throw TooLargeException()
                out.write(buf, 0, n)
            }
        } ?: throw IllegalStateException(Tr.s(R.string.fichier_illisible_2))
        return Picked(out.toByteArray(), name.take(120), mime.take(80))
    }

    /**
     * Première page d'un PDF en image (pour le puzzle). Android 11+ : fichier anonyme en mémoire (memfd),
     * jamais sur le disque ; avant : fichier temporaire privé effacé aussitôt.
     */
    fun pdfFirstPage(bytes: ByteArray, width: Int, tmpDir: File): Bitmap? {
        var tmp: File? = null
        return try {
            val pfd: ParcelFileDescriptor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val fd = Os.memfd_create("tessera-pdf", 0)
                try {
                    var off = 0
                    while (off < bytes.size) off += Os.write(fd, bytes, off, bytes.size - off)
                    Os.lseek(fd, 0L, OsConstants.SEEK_SET)
                    ParcelFileDescriptor.dup(fd)
                } finally {
                    Os.close(fd)
                }
            } else {
                val f = File.createTempFile("piece", ".bin", tmpDir).also { tmp = it }
                f.writeBytes(bytes)
                ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
            }
            PdfRenderer(pfd).use { renderer ->
                if (renderer.pageCount < 1) return null
                renderer.openPage(0).use { page ->
                    val h = (width * page.height.toFloat() / page.width.coerceAtLeast(1)).toInt().coerceIn(1, width * 2)
                    val bmp = Bitmap.createBitmap(width, h, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bmp
                }
            }
        } catch (e: Exception) {
            null
        } finally {
            tmp?.let { f ->
                runCatching { f.writeBytes(ByteArray(f.length().toInt().coerceAtMost(16 shl 20))) }
                f.delete()
            }
        }
    }

    /** Carte descriptive d'un fichier sans aperçu (nom, type, taille) — dessinée pour le puzzle. */
    fun fileCard(name: String, mime: String, size: Long, w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(0xFF141716.toInt())
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2ED3A0.toInt(); style = Paint.Style.STROKE; strokeWidth = w / 90f }
        val iw = w * 0.28f
        val left = (w - iw) / 2f
        val top = h * 0.16f
        c.drawRoundRect(left, top, left + iw, top + iw * 1.3f, w / 40f, w / 40f, p)
        val text = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply { color = 0xFFF3F5F4.toInt(); textSize = w / 16f }
        val body = "$name\n\n${humanSize(size)} · $mime\n\n" + Tr.s(R.string.file_preview_read_only)
        val layout = StaticLayout.Builder.obtain(body, 0, body.length, text, (w * 0.84f).toInt())
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .build()
        c.save()
        c.translate(w * 0.08f, top + iw * 1.3f + h * 0.05f)
        layout.draw(c)
        c.restore()
        return bmp
    }

    fun humanSize(size: Long): String = when {
        size >= 1 shl 20 -> Tr.s(R.string.size_mib, "%.1f".format(size / 1048576.0))
        size >= 1024 -> Tr.s(R.string.size_kib, size / 1024)
        else -> Tr.s(R.string.size_bytes, size)
    }
}

/**
 * Enregistrement d'un vocal en mémoire : PCM 16 bits mono 16 kHz (format de [VoicePlayer]).
 * Rien n'est écrit sur le disque ; la durée est plafonnée (taille des morceaux et quota).
 */
object VoiceRecorder {
    const val MAX_SECONDS = 60

    /**
     * Enregistre jusqu'à ce que [stop] passe à vrai ou que [MAX_SECONDS] soient atteintes.
     * [onLevel] : niveau (0..1) et secondes écoulées. Exige la permission RECORD_AUDIO (vérifiée avant).
     */
    @SuppressLint("MissingPermission")
    suspend fun record(stop: AtomicBoolean, onLevel: (Float, Int) -> Unit): ShortArray = withContext(Dispatchers.IO) {
        val rate = VoicePlayer.RATE
        val minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(MediaRecorder.AudioSource.MIC, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, max(minBuf, 4096) * 2)
        val total = ShortArray(rate * MAX_SECONDS)
        var pos = 0
        try {
            if (rec.state != AudioRecord.STATE_INITIALIZED) throw IllegalStateException(Tr.s(R.string.micro_indisponible_2))
            rec.startRecording()
            val buf = ShortArray(1600)
            while (isActive && !stop.get() && pos < total.size) {
                val n = rec.read(buf, 0, minOf(buf.size, total.size - pos))
                if (n <= 0) break
                buf.copyInto(total, pos, 0, n)
                pos += n
                var peak = 0
                for (i in 0 until n) peak = max(peak, abs(buf[i].toInt()))
                onLevel(peak / 32768f, pos / rate)
            }
            buf.fill(0)
        } finally {
            runCatching { rec.stop() }
            rec.release()
        }
        val out = total.copyOf(pos)
        total.fill(0)
        out
    }
}
