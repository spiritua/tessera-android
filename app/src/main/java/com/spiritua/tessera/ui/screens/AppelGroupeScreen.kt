package com.spiritua.tessera.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.SurfaceTexture
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spiritua.tessera.R
import com.spiritua.tessera.calls.AppelsGroupe
import com.spiritua.tessera.calls.AppelsGroupe.Erreur
import com.spiritua.tessera.calls.AppelsGroupe.Phase
import com.spiritua.tessera.circles.Circle
import com.spiritua.tessera.di.AppContainer
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.ui.components.VilleLumiere
import kotlinx.coroutines.delay
import org.webrtc.EglBase
import org.webrtc.EglRenderer
import org.webrtc.GlRectDrawer
import org.webrtc.VideoFrame
import org.webrtc.VideoSink
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Appels à rejoindre, par Cercle (bandeaux du Cercle et de la liste). */
@Composable
fun appelsEnCours(container: AppContainer, circles: List<Circle>, titre: (Circle, video: Boolean) -> String): Map<String, AppelEnCoursUi> {
    val moteur = container.appelsGroupe.takeIf { AppContainer.ECRANS_APPEL_GROUPE } ?: return emptyMap()
    val enCours by moteur.enCours.collectAsStateWithLifecycle()
    return enCours.mapNotNull { e ->
        val c = circles.firstOrNull { it.id == e.cid } ?: return@mapNotNull null
        AppelEnCoursUi(e.cid, titre(c, e.video), e.participants.map { container.circles.nomAppel(e.cid, it) }, e.video, e.complet)
    }.associateBy { it.cid }
}

/** Appels de groupe au-dessus de toute l'appli. [demande] : Cercle à appeler ou à rejoindre, choisi à l'écran. */
@Composable
fun AppelsCercleHost(container: AppContainer, demande: String?, onDemande: (String?) -> Unit) {
    val moteur = container.appelsGroupe.takeIf { AppContainer.ECRANS_APPEL_GROUPE } ?: return
    val compte by container.account.state.collectAsStateWithLifecycle()
    val cercles by container.circles.store.circles.collectAsStateWithLifecycle()
    val manquesADeux by container.calls.missed.collectAsStateWithLifecycle()
    AppelGroupeHote(
        moteur, MoiAppel(compte.uid, compte.animal.ifBlank { null }), demande, onDemande,
        cercle = { cid -> cercles.firstOrNull { it.id == cid && it.status == Circle.ACTIVE }?.let { it.name to it.members.size } },
        nom = { cid, uid -> container.circles.nomAppel(cid, uid) },
        animal = { cid, uid -> container.circles.animalAppel(cid, uid) },
        relaisSeulement = compte.relayOnly,
        montrerManques = manquesADeux.isEmpty(),
    )
}

/** Ce que l'on fera une fois les autorisations données. */
private sealed interface Suite {
    val camera: Boolean
    data class Appeler(val cid: String, override val camera: Boolean) : Suite
    data class Repondre(override val camera: Boolean) : Suite
}

@Composable
fun AppelGroupeHote(
    moteur: AppelsGroupe,
    moi: MoiAppel,
    demande: String?,
    onDemande: (String?) -> Unit,
    /** Nom et nombre de membres ; null si je n'en fais plus partie. */
    cercle: (String) -> Pair<String, Int>?,
    nom: (cid: String, uid: String) -> String,
    animal: (cid: String, uid: String) -> String?,
    relaisSeulement: Boolean,
    montrerManques: Boolean = true,
) {
    val etat by moteur.etat.collectAsStateWithLifecycle()
    val enCours by moteur.enCours.collectAsStateWithLifecycle()
    val manques by moteur.manques.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val view = LocalView.current
    var reduit by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    var fiche by remember { mutableStateOf<String?>(null) }
    var refuse by remember { mutableStateOf<Suite?>(null) }
    var attente by remember { mutableStateOf<Suite?>(null) }
    /** Connexions directes refusées pendant cet appel : la question ne revient que si on la redemande. */
    val sansAccord = remember { mutableStateListOf<String>() }

    fun permis(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    fun faire(s: Suite) {
        val camera = s.camera && permis(Manifest.permission.CAMERA)
        if (s.camera && !camera) note = Tr.s(R.string.ag_camera_refusee)
        when (s) {
            is Suite.Repondre -> moteur.accepter(camera)
            // Un appel a pu commencer entre-temps : on le rejoint, personne ne sonne deux fois.
            is Suite.Appeler -> if (moteur.enCours.value.any { it.cid == s.cid }) moteur.rejoindre(s.cid, camera) else moteur.lancer(s.cid, camera)
        }
    }
    val autorisations = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val s = attente
        attente = null
        // Le micro suffit : sans caméra, on entre en audio.
        if (s != null) { if (permis(Manifest.permission.RECORD_AUDIO)) faire(s) else refuse = s }
    }
    fun demander(s: Suite) {
        val manque = listOfNotNull(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA.takeIf { s.camera }).filter { !permis(it) }
        if (manque.isEmpty()) faire(s) else { attente = s; autorisations.launch(manque.toTypedArray()) }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) moteur.basculerCamera() else note = Tr.s(R.string.camera_refusee)
    }

    val plein = etat.phase != Phase.REPOS && !(reduit && etat.occupe && etat.phase != Phase.SONNE)
    LaunchedEffect(etat.phase) {
        if (etat.phase == Phase.REPOS || etat.phase == Phase.SONNE || etat.phase == Phase.TERMINE) { reduit = false; fiche = null; sansAccord.clear() }
        if (etat.phase == Phase.REPOS) note = null
        // Sonnerie arrêtée pendant la demande d'autorisation : plus rien à décrocher.
        if (etat.phase != Phase.SONNE && refuse is Suite.Repondre) refuse = null
    }
    LaunchedEffect(note) { if (note != null) { delay(6_000); note = null } }
    // L'écran éteint verrouille l'appli : il reste allumé pendant l'appel.
    DisposableEffect(view, etat.occupe) { view.keepScreenOn = etat.occupe; onDispose { view.keepScreenOn = false } }

    if (plein) {
        // Le décor des écrans du dessous s'arrête : tout le téléphone est pour l'appel.
        DisposableEffect(Unit) { VilleLumiere.couverte = true; onDispose { VilleLumiere.couverte = false } }
        BackHandler { if (etat.phase == Phase.TERMINE) moteur.fermer() }
        EcranOpaque {
            when (etat.phase) {
                Phase.SONNE -> SonnerieGroupeView(
                    etat.nomCercle, nom(etat.cid, etat.lancePar), etat.lancePar, animal(etat.cid, etat.lancePar), etat.video,
                    presents = enCours.firstOrNull { it.appelId == etat.appelId }?.participants.orEmpty().map { nom(etat.cid, it) },
                    note = null, onRefuser = { moteur.raccrocher() }, onRepondre = { demander(Suite.Repondre(it)) },
                )
                Phase.TERMINE -> FinGroupeView(etat.cid, etat.nomCercle, etat.message ?: stringResource(R.string.appel_termine_2)) { moteur.fermer() }
                else -> {
                    val participant = etat.participants.firstOrNull { it.uid == fiche }
                    val aAccorder = etat.participants.firstOrNull { it.erreur == Erreur.ACCORD_REQUIS && it.uid !in sansAccord }
                    AppelGroupeView(
                        etat, moi, statutGroupe(etat), note = note,
                        actions = ActionsAppelGroupe(
                            reduire = { fiche = null; reduit = true },
                            micro = { moteur.basculerMicro() },
                            hautParleur = { moteur.basculerHautParleur() },
                            camera = { if (etat.cameraAllumee || permis(Manifest.permission.CAMERA)) moteur.basculerCamera() else camera.launch(Manifest.permission.CAMERA) },
                            retourner = { moteur.retournerCamera() },
                            raccrocher = { moteur.raccrocher() },
                            relancer = { uid -> if (uid in sansAccord) sansAccord -= uid else moteur.relancer(uid) },
                            voir = { fiche = it },
                        ),
                    ) { uid -> VideoGroupe(moteur, if (uid == moi.uid) null else uid, miroir = uid == moi.uid && etat.cameraAvant) }
                    if (aAccorder != null) {
                        BackHandler { sansAccord += aAccorder.uid }
                        AccordDirectView(aAccorder.nom, onAccepter = { moteur.accepterConnexionDirecte(aAccorder.uid) }, onRefuser = { sansAccord += aAccorder.uid })
                    } else if (participant != null) {
                        BackHandler { fiche = null }
                        ParticipantView(
                            participant,
                            onRelancer = { fiche = null; if (participant.uid in sansAccord) sansAccord -= participant.uid else moteur.relancer(participant.uid) },
                            onFermer = { fiche = null },
                        )
                    }
                }
            }
        }
    } else if (etat.phase != Phase.REPOS) {
        ReducedCallPill(etat.nomCercle, statutGroupe(etat), etat.phase == Phase.ACTIF, onExpand = { reduit = false }, onHangUp = { moteur.raccrocher() })
    } else if (montrerManques && demande == null) {
        manques.firstOrNull()?.let { m ->
            val heure = remember(m.at) { SimpleDateFormat("HH:mm", Locale.FRANCE).format(Date(m.at)) }
            BandeauAppelManque(m.nomCercle, m.nom, heure, m.video, onRappeler = { moteur.oublierManques(); onDemande(m.cid) }, onFermer = { moteur.oublierManques() })
        }
    }

    if (demande != null) {
        val c = cercle(demande)
        val a = enCours.firstOrNull { it.cid == demande }
        // Déjà dans un appel, ou plus membre : rien à choisir.
        if (c == null || etat.occupe) LaunchedEffect(demande) { reduit = false; onDemande(null) }
        else {
            BackHandler { onDemande(null) }
            EcranOpaque {
                DepartAppelView(
                    c.first, c.second, enCours = a != null, complet = a?.complet == true, presents = a?.participants.orEmpty().map { nom(demande, it) },
                    relaisSeulement = relaisSeulement, onChoix = { video -> onDemande(null); demander(Suite.Appeler(demande, video)) }, onFermer = { onDemande(null) },
                )
            }
        }
    }
    refuse?.let { s ->
        val bloque = context.activite()?.let { !ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.RECORD_AUDIO) } ?: false
        BackHandler { refuse = null }
        EcranOpaque {
            MicroRefuseView(
                bloque,
                onAutoriser = {
                    refuse = null
                    if (bloque) runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    else demander(s)
                },
                onFermer = { refuse = null },
            )
        }
    }
}

private tailrec fun Context.activite(): Activity? = this as? Activity ?: (this as? ContextWrapper)?.baseContext?.activite()

@Composable
private fun statutGroupe(e: AppelsGroupe.Etat): String {
    val tic = rememberCallTick(e.phase == Phase.ACTIF)
    return when (e.phase) {
        Phase.LANCEMENT -> stringResource(R.string.ag_ca_sonne)
        Phase.ACTIF -> stringResource(R.string.ag_chiffre, formatElapsed(e.actifDepuis, maxOf(tic, SystemClock.elapsedRealtime())))
        else -> stringResource(R.string.connexion_chiffree)
    }
}

/** Image de [uid] (null : la mienne), découpée comme le reste de la tuile. */
@Composable
private fun BoxScope.VideoGroupe(moteur: AppelsGroupe, uid: String?, miroir: Boolean) {
    val egl = moteur.eglContext ?: return
    AndroidView(
        factory = { ctx -> VueVideo(ctx, egl).also { if (uid == null) moteur.imageLocale(it) else moteur.imageDistante(uid, it) } },
        update = { it.miroir(miroir) },
        onRelease = { if (uid == null) moteur.imageLocale(null) else moteur.imageDistante(uid, null); it.liberer() },
        modifier = Modifier.fillMaxSize(),
    )
}

/**
 * Vidéo WebRTC dans une TextureView : contrairement à une SurfaceView, elle suit les coins arrondis et le défilement.
 * Elle appartient à la fenêtre, donc FLAG_SECURE la protège des captures.
 */
private class VueVideo(context: Context, egl: EglBase.Context) : TextureView(context), TextureView.SurfaceTextureListener, VideoSink {
    private val rendu = EglRenderer("luzelle-groupe").apply { init(egl, EglBase.CONFIG_PLAIN, GlRectDrawer()) }

    init { surfaceTextureListener = this }

    fun miroir(oui: Boolean) = rendu.setMirror(oui)
    fun liberer() = rendu.release()
    override fun onFrame(frame: VideoFrame) = rendu.onFrame(frame)

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (bottom > top) rendu.setLayoutAspectRatio((right - left) / (bottom - top).toFloat())
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) = rendu.createEglSurface(surface)
    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = Unit
    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        // Le fil de rendu doit avoir lâché la surface avant qu'Android la détruise.
        val fini = CountDownLatch(1)
        rendu.releaseEglSurface { fini.countDown() }
        runCatching { fini.await(1, TimeUnit.SECONDS) }
        return true
    }
}
