@file:OptIn(UnstableApi::class)

package com.spiritua.tessera.ui.fleurs

import android.graphics.Bitmap
import android.view.TextureView
import androidx.annotation.OptIn
import android.util.LruCache
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.scale
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.spiritua.tessera.R
import com.spiritua.tessera.fleurs.FleursMoteur
import com.spiritua.tessera.fleurs.Petale
import com.spiritua.tessera.fleurs.PetaleVu
import com.spiritua.tessera.fleurs.ReglesFleurs
import com.spiritua.tessera.media.MediaPrep
import com.spiritua.tessera.media.SealedVideo
import com.spiritua.tessera.ui.theme.TType
import com.spiritua.tessera.ui.theme.motionAllowed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/** Image prête à montrer ; [flou] : la même, minuscule, étirée derrière elle. [video] est à fermer. */
class ImagePetale(val image: ImageBitmap, val flou: ImageBitmap, val video: SealedVideo? = null)

/** Photos et vidéos déchiffrées pour l'écran, en mémoire seulement (remplaçable dans les captures d'écran). */
interface LecteurMedias {
    val arrivees: StateFlow<Int>
    suspend fun vignette(p: Petale): ImageBitmap?
    suspend fun ouvrir(p: Petale): ImagePetale?
}

val LocalMediasFleurs = staticCompositionLocalOf<LecteurMedias> {
    object : LecteurMedias {
        override val arrivees = MutableStateFlow(0)
        override suspend fun vignette(p: Petale): ImageBitmap? = null
        override suspend fun ouvrir(p: Petale): ImagePetale? = null
    }
}

/** Écran montré en exemple dans le guide : rien ne joue seul, le geste retour reste au guide. [petale] affiché, [commentaires] ouverts. */
class Vitrine(val petale: Int = 0, val commentaires: Boolean = false)

/** Null dans l'appli. */
val LocalVitrine = compositionLocalOf<Vitrine?> { null }

class MediasMoteur(private val moteur: FleursMoteur) : LecteurMedias {
    private val vignettes = LruCache<String, ImageBitmap>(48)
    override val arrivees get() = moteur.arrivees

    override suspend fun vignette(p: Petale): ImageBitmap? {
        vignettes[p.fichier]?.let { return it }
        val bmp = withContext(Dispatchers.Default) { image(p, 360)?.first } ?: return null
        return bmp.asImageBitmap().also { vignettes.put(p.fichier, it) }
    }

    override suspend fun ouvrir(p: Petale): ImagePetale? {
        // Écran quitté pendant l'ouverture : la vidéo (chiffré et clé) est refermée quand même.
        var res: ImagePetale? = null
        try { return withContext(Dispatchers.Default) { lire(p).also { res = it } } } catch (e: CancellationException) { res?.video?.close(); throw e }
    }

    private suspend fun lire(p: Petale): ImagePetale? {
        val (bmp, video) = image(p, 1280, garder = true) ?: return null
        return ImagePetale(bmp.asImageBitmap(), bmp.scale(24, (24 * bmp.height / bmp.width).coerceIn(1, 96)).asImageBitmap(), video)
    }

    private suspend fun image(p: Petale, max: Int, garder: Boolean = false): Pair<Bitmap, SealedVideo?>? {
        if (!p.video) {
            val jpeg = moteur.photo(p) ?: return null
            return try { (if (com.spiritua.tessera.puzzle.BitmapLoader.recevable(jpeg)) MediaPrep.image(jpeg, max) else null)?.let { it to null } } finally { jpeg.fill(0) }
        }
        val v = moteur.video(p) ?: return null
        val vue = v.keyFrame(0L, max)
        if (!garder || vue == null) v.close()
        return vue?.let { it to v.takeIf { garder } }
    }
}

/** Vignettes des pétales, rechargées quand une image arrive. */
@Composable
fun rememberVignettes(petales: List<PetaleVu>): Map<String, ImageBitmap> {
    val medias = LocalMediasFleurs.current
    val arrivees by medias.arrivees.collectAsState()
    val res = remember { mutableStateMapOf<String, ImageBitmap>() }
    LaunchedEffect(petales.map { it.petale.fichier }, arrivees) {
        for (p in petales) if (p.petale.fichier !in res) medias.vignette(p.petale)?.let { res[p.petale.fichier] = it }
    }
    return res
}

/**
 * Montre [p] ; [onFini] quand son temps est passé (photo : 3 s, vidéo : en entier). [entier] : l'image tient toute dans
 * l'écran, sur son propre flou ; sinon elle couvre la place. Une vidéo ne garde aucun fichier : elle se déchiffre en jouant.
 */
@Composable
fun MontrerPetale(p: Petale, pause: Boolean, modifier: Modifier = Modifier, entier: Boolean = true, son: Boolean = false, onFini: () -> Unit) {
    val medias = LocalMediasFleurs.current
    val context = LocalContext.current
    val anime = motionAllowed()
    val arrivees by medias.arrivees.collectAsState()
    val fini by rememberUpdatedState(onFini)
    var media by remember(p.id) { mutableStateOf<ImagePetale?>(null) }
    var lecteur by remember(p.id) { mutableStateOf<ExoPlayer?>(null) }
    var pret by remember(p.id) { mutableStateOf(false) }
    var illisible by remember(p.id) { mutableStateOf(false) }
    var visible by remember { mutableStateOf(true) }
    LaunchedEffect(p.id, arrivees) { if (media == null) media = medias.ouvrir(p) }
    val arret = pause || !visible || LocalVitrine.current != null

    val m = media
    DisposableEffect(p.id, m?.video) {
        val v = m?.video
        val x = v?.let {
            ExoPlayer.Builder(context).build().apply {
                setAudioAttributes(
                    AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).setAllowedCapturePolicy(C.ALLOW_CAPTURE_BY_NONE).build(),
                    /* handleAudioFocus = */ son,
                )
                volume = if (son) 1f else 0f
                setMediaSource(ProgressiveMediaSource.Factory(it.dataSourceFactory).createMediaSource(MediaItem.fromUri(it.uri)))
                addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) fini() }
                    override fun onRenderedFirstFrame() { pret = true }
                    // Vidéo illisible : son image reste, le temps d'une photo.
                    override fun onPlayerError(e: PlaybackException) { illisible = true }
                })
                prepare()
            }
        }
        lecteur = x
        onDispose {
            x?.release()
            lecteur = null
            v?.close()
        }
    }
    LaunchedEffect(lecteur, arret) { lecteur?.playWhenReady = !arret }
    // Appli en arrière-plan ou écran éteint : rien ne joue caché.
    val vie = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(vie) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) visible = false else if (e == Lifecycle.Event.ON_START) visible = true }
        vie.addObserver(o)
        onDispose { vie.removeObserver(o) }
    }
    // Photo : 3 s de temps réellement montré. Image encore en chemin : on l'attend un peu, puis on continue.
    var ecoule by remember(p.id) { mutableLongStateOf(0L) }
    val enVideo = m?.video != null && !illisible
    // Vidéo : jamais plus de 10 s, quoi qu'ait envoyé l'autre téléphone.
    LaunchedEffect(lecteur, enVideo) {
        val x = lecteur ?: return@LaunchedEffect
        if (!enVideo) return@LaunchedEffect
        while (x.currentPosition < ReglesFleurs.VIDEO_MAX_MS + 1_000) delay(200)
        fini()
    }
    LaunchedEffect(p.id, m == null, enVideo, arret) {
        if (arret || enVideo) return@LaunchedEffect
        val duree = if (m == null) ATTENTE_MS else ReglesFleurs.PHOTO_MS
        if (m != null && ecoule >= ReglesFleurs.PHOTO_MS) ecoule = 0L
        var avant = withFrameMillis { it }
        while (ecoule < duree) {
            delay(30)
            val t = withFrameMillis { it }
            ecoule += t - avant
            avant = t
        }
        ecoule = 0L
        fini()
    }

    Box(modifier.background(Color(0xFF05080F)), contentAlignment = Alignment.Center) {
        if (m == null) {
            Text(stringResource(R.string.fl_en_chemin), style = TType.T13)
            return@Box
        }
        val zoom = remember(p.id) { Animatable(1.01f) }
        LaunchedEffect(p.id, arret) { if (anime && !arret && m.video == null) zoom.animateTo(1.08f, tween(3_600, easing = LinearEasing)) }
        if (entier) Image(m.flou, null, Modifier.fillMaxSize().graphicsLayer { alpha = 0.45f; scaleX = 1.15f; scaleY = 1.15f }, contentScale = ContentScale.Crop)
        val v = m.video
        val x = lecteur
        if (v != null && x != null) {
            val ratio = m.image.width / m.image.height.toFloat()
            // Dans un creux rond, la vidéo couvre la place : elle dépasse et le cercle la coupe.
            AndroidView(
                factory = { TextureView(it) }, update = { x.setVideoTextureView(it) },
                modifier = if (entier) Modifier.aspectRatio(ratio) else Modifier.aspectRatio(1f).graphicsLayer { if (ratio < 1f) scaleY = 1f / ratio else scaleX = ratio },
            )
            if (pret && !illisible) return@Box
        }
        Image(m.image, null, Modifier.fillMaxSize().graphicsLayer { scaleX = zoom.value; scaleY = zoom.value }, contentScale = if (entier) ContentScale.Fit else ContentScale.Crop)
    }
}

private const val ATTENTE_MS = 8_000L
