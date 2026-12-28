package com.spiritua.tessera.ui.fleurs

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.spiritua.tessera.R
import com.spiritua.tessera.fleurs.AnneauVu
import com.spiritua.tessera.fleurs.FleursMoteur
import com.spiritua.tessera.fleurs.ReglesFleurs
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.media.MediaPrep
import com.spiritua.tessera.media.VideoPrep
import com.spiritua.tessera.security.SessionLock
import com.spiritua.tessera.ui.components.LField
import com.spiritua.tessera.ui.components.LueurButton
import com.spiritua.tessera.ui.components.RoundIconButton
import com.spiritua.tessera.ui.components.TIcon
import com.spiritua.tessera.ui.components.TIcons
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Photo ou vidéo choisie, pas encore posée. [brut] : fichier privé d'une vidéo filmée ici, à effacer ensuite. */
internal class Choix(
    val apercu: ImageBitmap, val jpeg: ByteArray?, val largeur: Int, val hauteur: Int, val video: Uri? = null, val dureeMs: Long = 0L, val brut: java.io.File? = null,
)

internal fun choixVideo(context: Context, uri: Uri, brut: java.io.File? = null): Choix? {
    val m = VideoPrep.meta(context, uri) ?: return null
    val vue = apercuVideo(context, uri, 0L) ?: return null
    return Choix(vue, null, m.displayWidth, m.displayHeight, uri, m.durationMs, brut)
}

private suspend fun lire(context: Context, uri: Uri): Choix? = withContext(Dispatchers.IO) {
    if (context.contentResolver.getType(uri)?.startsWith("video") == true) {
        choixVideo(context, uri)
    } else runCatching {
        val brut = MediaPrep.readUri(context, uri, 40 shl 20).bytes
        val jpeg = try { MediaPrep.compressImage(brut) } finally { brut.fill(0) } ?: return@withContext null
        val b = MediaPrep.image(jpeg, 720) ?: return@withContext null
        Choix(b.asImageBitmap(), jpeg, b.width, b.height)
    }.getOrNull()
}

private fun apercuVideo(context: Context, uri: Uri, ms: Long): ImageBitmap? = runCatching {
    val r = MediaMetadataRetriever()
    try {
        r.setDataSource(context, uri)
        val b = r.getFrameAtTime(ms * 1_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return null
        val k = minOf(1f, 720f / maxOf(b.width, b.height))
        Bitmap.createScaledBitmap(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), true).asImageBitmap()
    } finally { runCatching { r.release() } }
}.getOrNull()

/** Prépare puis pose le pétale ; renvoie de quoi l'annuler. Le fichier de travail d'une vidéo est effacé aussitôt. */
private suspend fun poser(context: Context, moteur: FleursMoteur, choix: Choix, debutMs: Long, texte: String, uids: List<String>, avance: (Int) -> Unit): Result<String> {
    if (choix.video == null) return moteur.poser(uids, FleursMoteur.Brut.Photo(choix.jpeg!!, choix.largeur, choix.hauteur), texte)
    var p: VideoPrep.Prepared? = null
    return try {
        p = VideoPrep.prepare(context, choix.video, debutMs, ReglesFleurs.VIDEO_MAX_MS, avance)
        moteur.poser(uids, FleursMoteur.Brut.Video(p.file, p.meta.durationMs, p.meta.displayWidth, p.meta.displayHeight), texte)
    } catch (e: CancellationException) { throw e } catch (e: Exception) { Result.failure(e) } finally {
        val f = p?.file
        withContext(Dispatchers.IO + NonCancellable) { VideoPrep.secureDelete(f) }
    }
}

/**
 * « Ton pétale » : une photo ou une vidéo (10 s au plus, passage au choix), une description, et sur quels Anneaux le poser.
 * [proches] : mes contacts, celui déjà choisi en premier.
 */
@Composable
fun ComposerPetale(moteur: FleursMoteur, verrou: SessionLock, proches: List<AnneauVu>, choisis: Set<String>, onFermer: () -> Unit, onPose: (String, Int) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var choix by remember { mutableStateOf<Choix?>(null) }
    var debut by remember { mutableLongStateOf(0L) }
    var statut by remember { mutableStateOf<String?>(null) }
    var occupe by remember { mutableStateOf(false) }
    var travail by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var camera by remember { mutableStateOf(false) }
    val clavier = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    // Vidéo filmée ici : son fichier privé disparaît dès qu'elle est posée, remplacée ou abandonnée.
    fun choisir(c: Choix) { choix?.brut?.takeIf { it != c.brut }?.let(::effacerBrut); choix = c; debut = 0L }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { effacerBrut(choix?.brut) } }
    // Fermer pendant la préparation l'abandonne : rien n'est posé.
    fun fermer() { travail?.cancel(); onFermer() }
    val selecteur = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        verrou.endExternal()
        if (uri != null) scope.launch {
            statut = Tr.s(R.string.preparation_photo)
            val c = lire(context, uri)
            c?.let(::choisir)
            statut = if (c == null) Tr.s(R.string.fl_illisible) else null
        }
    }
    // Aperçu du début choisi, une fois le doigt posé.
    LaunchedEffect(debut) {
        val c = choix ?: return@LaunchedEffect
        val v = c.video ?: return@LaunchedEffect
        delay(120)
        withContext(Dispatchers.IO) { apercuVideo(context, v, debut) }?.let { if (choix === c) choix = Choix(it, null, c.largeur, c.hauteur, v, c.dureeMs, c.brut) }
    }
    androidx.activity.compose.BackHandler { fermer() }
    ComposerVue(
        choix, debut, { debut = it }, proches, choisis, statut, occupe,
        onChoisir = {
            verrou.beginExternal()
            selecteur.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
        },
        onCamera = { clavier?.hide(); camera = true },
        onFermer = { fermer() },
        onPoser = { texte, uids ->
            val c = choix
            if (c != null) travail = scope.launch {
                occupe = true
                statut = Tr.s(R.string.chiffrement)
                val r = poser(context, moteur, c, debut, texte, uids) { statut = Tr.s(R.string.compression_video_2, it) }
                occupe = false
                r.onSuccess { onPose(it, uids.size) }.onFailure { statut = Tr.s(R.string.fl_echec_pose) }
            }
        },
    )
    if (camera) CameraPetale(verrou, onFermer = { camera = false }) { c -> camera = false; statut = null; choisir(c) }
}

@Composable
internal fun ComposerVue(
    choix: Choix?, debut: Long, onDebut: (Long) -> Unit, proches: List<AnneauVu>, choisis: Set<String>, statut: String?, occupe: Boolean,
    onChoisir: () -> Unit, onCamera: () -> Unit, onFermer: () -> Unit, onPoser: (String, List<String>) -> Unit,
) {
    var texte by remember { mutableStateOf("") }
    var uids by remember { mutableStateOf(choisis) }
    val fond = remember { MutableInteractionSource() }
    val carte = remember { MutableInteractionSource() }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xC003060D)).clickable(fond, null, onClick = onFermer), contentAlignment = Alignment.BottomCenter) {
        val forme = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
        Column(
            Modifier.widthIn(max = 680.dp).fillMaxWidth().heightIn(max = maxHeight * 0.94f).clip(forme).background(Color(0xFF0B1220)).border(1.dp, TColors.FiletVerre, forme)
                .clickable(carte, null) {}.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.fl_ton_petale), style = TType.T26, modifier = Modifier.weight(1f))
                RoundIconButton(TIcons.Close, stringResource(R.string.fermer), onClick = onFermer)
            }
            val r = RoundedCornerShape(18.dp)
            val galerie = stringResource(R.string.fl_galerie)
            val appareil = stringResource(R.string.fl_appareil_photo)
            if (choix == null) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Source(TIcons.Image, galerie, !occupe, Modifier.weight(1f), onChoisir)
                Source(TIcons.Camera, appareil, !occupe, Modifier.weight(1f), onCamera)
            } else Box(
                Modifier.fillMaxWidth().height(230.dp).clip(r).background(Color(0x10FFFFFF)).border(1.dp, TColors.FiletVerre, r),
                contentAlignment = Alignment.Center,
            ) {
                Image(choix.apercu, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                Row(Modifier.align(Alignment.BottomEnd).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Changer(TIcons.Image, galerie, !occupe, onChoisir)
                    Changer(TIcons.Camera, appareil, !occupe, onCamera)
                }
            }
            if (choix?.video != null && choix.dureeMs > ReglesFleurs.VIDEO_MAX_MS + 500) {
                val dernier = choix.dureeMs - ReglesFleurs.VIDEO_MAX_MS
                Text(stringResource(R.string.fl_passage, minutes(debut), minutes(debut + ReglesFleurs.VIDEO_MAX_MS)), style = TType.T13.copy(color = TColors.Texte2))
                val quoi = stringResource(R.string.fl_debut_passage)
                Slider(
                    value = debut.toFloat(), onValueChange = { onDebut(it.toLong()) }, valueRange = 0f..dernier.toFloat(), enabled = !occupe,
                    colors = SliderDefaults.colors(thumbColor = TColors.Lueur, activeTrackColor = TColors.Lueur, inactiveTrackColor = TColors.Zinc),
                    modifier = Modifier.semantics { contentDescription = quoi },
                )
            }
            LField(texte, { texte = it }, placeholder = stringResource(R.string.fl_description), maxLength = ReglesFleurs.DESCRIPTION_MAX)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                proches.forEach { p ->
                    val pris = p.uid in uids
                    val f = RoundedCornerShape(16.dp)
                    Column(
                        Modifier.widthIn(min = 92.dp, max = 130.dp).clip(f).background(if (pris) TColors.Lueur.copy(alpha = 0.16f) else Color(0xD6090F1D))
                            .border(1.dp, if (pris) TColors.Lueur else TColors.FiletVerre, f)
                            .clickable(enabled = !occupe, role = Role.Checkbox) { uids = if (pris) uids - p.uid else uids + p.uid }
                            .semantics { selected = pris }.padding(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        PortraitFleur(p.nom, p.animal, 44.dp)
                        Text(p.nom, style = TType.T13.copy(color = TColors.Texte), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(stringResource(R.string.fl_petale_n, if (p.petales.size >= ReglesFleurs.PETALES) 1 else p.petales.size + 1), style = TType.T13)
                    }
                }
            }
            Text(statut ?: stringResource(R.string.fl_chacun), style = TType.T13.copy(color = if (statut != null) TColors.Or else TColors.Texte2))
            LueurButton(
                when {
                    choix == null -> stringResource(R.string.fl_choisis_image)
                    uids.isEmpty() -> stringResource(R.string.fl_choisis_proche)
                    uids.size == 1 -> stringResource(R.string.fl_poser)
                    else -> stringResource(R.string.fl_poser_sur, uids.size)
                },
                Modifier.fillMaxWidth(), enabled = choix != null && uids.isNotEmpty() && !occupe,
            ) { onPoser(texte, uids.toList()) }
        }
    }
}

/** D'où vient le pétale : la galerie, ou l'appareil photo. */
@Composable
private fun Source(icone: String, texte: String, actif: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val r = RoundedCornerShape(18.dp)
    Column(
        modifier.heightIn(min = 120.dp).clip(r).background(Color(0x10FFFFFF)).border(1.dp, TColors.Lueur.copy(alpha = 0.5f), r)
            .clickable(enabled = actif, role = Role.Button, onClick = onClick).padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        TIcon(icone, tint = TColors.Lueur, size = 28.dp)
        Text(texte, style = TType.T15, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/** Remplacer l'image choisie. */
@Composable
private fun Changer(icone: String, dire: String, actif: Boolean, onClick: () -> Unit) = Box(
    Modifier.clip(RoundedCornerShape(24.dp)).background(Color(0xB0050912)), contentAlignment = Alignment.Center,
) { RoundIconButton(icone, dire) { if (actif) onClick() } }

private fun minutes(ms: Long): String = "%d:%02d".format(ms / 60_000, ms / 1_000 % 60)
