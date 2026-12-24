package com.spiritua.tessera.guetteur

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.util.concurrent.Executors

/**
 * La caméra avant du Guetteur. Chaque image est analysée en mémoire puis effacée : jamais enregistrée, jamais
 * envoyée, jamais affichée. [onAlerte] et [onErreur] sont appelés sur le fil principal.
 */
class Oeil(
    private val context: Context,
    private val owner: LifecycleOwner,
    private val sensibilite: Sensibilite,
    private val onAlerte: (Raison) -> Unit,
    private val onErreur: () -> Unit,
) {
    private val fil = Executors.newSingleThreadExecutor()
    private val main = ContextCompat.getMainExecutor(context)
    private var provider: ProcessCameraProvider? = null
    private var analyse: ImageAnalysis? = null
    private var detecteur: Detecteur? = null
    private val vigie = Vigie()
    private val infra = Infrarouge()
    private var derniere = 0L
    @Volatile private var ferme = false

    fun ouvrir() {
        fil.execute { try { detecteur = Detecteur(context) } catch (_: Throwable) { erreur() } }
        val f = ProcessCameraProvider.getInstance(context)
        f.addListener({
            if (ferme) return@addListener
            try {
                val p = f.get()
                val a = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .setResolutionSelector(
                        ResolutionSelector.Builder().setResolutionStrategy(ResolutionStrategy(Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build(),
                    ).build()
                a.setAnalyzer(fil) { analyser(it) }
                p.bindToLifecycle(owner, CameraSelector.DEFAULT_FRONT_CAMERA, a)
                provider = p; analyse = a
            } catch (_: Exception) { erreur() }
        }, main)
    }

    private fun erreur() { main.execute { if (!ferme) onErreur() } }

    private fun analyser(proxy: ImageProxy) {
        val t = SystemClock.uptimeMillis()
        val d = detecteur
        if (ferme || d == null || t - derniere < PAS_MS) { proxy.close(); return }
        derniere = t
        try {
            val brut = proxy.use { it.toBitmap() }
            val m = Matrix().apply { postRotate(proxy.imageInfo.rotationDegrees.toFloat()) }
            val b = Bitmap.createBitmap(brut, 0, 0, brut.width, brut.height, m, true)
            if (b !== brut) brut.recycle()
            val vue = Vue(d.visages(b), d.telephone(b), infrarouge(b))
            b.recycle()
            vigie.voir(vue, sensibilite, t)?.let { r -> main.execute { if (!ferme) onAlerte(r) } }
        } catch (_: Throwable) { erreur() }
    }

    private fun infrarouge(b: Bitmap): Boolean {
        val p = Bitmap.createScaledBitmap(b, b.width / 2, b.height / 2, true)
        val px = IntArray(p.width * p.height)
        p.getPixels(px, 0, p.width, 0, 0, p.width, p.height)
        for (i in px.indices) { val c = px[i]; px[i] = maxOf(c shr 16 and 255, c shr 8 and 255, c and 255) }
        return infra.voir(px, p.width, p.height).also { p.recycle() }
    }

    fun fermer() {
        ferme = true
        runCatching { analyse?.let { provider?.unbind(it) } }
        fil.execute { runCatching { detecteur?.close() } }
        fil.shutdown()
    }

    private companion object { const val PAS_MS = 110L }
}
