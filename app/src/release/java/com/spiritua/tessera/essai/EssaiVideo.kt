package com.spiritua.tessera.essai

import android.annotation.SuppressLint
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.spiritua.tessera.crypto.MediaCipher
import com.spiritua.tessera.crypto.SegmentedCipher
import com.spiritua.tessera.media.SealedVideo
import com.spiritua.tessera.media.VideoPrep
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

class EssaiVideo : FragmentActivity() {
    private fun dire(s: String) { Log.i("APPELS", s) }
    private suspend fun traiter(nom: String, uri: Uri): Boolean = try {
        val p = withTimeoutOrNull(120_000) { VideoPrep.prepare(this@EssaiVideo, uri) } ?: error("delai depasse")
        val key = MediaCipher.newKey(); val nonce = SegmentedCipher.newNonce(); val aad = "x".toByteArray()
        val taille = p.size
        val ct = withContext(Dispatchers.IO) { p.file.inputStream().buffered(SegmentedCipher.SEGMENT).use { SegmentedCipher.encrypt(it, taille, key, nonce, aad) } }
        val v = SealedVideo(ct, taille, key, nonce, aad, p.meta.durationMs, p.meta.displayWidth, p.meta.displayHeight)
        val img = withContext(Dispatchers.IO) { v.keyFrame(0L, 640) }
        dire("$nom : ${taille / 1024} Kio ${p.meta} image=${img?.width}x${img?.height}")
        VideoPrep.secureDelete(p.file); img != null
    } catch (e: Throwable) {
        var c: Throwable? = e; while (c != null) { dire("$nom ECHEC ${c.javaClass.name} : ${c.message}"); c.stackTrace.take(6).forEach { dire("    $it") }; c = c.cause }
        false
    }

    @SuppressLint("MissingPermission")
    private suspend fun filmer(): File? {
        val vue = PreviewView(this); setContentView(vue)
        val fp = ProcessCameraProvider.getInstance(this); val pret = CompletableDeferred<Unit>()
        fp.addListener({ pret.complete(Unit) }, ContextCompat.getMainExecutor(this)); pret.await()
        val preview = Preview.Builder().build().also { it.setSurfaceProvider(vue.surfaceProvider) }
        val rec = Recorder.Builder().setQualitySelector(QualitySelector.from(Quality.HD, FallbackStrategy.lowerQualityOrHigherThan(Quality.SD))).build()
        val vc = VideoCapture.withOutput(rec)
        fp.get().unbindAll(); fp.get().bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, vc)
        val f = VideoPrep.newTempFile(this); val fin = CompletableDeferred<String>()
        delay(2000)
        val r = vc.output.prepareRecording(this, FileOutputOptions.Builder(f).setDurationLimitMillis(VideoPrep.MAX_DURATION_MS).setFileSizeLimit(200L shl 20).build()).withAudioEnabled()
            .start(ContextCompat.getMainExecutor(this)) { e -> if (e is VideoRecordEvent.Finalize) fin.complete("erreur=${e.error} ${e.cause}") }
        delay(6000); r.stop()
        dire("filme : ${withTimeoutOrNull(20_000) { fin.await() }} ${f.length() / 1024} Kio")
        return f
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            delay(1500); var tout = true
            for (n in listOf("c_muette", "a1080", "b_tourne", "d_hevc")) {
                val f = File(cacheDir, "$n.mp4"); assets.open("essai/$n.mp4").use { i -> f.outputStream().use { i.copyTo(it) } }
                tout = traiter(n, Uri.fromFile(f)) && tout
            }
            try { val f = filmer(); if (f != null) tout = traiter("camera", Uri.fromFile(f)) && tout } catch (e: Throwable) { dire("camera ECHEC $e"); tout = false }
            dire("FIN tout=$tout")
        }
    }
}
