package com.spiritua.guetteur

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.RectF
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
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facedetector.FaceDetector
import com.google.mediapipe.tasks.vision.objectdetector.ObjectDetector
import java.util.concurrent.Executors

/** Résultat affiché. [cadres] en coordonnées 0..1 de [image] ; [image] n'existe que si l'aperçu est demandé. */
class Releve(val vue: Vue, val alerte: Raison?, val visages: List<RectF>, val telephones: List<RectF>, val image: Bitmap?, val ms: Long)

/**
 * La caméra avant, seulement tant qu'un message est ouvert. Chaque image est analysée en mémoire puis jetée :
 * rien n'est enregistré, et l'appli n'a pas d'accès à Internet.
 */
class Oeil(private val context: Context, private val owner: LifecycleOwner, private val onReleve: (Releve) -> Unit, private val onErreur: (String) -> Unit) {
    @Volatile var sensibilite = Sensibilite.MOYENNE
    @Volatile var apercu = false
    private val fil = Executors.newSingleThreadExecutor()
    private val main = ContextCompat.getMainExecutor(context)
    private var provider: ProcessCameraProvider? = null
    private var visages: FaceDetector? = null
    private var objets: ObjectDetector? = null
    private val vigie = Vigie()
    private val infra = Infrarouge()
    private var derniere = 0L
    @Volatile private var ferme = false

    fun ouvrir() {
        fil.execute {
            try {
                visages = FaceDetector.createFromOptions(context, FaceDetector.FaceDetectorOptions.builder()
                    .setBaseOptions(BaseOptions.builder().setModelAssetPath("visages.tflite").build())
                    .setRunningMode(RunningMode.VIDEO).setMinDetectionConfidence(0.3f).build())
                objets = ObjectDetector.createFromOptions(context, ObjectDetector.ObjectDetectorOptions.builder()
                    .setBaseOptions(BaseOptions.builder().setModelAssetPath("objets.tflite").build())
                    .setRunningMode(RunningMode.VIDEO).setScoreThreshold(0.15f).setMaxResults(3)
                    .setCategoryAllowlist(listOf("cell phone")).build())
            } catch (e: Throwable) { main.execute { onErreur("Détection indisponible : ${e.message}") } }
        }
        val f = ProcessCameraProvider.getInstance(context)
        f.addListener({
            if (ferme) return@addListener
            try {
                val p = f.get(); provider = p
                val a = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(ResolutionStrategy(Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build())
                    .build()
                a.setAnalyzer(fil) { analyser(it) }
                p.unbindAll()
                p.bindToLifecycle(owner, CameraSelector.DEFAULT_FRONT_CAMERA, a)
            } catch (e: Exception) { onErreur("Caméra avant indisponible.") }
        }, main)
    }

    private fun analyser(proxy: ImageProxy) {
        val t = SystemClock.uptimeMillis()
        val fd = visages; val od = objets
        if (ferme || fd == null || od == null || t - derniere < 110) { proxy.close(); return }
        derniere = t
        try {
            val brut = proxy.toBitmap()
            val m = Matrix().apply { postRotate(proxy.imageInfo.rotationDegrees.toFloat()); postScale(-1f, 1f) }
            proxy.close()
            val b = Bitmap.createBitmap(brut, 0, 0, brut.width, brut.height, m, true).let { if (it.config == Bitmap.Config.ARGB_8888) it else it.copy(Bitmap.Config.ARGB_8888, false) }
            if (b !== brut) brut.recycle()
            val img = BitmapImageBuilder(b).build()
            val vs = fd.detectForVideo(img, t).detections()
            val os = od.detectForVideo(img, t).detections()
            val petit = Bitmap.createScaledBitmap(b, b.width / 2, b.height / 2, true)
            val px = IntArray(petit.width * petit.height); petit.getPixels(px, 0, petit.width, 0, 0, petit.width, petit.height)
            for (i in px.indices) { val p = px[i]; px[i] = maxOf(p shr 16 and 255, p shr 8 and 255, p and 255) }
            val ir = infra.voir(px, petit.width, petit.height)
            fun norme(r: RectF) = RectF(r.left / b.width, r.top / b.height, r.right / b.width, r.bottom / b.height)
            val vue = Vue(vs.map { it.categories().firstOrNull()?.score() ?: 0f }, os.maxOfOrNull { it.categories().firstOrNull()?.score() ?: 0f } ?: 0f, ir)
            val s = sensibilite
            val r = Releve(
                vue, vigie.voir(vue, s, t),
                vs.filter { (it.categories().firstOrNull()?.score() ?: 0f) >= s.visage }.map { norme(it.boundingBox()) },
                os.filter { (it.categories().firstOrNull()?.score() ?: 0f) >= s.telephone }.map { norme(it.boundingBox()) },
                if (apercu) petit else null, SystemClock.uptimeMillis() - t,
            )
            if (!apercu) petit.recycle()
            main.execute { if (!ferme) onReleve(r) }
        } catch (e: Throwable) { runCatching { proxy.close() }; main.execute { if (!ferme) onErreur("Analyse impossible : ${e.message}") } }
    }

    fun fermer() {
        ferme = true
        runCatching { provider?.unbindAll() }
        fil.execute { runCatching { visages?.close() }; runCatching { objets?.close() } }
        fil.shutdown()
    }
}
