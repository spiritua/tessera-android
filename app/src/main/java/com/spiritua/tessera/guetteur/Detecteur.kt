package com.spiritua.tessera.guetteur

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import org.tensorflow.lite.Interpreter

/**
 * Détection de visages (BlazeFace) et de téléphones (EfficientDet-Lite0), modèles de Google sous licence
 * Apache 2.0, exécutés par LiteRT SUR LE TÉLÉPHONE.
 *
 * MediaPipe Tasks, qui sait lire ces modèles tout seul, n'est volontairement PAS utilisé : il embarque un envoi
 * de statistiques à Google. LiteRT est un simple moteur de calcul, sans accès réseau.
 */
class Detecteur(context: Context) : Closeable {
    private val visages = moteur(context, "guetteur/visages.tflite")
    private val objets = moteur(context, "guetteur/objets.tflite")

    private val entreeV = tampon(COTE_V * COTE_V * 3)
    private val entreeO = tampon(COTE_O * COTE_O * 3)
    private val cadres = tampon(ANCRES_V * 16)
    private val notesV = tampon(ANCRES_V)
    private val sortieNotes = (0 until objets.outputTensorCount).first { objets.getOutputTensor(it).shape().last() == CLASSES }
    private val ancresO = objets.getOutputTensor(sortieNotes).shape()[1]
    private val notesO = tampon(ancresO * CLASSES)
    private val sortieCadres = (0 until visages.outputTensorCount).first { visages.getOutputTensor(it).shape().last() == 16 }

    private val imgV = Bitmap.createBitmap(COTE_V, COTE_V, Bitmap.Config.ARGB_8888)
    private val imgO = Bitmap.createBitmap(COTE_O, COTE_O, Bitmap.Config.ARGB_8888)
    private val pixV = IntArray(COTE_V * COTE_V)
    private val pixO = IntArray(COTE_O * COTE_O)
    private val lisse = Paint(Paint.FILTER_BITMAP_FLAG)

    /** Confiance (0..1) qu'un téléphone soit visible. */
    fun telephone(b: Bitmap): Float {
        Canvas(imgO).drawBitmap(b, null, RectF(0f, 0f, COTE_O.toFloat(), COTE_O.toFloat()), lisse)
        remplir(imgO, pixO, entreeO)
        notesO.rewind()
        objets.runForMultipleInputsOutputs(arrayOf<Any>(entreeO), mapOf<Int, Any>(sortieNotes to notesO))
        var m = 0f
        for (a in 0 until ancresO) m = max(m, notesO.getFloat((a * CLASSES + TELEPHONE) * 4))
        return m
    }

    /** Confiance de chaque visage distinct, du plus sûr au moins sûr. */
    fun visages(b: Bitmap, seuil: Float = 0.3f): List<Float> {
        // Image entière gardée en proportion, centrée sur fond noir.
        val k = COTE_V / max(b.width, b.height).toFloat()
        val w = b.width * k; val h = b.height * k
        val x0 = (COTE_V - w) / 2; val y0 = (COTE_V - h) / 2
        imgV.eraseColor(0xFF000000.toInt())
        Canvas(imgV).drawBitmap(b, null, RectF(x0, y0, x0 + w, y0 + h), lisse)
        remplir(imgV, pixV, entreeV)
        cadres.rewind(); notesV.rewind()
        visages.runForMultipleInputsOutputs(arrayOf<Any>(entreeV), mapOf<Int, Any>(sortieCadres to cadres, 1 - sortieCadres to notesV))
        val trouves = ArrayList<Pair<Float, RectF>>()
        for (i in 0 until ANCRES_V) {
            val note = 1f / (1f + exp(-notesV.getFloat(i * 4).coerceIn(-100f, 100f)))
            if (note < seuil) continue
            // 512 premières ancres : grille 16 × 16, 2 par case ; ensuite 8 × 8, 6 par case.
            val (n, c) = if (i < 512) 16 to i / 2 else 8 to (i - 512) / 6
            val cx = cadres.getFloat(i * 64) / COTE_V + (c % n + 0.5f) / n
            val cy = cadres.getFloat(i * 64 + 4) / COTE_V + (c / n + 0.5f) / n
            val lw = cadres.getFloat(i * 64 + 8) / COTE_V; val lh = cadres.getFloat(i * 64 + 12) / COTE_V
            trouves += note to RectF(cx - lw / 2, cy - lh / 2, cx + lw / 2, cy + lh / 2)
        }
        val gardes = ArrayList<Pair<Float, RectF>>()
        for (t in trouves.sortedByDescending { it.first }) if (gardes.all { recouvrement(it.second, t.second) < 0.3f }) gardes += t
        return gardes.map { it.first }
    }

    private fun recouvrement(a: RectF, b: RectF): Float {
        val i = max(0f, min(a.right, b.right) - max(a.left, b.left)) * max(0f, min(a.bottom, b.bottom) - max(a.top, b.top))
        return i / (a.width() * a.height() + b.width() * b.height() - i).coerceAtLeast(1e-6f)
    }

    private fun remplir(img: Bitmap, pix: IntArray, vers: ByteBuffer) {
        img.getPixels(pix, 0, img.width, 0, 0, img.width, img.height)
        vers.rewind()
        for (p in pix) {
            vers.putFloat(((p shr 16 and 255) - 127.5f) / 127.5f)
            vers.putFloat(((p shr 8 and 255) - 127.5f) / 127.5f)
            vers.putFloat(((p and 255) - 127.5f) / 127.5f)
        }
        vers.rewind()
    }

    override fun close() { visages.close(); objets.close() }

    private companion object {
        const val COTE_V = 128
        const val COTE_O = 320
        const val ANCRES_V = 896
        const val CLASSES = 90
        /** « cell phone » dans les 90 classes du modèle (COCO). */
        const val TELEPHONE = 76

        fun tampon(floats: Int): ByteBuffer = ByteBuffer.allocateDirect(floats * 4).order(ByteOrder.nativeOrder())
        fun moteur(c: Context, nom: String): Interpreter {
            val o = c.assets.open(nom).use { it.readBytes() }
            return Interpreter(ByteBuffer.allocateDirect(o.size).order(ByteOrder.nativeOrder()).put(o).also { it.rewind() }, Interpreter.Options().setNumThreads(2))
        }
    }
}
