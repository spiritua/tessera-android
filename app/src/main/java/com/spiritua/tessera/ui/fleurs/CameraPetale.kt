@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.spiritua.tessera.ui.fleurs

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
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
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.spiritua.tessera.R
import com.spiritua.tessera.fleurs.ReglesFleurs
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.media.MediaPrep
import com.spiritua.tessera.media.VideoPrep
import com.spiritua.tessera.security.SessionLock
import com.spiritua.tessera.ui.components.GhostButton
import com.spiritua.tessera.ui.components.LueurButton
import com.spiritua.tessera.ui.components.PhotoTaker
import com.spiritua.tessera.ui.components.RoundIconButton
import com.spiritua.tessera.ui.components.TIcons
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Tenir plus longtemps que ça filme au lieu de photographier. */
private const val APPUI_LONG_MS = 350L
private const val TOURNER = "M4 11a8 8 0 0 1 14-4.5L20 8M20 4v4h-4M20 13a8 8 0 0 1-14 4.5L4 16M4 20v-4h4"
private val ROUGE = Color(0xFFFF5D5D)

/** Efface un enregistrement brut sans bloquer l'écran. */
internal fun effacerBrut(f: File?) { if (f != null) Thread { VideoPrep.secureDelete(f) }.start() }

/**
 * Appareil photo du pétale : une touche photographie, maintenir filme (10 s au plus). La photo reste en mémoire ; la
 * vidéo passe par un fichier privé, effacé dès que le pétale est posé ou abandonné. Rien ne va dans la galerie.
 */
@SuppressLint("MissingPermission")
@Composable
internal fun CameraPetale(verrou: SessionLock, onFermer: () -> Unit, onGarder: (Choix) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    fun permis(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    var camera by remember { mutableStateOf(permis(Manifest.permission.CAMERA)) }
    var micro by remember { mutableStateOf(permis(Manifest.permission.RECORD_AUDIO)) }
    var modeVideo by remember { mutableStateOf(false) }
    var devant by remember { mutableStateOf(false) }
    var tenu by remember { mutableStateOf(false) }
    var occupe by remember { mutableStateOf(false) }
    var ecoule by remember { mutableLongStateOf(0L) }
    var message by remember { mutableStateOf<String?>(null) }
    var pris by remember { mutableStateOf<Choix?>(null) }
    var enregistre by remember { mutableStateOf<Recording?>(null) }
    var film by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    /** Certains téléphones ne savent pas préparer photo et vidéo ensemble : une seule à la fois, selon le mode. */
    var separes by remember { mutableStateOf(false) }
    val photo = remember { PhotoTaker() }
    val vie = remember { object { var fini = false; var donne = false } }

    val demande = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        verrou.endExternal()
        camera = permis(Manifest.permission.CAMERA)
        micro = permis(Manifest.permission.RECORD_AUDIO)
    }
    fun demander() {
        verrou.beginExternal()
        demande.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
    }
    LaunchedEffect(Unit) { if (!camera || !micro) demander() }

    val apercu = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            // Dessiné avec le reste de l'écran : les boutons restent toujours au-dessus.
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    val revue = pris != null
    if (camera && !revue) DisposableEffect(owner, devant, separes, separes && modeVideo) {
        var ferme = false
        var fournisseur: ProcessCameraProvider? = null
        val futur = ProcessCameraProvider.getInstance(context)
        futur.addListener({
            if (ferme) return@addListener
            val p = runCatching { futur.get() }.getOrNull() ?: run { message = Tr.s(R.string.fl_camera_indisponible); return@addListener }
            fournisseur = p
            val vue = Preview.Builder().build().also { it.setSurfaceProvider(apercu.surfaceProvider) }
            val image = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
            val video = VideoCapture.withOutput(
                Recorder.Builder().setQualitySelector(QualitySelector.from(Quality.HD, FallbackStrategy.lowerQualityOrHigherThan(Quality.SD))).build(),
            )
            val cote = if (devant) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
            val usages = if (!separes) arrayOf(vue, image, video) else if (modeVideo) arrayOf(vue, video) else arrayOf(vue, image)
            try {
                p.unbindAll()
                p.bindToLifecycle(owner, cote, *usages)
                photo.capture = image.takeIf { it in usages }
                film = video.takeIf { it in usages }
            } catch (_: Exception) {
                if (!separes) separes = true else message = Tr.s(R.string.fl_camera_indisponible)
            }
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            ferme = true
            photo.capture = null
            film = null
            runCatching { fournisseur?.unbindAll() }
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            vie.fini = true
            runCatching { enregistre?.stop() }
            if (!vie.donne) effacerBrut(pris?.brut)
        }
    }

    fun photographier() {
        if (occupe || enregistre != null || photo.capture == null) return
        occupe = true
        message = null
        photo.take { bmp ->
            scope.launch {
                val c = bmp?.let { b ->
                    withContext(Dispatchers.Default) {
                        try {
                            val jpeg = MediaPrep.jpeg(b)
                            MediaPrep.image(jpeg, 1280)?.let { Choix(it.asImageBitmap(), jpeg, it.width, it.height) }
                        } finally { b.recycle() }
                    }
                }
                occupe = false
                if (c != null) pris = c else message = Tr.s(R.string.capture_impossible)
            }
        }
    }

    fun filmer(maintenu: Boolean) {
        val f = film
        if (occupe || enregistre != null || f == null) return
        message = null
        ecoule = 0L
        tenu = maintenu
        val fichier = VideoPrep.newTempFile(context)
        val options = FileOutputOptions.Builder(fichier).setDurationLimitMillis(ReglesFleurs.VIDEO_MAX_MS).setFileSizeLimit(200L shl 20).build()
        val pret = f.output.prepareRecording(context, options)
        try {
            enregistre = (if (micro) pret.withAudioEnabled() else pret).start(ContextCompat.getMainExecutor(context)) { e ->
                if (e is VideoRecordEvent.Status) ecoule = e.recordingStats.recordedDurationNanos / 1_000_000L
                if (e is VideoRecordEvent.Finalize) {
                    enregistre = null
                    val duree = e.recordingStats.recordedDurationNanos / 1_000_000L
                    if (vie.fini) { effacerBrut(fichier); return@start }
                    // Limite atteinte ou appli quittée en filmant : ce qui est enregistré reste bon.
                    val bon = !e.hasError() || e.error == VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED ||
                        e.error == VideoRecordEvent.Finalize.ERROR_FILE_SIZE_LIMIT_REACHED || e.error == VideoRecordEvent.Finalize.ERROR_SOURCE_INACTIVE
                    if (duree < ReglesFleurs.VIDEO_MIN_MS) { effacerBrut(fichier); message = Tr.s(R.string.fl_trop_court); return@start }
                    if (!bon) { effacerBrut(fichier); message = Tr.s(R.string.enregistrement_impossible); return@start }
                    occupe = true
                    scope.launch {
                        val c = withContext(Dispatchers.IO) { choixVideo(context, Uri.fromFile(fichier), fichier) }
                        occupe = false
                        if (c != null) pris = c else { effacerBrut(fichier); message = Tr.s(R.string.enregistrement_impossible) }
                    }.invokeOnCompletion { if (it != null) effacerBrut(fichier) }
                }
            }
        } catch (_: Exception) {
            effacerBrut(fichier)
            message = Tr.s(R.string.enregistrement_impossible)
        }
    }

    fun reprendre() { effacerBrut(pris?.brut); pris = null; message = null; ecoule = 0L }

    BackHandler { if (pris != null) reprendre() else onFermer() }
    val choix = pris
    CameraVue(
        permise = camera, micro = micro, modeVideo = modeVideo, filme = enregistre != null, tenu = tenu, ecouleMs = ecoule, message = message, pris = choix,
        onMode = { modeVideo = it; message = null }, onTourner = { devant = !devant }, onAutoriser = ::demander,
        onPhoto = ::photographier, onFilmer = ::filmer, onArreter = { runCatching { enregistre?.stop() } },
        onReprendre = ::reprendre, onGarder = { choix?.let { vie.donne = true; onGarder(it) } }, onFermer = onFermer,
    ) {
        if (choix?.brut != null) LectureBrute(choix.brut, choix.largeur / choix.hauteur.coerceAtLeast(1).toFloat())
        else if (choix == null && camera) AndroidView({ apercu }, Modifier.fillMaxSize())
    }
}

/** La vidéo qui vient d'être filmée, rejouée en boucle avec son son. */
@Composable
private fun LectureBrute(fichier: File, ratio: Float) {
    val context: Context = LocalContext.current
    val lecteur = remember(fichier) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(fichier)))
            repeatMode = Player.REPEAT_MODE_ONE
            playWhenReady = true
            prepare()
        }
    }
    DisposableEffect(lecteur) { onDispose { lecteur.release() } }
    val vie = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(vie, lecteur) {
        val o = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP) lecteur.pause() else if (e == androidx.lifecycle.Lifecycle.Event.ON_START) lecteur.play()
        }
        vie.addObserver(o)
        onDispose { vie.removeObserver(o) }
    }
    AndroidView({ TextureView(it) }, Modifier.aspectRatio(ratio), update = { lecteur.setVideoTextureView(it) })
}

/** L'écran seul, sans caméra (captures d'écran). [vue] : aperçu en direct ou vidéo rejouée. */
@Composable
internal fun CameraVue(
    permise: Boolean, micro: Boolean, modeVideo: Boolean, filme: Boolean, tenu: Boolean, ecouleMs: Long, message: String?, pris: Choix?,
    onMode: (Boolean) -> Unit, onTourner: () -> Unit, onAutoriser: () -> Unit, onPhoto: () -> Unit, onFilmer: (Boolean) -> Unit, onArreter: () -> Unit,
    onReprendre: () -> Unit, onGarder: () -> Unit, onFermer: () -> Unit, vue: @Composable () -> Unit,
) {
    // Le fond avale les touches sans rien annoncer : un fond « cliquable » cacherait les boutons à TalkBack.
    Box(Modifier.fillMaxSize().background(Color(0xFF03060D)).pointerInput(Unit) { detectTapGestures { } }, contentAlignment = Alignment.Center) {
        vue()
        if (pris != null && pris.brut == null) Image(pris.apercu, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0f to Color(0xB003060D), 0.18f to Color.Transparent, 0.62f to Color.Transparent, 1f to Color(0xE603060D)),
            ),
        )
        if (!permise) Column(Modifier.widthIn(max = 420.dp).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(stringResource(R.string.fl_camera_refusee), style = TType.T16, textAlign = TextAlign.Center)
            LueurButton(stringResource(R.string.fl_autoriser), Modifier.fillMaxWidth(), onClick = onAutoriser)
        }
        Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().statusBarsPadding().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundIconButton(TIcons.Close, stringResource(R.string.fl_fermer_camera), onClick = onFermer)
            Spacer(Modifier.weight(1f))
            if (filme || (modeVideo && pris == null && permise)) Row(
                Modifier.clip(RoundedCornerShape(18.dp)).background(Color(0xB003060D)).padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                if (filme) Box(Modifier.size(10.dp).clip(CircleShape).background(ROUGE))
                Text("0:%02d / 0:10".format((ecouleMs / 1_000).coerceIn(0, 10)), style = TType.T15.copy(color = TColors.Texte))
            }
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.size(48.dp))
        }
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (pris != null) {
                if (pris.brut != null) {
                    val s = ((pris.dureeMs + 500) / 1_000).toInt().coerceIn(1, 10)
                    Text(pluralStringResource(R.plurals.fl_video_de, s, s), style = TType.T13.copy(color = TColors.Ivoire))
                }
                Row(Modifier.widthIn(max = 460.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GhostButton(stringResource(R.string.fl_reprendre), Modifier.weight(1f), onClick = onReprendre)
                    LueurButton(stringResource(if (pris.brut != null) R.string.fl_garder_video else R.string.fl_garder_photo), Modifier.weight(1f), onClick = onGarder)
                }
            } else if (permise) {
                Text(
                    message ?: when {
                        filme && tenu -> stringResource(R.string.fl_relache)
                        filme -> stringResource(R.string.fl_touche_arreter)
                        modeVideo -> stringResource(R.string.fl_touche_filmer)
                        else -> stringResource(R.string.fl_touche_photo)
                    },
                    style = TType.T13.copy(color = if (message != null) TColors.Or else TColors.Ivoire), textAlign = TextAlign.Center,
                )
                if (!micro && (modeVideo || filme)) Text(stringResource(R.string.micro_non_autorise_video_sans), style = TType.T13.copy(color = TColors.Or), textAlign = TextAlign.Center)
                Row(Modifier.heightIn(min = 52.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!filme) Row(Modifier.clip(RoundedCornerShape(26.dp)).background(Color(0x9003060D)).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ModeCamera(stringResource(R.string.fl_mode_photo), !modeVideo) { onMode(false) }
                        ModeCamera(stringResource(R.string.fl_mode_video), modeVideo) { onMode(true) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(34.dp), verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.size(56.dp))
                    Declencheur(modeVideo, filme, ecouleMs / ReglesFleurs.VIDEO_MAX_MS.toFloat(), onPhoto, onFilmer, onArreter)
                    Box(Modifier.size(56.dp).clip(CircleShape).background(if (filme) Color.Transparent else Color(0x9003060D)), contentAlignment = Alignment.Center) {
                        if (!filme) RoundIconButton(TOURNER, stringResource(R.string.fl_changer_camera), onClick = onTourner)
                    }
                }
            }
        }
    }
}

@Composable
private fun ModeCamera(texte: String, choisi: Boolean, onClick: () -> Unit) = Box(
    Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(22.dp)).background(if (choisi) TColors.Lueur else Color.Transparent)
        .clickable(role = Role.Tab, onClick = onClick).semantics { selected = choisi }.padding(horizontal = 20.dp),
    contentAlignment = Alignment.Center,
) { Text(texte, style = TType.T15.copy(color = if (choisi) TColors.Encre else TColors.Ivoire)) }

/** Bouton rond : toucher photographie (ou lance et arrête la vidéo) ; maintenir filme jusqu'au relâchement. */
@Composable
private fun Declencheur(modeVideo: Boolean, filme: Boolean, avance: Float, onPhoto: () -> Unit, onFilmer: (Boolean) -> Unit, onArreter: () -> Unit) {
    val dire = stringResource(if (filme) R.string.fl_arreter_video else if (modeVideo) R.string.fl_commencer_video else R.string.fl_prendre_photo)
    val enVideo by rememberUpdatedState(modeVideo)
    val enCours by rememberUpdatedState(filme)
    val photo by rememberUpdatedState(onPhoto)
    val filmer by rememberUpdatedState(onFilmer)
    val arreter by rememberUpdatedState(onArreter)
    fun toucher() { if (enCours) arreter() else if (enVideo) filmer(false) else photo() }
    Box(
        Modifier.size(92.dp).semantics(mergeDescendants = true) { role = Role.Button; contentDescription = dire; onClick { toucher(); true } }.pointerInput(Unit) {
            awaitEachGesture {
                val doigt = awaitFirstDown(requireUnconsumed = false).also { it.consume() }.id
                // Le doigt peut glisser hors du bouton : seul son départ de l'écran compte.
                suspend fun androidx.compose.ui.input.pointer.AwaitPointerEventScope.lever() {
                    while (true) {
                        val e = awaitPointerEvent()
                        e.changes.forEach { it.consume() }
                        if (e.changes.none { it.id == doigt && it.pressed }) return
                    }
                }
                if (enVideo || enCours) { lever(); toucher() }
                else if (withTimeoutOrNull(APPUI_LONG_MS) { lever(); true } == true) toucher()
                else { filmer(true); lever(); arreter() }
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val t = 5.dp.toPx()
            val d = size.minDimension - t * 1.4f
            val o = Offset((size.width - d) / 2, (size.height - d) / 2)
            drawCircle(Color(0x70FFFFFF), d / 2, style = Stroke(t))
            if (filme) drawArc(TColors.Lueur, -90f, 360f * avance.coerceIn(0f, 1f), false, o, Size(d, d), style = Stroke(t * 1.2f, cap = StrokeCap.Round))
        }
        val f = if (filme) RoundedCornerShape(8.dp) else CircleShape
        Box(Modifier.size(if (filme) 32.dp else 66.dp).clip(f).background(if (filme || modeVideo) ROUGE else TColors.Ivoire))
    }
}
