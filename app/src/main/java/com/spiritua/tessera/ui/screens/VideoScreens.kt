@file:OptIn(UnstableApi::class)

package com.spiritua.tessera.ui.screens

import com.spiritua.tessera.ui.components.PeekPrefs
import com.spiritua.tessera.puzzle.PeekLensMath
import com.spiritua.tessera.transport.firebase.FirebaseErrors
import com.spiritua.tessera.R
import androidx.compose.ui.res.stringResource
import com.spiritua.tessera.i18n.Tr
import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Paint
import android.net.Uri
import android.os.SystemClock
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.spiritua.tessera.data.ChatMessage
import com.spiritua.tessera.di.AppContainer
import com.spiritua.tessera.domain.ReadMode
import com.spiritua.tessera.media.SealedVideo
import com.spiritua.tessera.media.VideoPrep
import com.spiritua.tessera.puzzle.PuzzleEngine
import com.spiritua.tessera.security.BiometricGate
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.GhostButton
import com.spiritua.tessera.ui.components.JadeButton
import com.spiritua.tessera.ui.components.PuzzleCanvas
import com.spiritua.tessera.ui.components.TopBar
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ============================================================ Envoi (galerie ou caméra)

/**
 * Transcode (≤ 720p, ≤ 60 s, ≤ 16 Mio), chiffre par segments et envoie une vidéo. Le fichier
 * temporaire de transcodage est effacé de façon sûre dès le chiffrement terminé, succès ou échec.
 */
suspend fun sendVideo(
    container: AppContainer,
    context: Context,
    linkId: String,
    input: Uri,
    mode: ReadMode,
    reponseA: String? = null,
    onStatus: (String?) -> Unit,
): Result<Unit> = sendVideo(context, input, onStatus) { video ->
    container.messenger.sendVideo(linkId, video, mode, reponseA) { done, total -> onStatus(progressLabel(done, total)) }
}

/** Même préparation, vers un autre destinataire ([envoyer]) : un Cercle. */
suspend fun sendVideo(context: Context, input: Uri, onStatus: (String?) -> Unit, envoyer: suspend (VideoPrep.Prepared) -> Result<Unit>): Result<Unit> {
    var prepared: VideoPrep.Prepared? = null
    return try {
        onStatus(Tr.s(R.string.compression_video))
        prepared = VideoPrep.prepare(context, input) { pct -> onStatus(Tr.s(R.string.compression_video_2, pct)) }
        if (prepared.clipped) onStatus(Tr.s(R.string.video_coupee_60_chiffrement)) else onStatus(Tr.s(R.string.chiffrement))
        envoyer(prepared)
    } catch (e: Exception) {
        Result.failure(e)
    } finally {
        val f = prepared?.file
        withContext(Dispatchers.IO + NonCancellable) { VideoPrep.secureDelete(f) }
    }
}

/** Filmer dans l'appli (CameraX) : enregistrement dans le cache privé, effacé aussitôt chiffré. */
@SuppressLint("MissingPermission")
@Composable
fun VideoCameraScreen(container: AppContainer, linkId: String, onBack: () -> Unit, onSent: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    fun has(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    var camOk by remember { mutableStateOf(has(Manifest.permission.CAMERA)) }
    var micOk by remember { mutableStateOf(has(Manifest.permission.RECORD_AUDIO)) }
    var mode by remember { mutableStateOf(ReadMode.MURMURE) }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf<Recording?>(null) }
    var seconds by remember { mutableIntStateOf(0) }
    val capture = remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    val rawFile = remember { mutableStateOf<File?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        container.sessionLock.endExternal()
        camOk = res[Manifest.permission.CAMERA] ?: camOk
        micOk = res[Manifest.permission.RECORD_AUDIO] ?: micOk
    }
    LaunchedEffect(Unit) {
        if (!camOk || !micOk) {
            container.sessionLock.beginExternal()
            launcher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
        }
    }
    val previewView = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    if (camOk) {
        DisposableEffect(owner) {
            val future = ProcessCameraProvider.getInstance(context)
            var provider: ProcessCameraProvider? = null
            future.addListener({
                val p = runCatching { future.get() }.getOrNull() ?: return@addListener
                provider = p
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                val recorder = Recorder.Builder()
                    .setQualitySelector(QualitySelector.from(Quality.HD, FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)))
                    .build()
                val vc = VideoCapture.withOutput(recorder)
                capture.value = vc
                runCatching {
                    p.unbindAll()
                    p.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, vc)
                }
            }, ContextCompat.getMainExecutor(context))
            onDispose {
                runCatching { recording?.stop() }
                capture.value = null
                runCatching { provider?.unbindAll() }
            }
        }
    }
    // Quitter l'écran sans envoyer : l'enregistrement brut est effacé.
    DisposableEffect(Unit) { onDispose { if (!busy) VideoPrep.secureDelete(rawFile.value) } }

    fun process(raw: File) {
        busy = true
        scope.launch {
            val r = try {
                sendVideo(container, context, linkId, Uri.fromFile(raw), mode) { status = it }
            } finally {
                withContext(Dispatchers.IO + NonCancellable) { VideoPrep.secureDelete(raw) }
                rawFile.value = null
            }
            busy = false
            if (r.isSuccess) onSent() else status = FirebaseErrors.safe(r.exceptionOrNull(), Tr.s(R.string.envoi_impossible))
        }
    }

    fun toggle() {
        val current = recording
        if (current != null) {
            current.stop()
            recording = null
            return
        }
        val vc = capture.value ?: return
        val file = VideoPrep.newTempFile(context)
        rawFile.value = file
        seconds = 0
        status = null
        val options = FileOutputOptions.Builder(file)
            .setDurationLimitMillis(VideoPrep.MAX_DURATION_MS)
            .setFileSizeLimit(200L shl 20)
            .build()
        val pending = vc.output.prepareRecording(context, options)
        recording = (if (micOk) pending.withAudioEnabled() else pending)
            .start(ContextCompat.getMainExecutor(context)) { event ->
                when (event) {
                    is VideoRecordEvent.Status -> seconds = (event.recordingStats.recordedDurationNanos / 1_000_000_000L).toInt()
                    is VideoRecordEvent.Finalize -> {
                        recording = null
                        val okEnd = !event.hasError() ||
                            event.error == VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED ||
                            event.error == VideoRecordEvent.Finalize.ERROR_FILE_SIZE_LIMIT_REACHED
                        if (okEnd && file.length() > 0) {
                            process(file)
                        } else {
                            VideoPrep.secureDelete(file)
                            rawFile.value = null
                            status = Tr.s(R.string.enregistrement_impossible)
                        }
                    }
                    else -> Unit
                }
            }
    }

    Backdrop {
        Column(Modifier.fillMaxSize().navigationBarsPadding()) {
            TopBar(stringResource(R.string.video_sceller), stringResource(R.string.pour_60_max_chiffree_avant, container.messenger.displayName(linkId)), onBack = if (busy) null else onBack)
            Box(
                Modifier.padding(horizontal = 20.dp).fillMaxWidth().weight(1f).clip(RoundedCornerShape(26.dp)).background(TColors.Deep),
                contentAlignment = Alignment.Center,
            ) {
                if (camOk) AndroidView({ previewView }, Modifier.fillMaxSize()) else Text(stringResource(R.string.autorise_camera_pour_filmer), style = TType.Body)
                if (recording != null) {
                    Text(
                        "● ${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')} / 1:00",
                        style = TType.Label.copy(color = TColors.Danger),
                        modifier = Modifier.align(Alignment.TopCenter).padding(12.dp),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            ModeChips(mode) { mode = it }
            if (!micOk && camOk) Text(stringResource(R.string.micro_non_autorise_video_sans), style = TType.Small, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            status?.let { Text(it, style = TType.Small.copy(color = TColors.Gold), modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) }
            Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                val rec = recording != null
                Box(
                    Modifier.size(74.dp).clip(CircleShape).background(if (busy || !camOk) TColors.Line else if (rec) TColors.Danger else TColors.Jade)
                        .border(3.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                        .clickable(enabled = !busy && camOk && capture.value != null) { toggle() },
                )
            }
            Text(
                stringResource(R.string.fichier_brut_reste_dans_espace),
                style = TType.Small, modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 12.dp),
            )
        }
    }
}

// ============================================================ Ouverture d'une vidéo scellée

/** Fenêtre de lecture d'une vidéo : Murmure 30 s, Souffle 60 s, Éclair = une lecture complète. */
private fun videoWindowMs(mode: ReadMode, durationMs: Long): Long =
    if (mode.singleView) (durationMs.coerceIn(1_000L, VideoPrep.MAX_DURATION_MS) + 2_000L) else mode.windowMs

private fun watermarkPaint(sizePx: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    color = android.graphics.Color.argb(46, 243, 245, 244)
    textSize = sizePx
}

/**
 * Lecture d'une vidéo scellée. Verrouillée : pièces de bruit dérivé du chiffré. Ouverture : biométrie,
 * téléchargement du chiffré (mémoire), image-clé déchiffrée à la volée et reconstruite en pièces,
 * puis lecture ExoPlayer sur une source qui déchiffre segment par segment. Révélation sous le doigt :
 * le bruit recouvre la vidéo sauf sous le doigt. À la fin de la fenêtre : lecteur libéré, clé et
 * chiffré effacés de la mémoire.
 */
@Composable
fun VideoOpenScreen(container: AppContainer, activity: FragmentActivity, message: ChatMessage, onBack: () -> Unit, onShare: (() -> Unit)?, source: SourceOuverture? = null) {
    val media = message.media ?: return
    val account by container.account.state.collectAsStateWithLifecycle()
    // Mode simple : sans empreinte ni compte à rebours (sauf Éclair).
    val permanent = account.simpleMode && !message.mode.singleView
    val cercle = account.peekReveal && !permanent
    val scope = rememberCoroutineScope()
    var phase by remember { mutableIntStateOf(0) } // 0 verrouillé, 1 reconstruction, 2 lecture, 3 rebrouillé
    var animKey by remember { mutableIntStateOf(0) }
    var secondsLeft by remember { mutableIntStateOf(0) }
    var windowMs by remember { mutableStateOf(message.mode.windowMs) }
    var error by remember { mutableStateOf<String?>(null) }
    val video = remember { mutableStateOf<SealedVideo?>(null) }
    val player = remember { mutableStateOf<ExoPlayer?>(null) }
    var peekOn by remember { mutableStateOf(false) }
    var peek by remember { mutableStateOf(Offset.Zero) }
    val peekCtx = LocalContext.current
    var peekFraction by remember { mutableFloatStateOf(PeekPrefs.load(peekCtx)) }
    var playing by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val viewW = with(density) { (maxWidth - 40.dp).toPx() }.toInt().coerceIn(200, 2000)
        val engineW = minOf(viewW, 640)
        val engineH = (engineW * 1.25f).toInt()
        val engine = remember(message.id) {
            PuzzleEngine(engineW, engineH, 400).also {
                it.prepare(media.ciphertext)
                it.peekMode = false // la vidéo gère elle-même la révélation sous le doigt
            }
        }
        // Bruit posé en place, qui recouvre la vidéo pendant la lecture (révélation sous le doigt).
        val cover = remember(message.id) {
            PuzzleEngine(engineW, engineH, 400, seed = media.ciphertext.contentHashCode().toLong()).also { it.prepare(media.ciphertext); it.assembleNoise() }
        }
        val watermark = remember { "@${account.handle.ifBlank { Tr.s(R.string.watermark_me) }} · ${SimpleDateFormat("dd/MM HH:mm", Locale.FRANCE).format(Date())}" }

        fun releasePlayback() {
            player.value?.let { p -> p.stop(); p.clearVideoSurface(); p.release() }
            player.value = null
            playing = false
            video.value?.close()
            video.value = null
        }
        DisposableEffect(Unit) {
            onDispose {
                releasePlayback()
                engine.release()
                cover.release()
            }
        }

        fun relock() {
            releasePlayback()
            engine.lock()
            phase = 3
            animKey++
            if (message.mode.singleView) { if (source != null) source.consommer() else container.vault.consumeSingleView(message.id) }
        }

        // Appli en arrière-plan (ou écran éteint) : rebrouillage immédiat, rien ne joue caché.
        val lifecycleOwner = LocalLifecycleOwner.current
        DisposableEffect(lifecycleOwner) {
            val obs = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_STOP && (phase == 1 || phase == 2)) relock()
            }
            lifecycleOwner.lifecycle.addObserver(obs)
            onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
        }

        LaunchedEffect(phase, permanent) {
            if (phase == 2) {
                val end = SystemClock.elapsedRealtime() + windowMs
                while (phase == 2) {
                    val left = ((end - SystemClock.elapsedRealtime()) / 1000).toInt()
                    secondsLeft = left.coerceAtLeast(0)
                    player.value?.let { p -> if (p.duration > 0) progress = (p.currentPosition.toFloat() / p.duration).coerceIn(0f, 1f) }
                    if (left <= 0 && !permanent) { relock(); break }
                    delay(250)
                }
            }
        }

        fun startPlayback() {
            val v = video.value ?: return
            val p = ExoPlayer.Builder(activity).build()
            p.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .setAllowedCapturePolicy(C.ALLOW_CAPTURE_BY_NONE) // aucune autre appli ne capte le son
                    .build(),
                true,
            )
            p.setMediaSource(ProgressiveMediaSource.Factory(v.dataSourceFactory).createMediaSource(MediaItem.fromUri(v.uri)))
            p.addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
                override fun onPlayerError(e: androidx.media3.common.PlaybackException) {
                    error = Tr.s(R.string.lecture_impossible_video_alteree)
                    relock()
                }
                override fun onPlaybackStateChanged(state: Int) {
                    // Éclair : une seule lecture complète, puis rebrouillage.
                    if (state == Player.STATE_ENDED && message.mode.singleView) relock()
                }
            })
            p.prepare()
            p.playWhenReady = true
            player.value = p
        }

        fun startOpen() {
            if (phase == 1 || phase == 2) return
            if (message.mode.singleView && message.opened) { error = Tr.s(R.string.eclair_cette_video_ne_ouvre); return }
            val go: () -> Unit = {
                phase = 1
                error = null
                // Ouverture notée AVANT l'affichage : un retrait arrivant maintenant sera refusé (déjà ouvert).
                if (source != null) source.noterOuvert() else scope.launch { container.messenger.markOpened(message) }
                scope.launch {
                    val v = if (source != null) source.lireVideo() else container.messenger.openVideo(message).getOrNull()
                    if (v == null) { error = Tr.s(R.string.dechiffrement_impossible_video_expiree_o); if (phase == 1) phase = 0; return@launch }
                    if (phase != 1) { v.close(); return@launch } // rebrouillé entre-temps (arrière-plan)
                    video.value = v
                    windowMs = videoWindowMs(message.mode, v.durationMs)
                    val frame = withContext(Dispatchers.Default) { v.keyFrame(0L, engineW * 2) }
                    if (phase != 1) { frame?.recycle(); return@launch }
                    if (frame == null) { releasePlayback(); error = Tr.s(R.string.video_illisible); phase = 0; return@launch }
                    // L'image-clé se reconstruit en pièces ; la lecture démarre quand le puzzle est posé.
                    engine.reveal(frame, SystemClock.uptimeMillis())
                    animKey++
                }
            }
            if (!account.simpleMode && account.biometricEnabled && BiometricGate.isAvailable(activity)) {
                BiometricGate.prompt(activity) { ok -> if (ok) go() else error = Tr.s(R.string.ouverture_annulee) }
            } else {
                go()
            }
        }

        Surveiller(phase == 1 || phase == 2) { if (phase == 1 || phase == 2) relock() }

        LaunchedEffect(permanent) {
            if (permanent) startOpen() else if (phase == 1 || phase == 2) relock()
        }

        Backdrop {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                val from = source?.de ?: container.vault.links.value.firstOrNull { it.id == message.linkId }?.name?.let { "@$it" } ?: "?"
                TopBar(stringResource(R.string.video_scellee), stringResource(R.string.dechiffree_sur_telephone_jamais_enregist, from), onBack = onBack) {
                    if (phase == 2 && !permanent) CountdownRing(secondsLeft, (windowMs / 1000).toInt())
                }
                Box(
                    Modifier.padding(horizontal = 20.dp).fillMaxWidth().aspectRatio(engineW / engineH.toFloat())
                        .clip(RoundedCornerShape(22.dp)).background(TColors.Deep).border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(22.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    val v = video.value
                    if (phase == 2 && v != null) {
                        val ratio = if (v.width > 0 && v.height > 0) v.width / v.height.toFloat() else 9f / 16f
                        AndroidView(
                            factory = { ctx -> TextureView(ctx) },
                            update = { tv -> player.value?.setVideoTextureView(tv) },
                            modifier = Modifier.aspectRatio(ratio),
                        )
                        // Calque de protection : bruit partout (révélation sous le doigt) + filigrane.
                        Canvas(
                            Modifier.fillMaxSize()
                                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                                .pointerInput(cercle) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        if (!cercle) return@awaitEachGesture
                                        peekOn = true
                                        peek = down.position
                                        val before = peekFraction
                                        var lastSpan = 0f
                                        while (true) {
                                            val ev = awaitPointerEvent()
                                            val pressed = ev.changes.filter { it.pressed }
                                            if (pressed.isEmpty()) break
                                            if (pressed.size >= 2) {
                                                // Pincement : même règle que les photos (30 % à 90 % de la petite dimension).
                                                val span = (pressed[0].position - pressed[1].position).getDistance()
                                                if (lastSpan > 0f && span > 0f) peekFraction = PeekLensMath.clamp(peekFraction * span / lastSpan)
                                                lastSpan = span
                                                peek = (pressed[0].position + pressed[1].position) / 2f
                                            } else {
                                                lastSpan = 0f
                                                peek = pressed[0].position
                                            }
                                            ev.changes.forEach { it.consume() }
                                        }
                                        peekOn = false
                                        if (peekFraction != before) PeekPrefs.save(peekCtx, peekFraction)
                                    }
                                },
                        ) {
                            val radius = size.minDimension * peekFraction / 2f
                            val center = Offset(peek.x, peek.y - radius * 0.45f)
                            drawIntoCanvas { canvas ->
                                val n = canvas.nativeCanvas
                                if (cercle) {
                                    n.save()
                                    n.scale(size.width / cover.width, size.height / cover.height)
                                    cover.draw(n)
                                    n.restore()
                                }
                            }
                            if (cercle && peekOn) {
                                // Bord adouci : le bruit s'efface en fondu radial (centre net, bord progressif).
                                drawCircle(
                                    Brush.radialGradient(
                                        0f to Color.Black, PeekLensMath.SOFT_START to Color.Black, 1f to Color.Transparent,
                                        center = center, radius = radius,
                                    ),
                                    radius, center, blendMode = BlendMode.DstOut,
                                )
                                drawCircle(Color.White.copy(alpha = 0.18f), radius, center, style = Stroke(1.dp.toPx()))
                            }
                            if (!cercle || peekOn) {
                                drawIntoCanvas { canvas ->
                                    val n = canvas.nativeCanvas
                                    val paint = watermarkPaint(size.width / 24f)
                                    n.save()
                                    n.rotate(-30f, size.width / 2f, size.height / 2f)
                                    var y = -size.height
                                    var row = 0
                                    val stepX = paint.measureText(watermark) + paint.textSize * 3f
                                    while (y < size.height * 2f) {
                                        var x = -size.width + if (row % 2 == 0) 0f else stepX / 2f
                                        while (x < size.width * 2f) { n.drawText(watermark, x, y, paint); x += stepX }
                                        y += paint.textSize * 5f
                                        row++
                                    }
                                    n.restore()
                                }
                            }
                        }
                    } else {
                        PuzzleCanvas(engine, animKey, Modifier.fillMaxSize()) {
                            if (phase == 1 && video.value != null) {
                                // Puzzle posé : l'image-clé n'est plus utile, la lecture prend le relais.
                                engine.lock()
                                phase = 2
                                startPlayback()
                            }
                        }
                    }
                }
                if (phase == 2) {
                    Box(Modifier.padding(horizontal = 20.dp, vertical = 8.dp).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(TColors.Line)) {
                        Box(Modifier.fillMaxWidth(progress).height(4.dp).background(TColors.Jade))
                    }
                }
                Spacer(Modifier.height(10.dp))
                Column(Modifier.padding(horizontal = 20.dp)) {
                    val text = when (phase) {
                        0 -> stringResource(R.string.pieces_chiffrees_bruit_vient_chiffre_2)
                        1 -> stringResource(R.string.pieces_image_cle_se_posent)
                        2 -> if (permanent) stringResource(R.string.mode_simple_visible) else if (cercle) stringResource(R.string.pose_doigt_pour_voir_rebrouillage, secondsLeft) else stringResource(R.string.rebrouillage_automatique_dans, secondsLeft)
                        else -> stringResource(R.string.rebrouille_cle_video_chiffree_ont)
                    }
                    Text(text, style = TType.Body)
                    error?.let { Text(it, style = TType.Small.copy(color = TColors.Gold)) }
                    Spacer(Modifier.height(14.dp))
                    if (phase == 2) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            GhostButton(if (playing) stringResource(R.string.pause) else stringResource(R.string.lecture), Modifier.weight(1f)) {
                                player.value?.let { p -> if (p.isPlaying) p.pause() else p.play() }
                            }
                            GhostButton(stringResource(R.string.rebrouiller), Modifier.weight(1f)) { relock() }
                        }
                        if (onShare != null) {
                            Spacer(Modifier.height(8.dp))
                            GhostButton(stringResource(R.string.demander_partager), Modifier.fillMaxWidth(), onClick = onShare)
                        }
                    } else {
                        JadeButton(
                            if (phase == 3) stringResource(R.string.rassembler_nouveau) else stringResource(R.string.rassembler_pieces),
                            Modifier.fillMaxWidth(),
                            enabled = phase != 1 && !(message.mode.singleView && (phase == 3 || message.opened)),
                        ) { startOpen() }
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}
