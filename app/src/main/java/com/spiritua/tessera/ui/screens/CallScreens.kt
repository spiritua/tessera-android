package com.spiritua.tessera.ui.screens

import com.spiritua.tessera.R
import androidx.compose.ui.res.stringResource
import com.spiritua.tessera.i18n.Tr
import android.Manifest
import android.content.pm.PackageManager
import android.os.SystemClock
import android.widget.Toast
import com.spiritua.tessera.domain.ReadMode
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spiritua.tessera.calls.CallEngine
import com.spiritua.tessera.calls.CallEngine.Phase
import com.spiritua.tessera.di.AppContainer
import com.spiritua.tessera.ui.components.Avatar
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.GhostButton
import com.spiritua.tessera.ui.components.JadeButton
import com.spiritua.tessera.ui.components.Rosette
import com.spiritua.tessera.ui.components.TIcon
import com.spiritua.tessera.ui.components.TIcons
import com.spiritua.tessera.ui.components.TopBar
import com.spiritua.tessera.ui.components.VilleLumiere
import com.spiritua.tessera.ui.components.glass
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ============================================================ Lancement d'un appel (permissions)

/**
 * Demande le micro (et la caméra pour un appel vidéo) AU MOMENT de l'appel, puis lance l'appel et
 * rend la main : l'appel lui-même est affiché par [CallOverlay], au-dessus de toute l'appli.
 */
@Composable
fun CallStartScreen(container: AppContainer, peerUid: String, name: String, video: Boolean, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var denied by remember { mutableStateOf(false) }
    val needed = remember(video) {
        if (video) arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA) else arrayOf(Manifest.permission.RECORD_AUDIO)
    }
    fun launchCall() {
        scope.launch {
            container.calls.startCall(peerUid, name, video)
            onBack()
        }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        // Le micro suffit : sans caméra, l'appel vidéo part caméra éteinte.
        if (result[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        ) launchCall() else denied = true
    }
    LaunchedEffect(Unit) {
        val missing = needed.filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty() || !container.calls.isAvailable) launchCall() else launcher.launch(missing.toTypedArray())
    }
    Backdrop {
        Column(Modifier.fillMaxSize().navigationBarsPadding()) {
            TopBar(if (video) stringResource(R.string.appel_video_chiffre) else stringResource(R.string.appel_chiffre), name, onBack = onBack)
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Rosette(Modifier.size(280.dp), alpha = 0.12f, rings = 4)
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(28.dp)) {
                    Avatar(name.removePrefix("@"), TColors.Jade, size = 96.dp, ring = true)
                    Spacer(Modifier.height(18.dp))
                    if (denied) {
                        Text(stringResource(R.string.micro_refuse), style = TType.Title)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.luciole_besoin_micro_pendant_appel),
                            style = TType.Body, textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(18.dp))
                        JadeButton(stringResource(R.string.autoriser_appeler)) { denied = false; launcher.launch(needed) }
                        Spacer(Modifier.height(8.dp))
                        GhostButton(stringResource(R.string.retour)) { onBack() }
                    } else {
                        Text(stringResource(R.string.preparation_appel_chiffre), style = TType.Label.copy(color = TColors.Text2))
                    }
                }
            }
        }
    }
}

// ============================================================ Appel en cours (au-dessus de toute l'appli)

/** Réponses rapides proposées à l'appel entrant (envoyées en message scellé, puis l'appel est refusé). */
@Composable
private fun quickReplies(): List<String> = listOf(stringResource(R.string.b2_reponse_rappelle), stringResource(R.string.b2_reponse_ecris_moi))

/**
 * Écran d'appel « Nuit de Paris » (planches 09 et 10), au-dessus de toute l'appli : appel entrant (réponses rapides,
 * Refuser, Répondre), appel en cours (4 mots de vérification, Micro · Haut-parleur · Vidéo · Message, Raccrocher),
 * vidéo du proche en plein écran avec aperçu local et filigrane. L'appel peut être réduit en capsule pour écrire
 * dans la conversation. Bandeau « appel manqué » quand aucun appel n'est en cours.
 */
@Composable
fun CallOverlay(container: AppContainer, onCallBack: (uid: String, video: Boolean) -> Unit, onMessage: (uid: String) -> Unit = {}) {
    val engine = container.calls
    val st by engine.state.collectAsStateWithLifecycle()
    val missed by engine.missed.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Portée gardée hors de l'appel : une réponse rapide part même quand l'écran d'appel disparaît.
    val replyScope = rememberCoroutineScope()
    var reduced by remember { mutableStateOf(false) }
    // Nouvel appel, sonnerie ou fin : l'écran d'appel revient en grand.
    LaunchedEffect(st.phase) {
        if (st.phase == Phase.IDLE || st.phase == Phase.RINGING || st.phase == Phase.ENDED || st.phase == Phase.UNAVAILABLE) reduced = false
    }
    if (st.phase == Phase.IDLE) {
        if (missed.isNotEmpty()) MissedBanner(missed.first(), missed.size, onCallBack = { m -> engine.clearMissed(); onCallBack(m.peerUid, m.video) }, onClose = { engine.clearMissed() })
        return
    }
    fun has(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    var permissionNote by remember { mutableStateOf<String?>(null) }
    val acceptLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r[Manifest.permission.RECORD_AUDIO] == true || has(Manifest.permission.RECORD_AUDIO)) {
            engine.accept(withCamera = st.video && (r[Manifest.permission.CAMERA] == true || has(Manifest.permission.CAMERA)))
        } else {
            permissionNote = Tr.s(R.string.b2_micro_refuse)
        }
    }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) engine.toggleCamera() else permissionNote = Tr.s(R.string.camera_refusee)
    }
    val ringingOrEnded = st.phase == Phase.RINGING || st.phase == Phase.ENDED || st.phase == Phase.UNAVAILABLE
    // Pendant un appel, le retour arrière ne fait rien (l'appel reste au premier plan) ; à la fin, il ferme.
    // Appel réduit : le retour arrière revient à l'appli normalement.
    BackHandler(enabled = !(reduced && !ringingOrEnded)) { if (st.phase == Phase.ENDED || st.phase == Phase.UNAVAILABLE) engine.dismiss() }

    val tick = rememberCallTick(st.phase == Phase.ACTIVE)
    val status = statusLine(st, tick)
    val live = st.phase == Phase.ACTIVE
    val name = st.peerName.removePrefix("@").ifBlank { Tr.s(R.string.contact) }

    if (reduced && !ringingOrEnded) {
        ReducedCallPill(name, status, live, onExpand = { reduced = false }, onHangUp = { engine.hangUp() })
        return
    }

    val me = container.account.state.value.handle
    // Le décor des écrans du dessous s'arrête : tout le téléphone est pour l'appel.
    DisposableEffect(Unit) { VilleLumiere.couverte = true; onDispose { VilleLumiere.couverte = false } }
    EcranOpaque {
        if (st.phase == Phase.RINGING) {
            IncomingCallView(
                name = name, handle = null, video = st.video, note = permissionNote,
                replies = quickReplies(),
                onReply = { text ->
                    val uid = st.peerUid
                    engine.reject()
                    replyScope.launch(NonCancellable) {
                        val sent = runCatching { container.messenger.sendText(uid, text, ReadMode.MURMURE) }.getOrNull()?.isSuccess == true
                        if (!sent) Toast.makeText(context, Tr.s(R.string.b2_reponse_non_envoyee), Toast.LENGTH_LONG).show()
                    }
                },
                onReject = { engine.reject() },
                onAccept = {
                    permissionNote = null
                    val wanted = if (st.video) arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA) else arrayOf(Manifest.permission.RECORD_AUDIO)
                    val missing = wanted.filter { !has(it) }
                    if (missing.isEmpty()) engine.accept(withCamera = st.video) else acceptLauncher.launch(missing.toTypedArray())
                },
            )
        } else {
            val inMedia = st.phase == Phase.CONNECTING || st.phase == Phase.ACTIVE
            val ended = st.phase == Phase.ENDED || st.phase == Phase.UNAVAILABLE
            val stamp = remember { SimpleDateFormat("dd/MM HH:mm", Locale.FRANCE).format(Date()) }
            val remote: (@Composable BoxScope.() -> Unit)? =
                if (inMedia && st.remoteCameraOn) { { VideoSurface(engine, local = false, mirror = false, modifier = Modifier.fillMaxSize()) } } else null
            val local: (@Composable BoxScope.() -> Unit)? =
                if (!ended && st.cameraOn) { { VideoSurface(engine, local = true, mirror = st.frontCamera, modifier = Modifier.fillMaxSize()) } } else null
            ActiveCallView(
                name = name, status = status, live = live,
                words = if (inMedia) st.verification.map { it.name } else emptyList(),
                muted = st.muted, speakerOn = st.speakerOn, cameraOn = st.cameraOn,
                note = permissionNote ?: st.message, ended = ended,
                onReduce = if (ended) null else ({ reduced = true }),
                onMute = { engine.toggleMute() },
                onSpeaker = { engine.toggleSpeaker() },
                onCamera = {
                    if (st.cameraOn || has(Manifest.permission.CAMERA)) engine.toggleCamera()
                    else cameraLauncher.launch(Manifest.permission.CAMERA)
                },
                onMessage = if (ended || st.peerUid.isBlank()) null else ({ reduced = true; onMessage(st.peerUid) }),
                onHangUp = { engine.hangUp() },
                onClose = { engine.dismiss() },
                remoteVideo = remote,
                localVideo = local,
                localDescription = Tr.s(R.string.video_touche_pour_changer_camera),
                onLocalClick = { engine.switchCamera() },
                watermark = (if (me.isNotBlank()) "@$me" else "Luzelle") + " · " + stamp,
            )
        }
    }
}

/**
 * Écran posé au-dessus de l'appli : aucun toucher ne traverse vers ce qui est dessous. Il ne CONSOMME jamais les
 * gestes : le faire annulait les boutons dès que le doigt bougeait d'un millimètre (24/12/2026).
 */
@Composable
internal fun EcranOpaque(content: @Composable BoxScope.() -> Unit) {
    Box(Modifier.fillMaxSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }, content = content)
}

private fun statusLine(st: CallEngine.CallState, now: Long): String = when (st.phase) {
    Phase.OUTGOING -> if (st.video) Tr.s(R.string.appel_video_ca_sonne) else Tr.s(R.string.appel_ca_sonne)
    Phase.RINGING -> if (st.video) Tr.s(R.string.appel_video_chiffre_entrant) else Tr.s(R.string.appel_chiffre_entrant)
    Phase.CONNECTING -> Tr.s(R.string.connexion_chiffree)
    Phase.ACTIVE -> formatElapsed(st.activeSince, now)
    Phase.ENDED -> Tr.s(R.string.appel_termine)
    Phase.UNAVAILABLE -> Tr.s(R.string.indisponible)
    Phase.IDLE -> ""
}

internal fun formatElapsed(since: Long, now: Long): String {
    val s = ((maxOf(now, SystemClock.elapsedRealtime()) - since) / 1000L).coerceAtLeast(0L)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60) else "%02d:%02d".format(s / 60, s % 60)
}

/** Rendu vidéo WebRTC (SurfaceView sécurisée : invisible aux captures, comme le reste de la fenêtre). */
@Composable
private fun VideoSurface(engine: CallEngine, local: Boolean, mirror: Boolean, modifier: Modifier) {
    val egl = engine.eglContext ?: return
    AndroidView(
        factory = { ctx ->
            SurfaceViewRenderer(ctx).apply {
                setSecure(true)
                init(egl, null)
                setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                setEnableHardwareScaler(true)
                if (local) setZOrderMediaOverlay(true)
                setMirror(mirror)
                if (local) engine.setLocalSink(this) else engine.setRemoteSink(this)
            }
        },
        update = { it.setMirror(mirror) },
        onRelease = { v ->
            if (local) engine.setLocalSink(null) else engine.setRemoteSink(null)
            v.release()
        },
        modifier = modifier,
    )
}

/** Appel manqué (appli fermée, verrouillée ou occupée) : affiché seulement appli déverrouillée. */
@Composable
private fun MissedBanner(m: CallEngine.MissedCall, count: Int, onCallBack: (CallEngine.MissedCall) -> Unit, onClose: () -> Unit) {
    val time = remember(m.at) { SimpleDateFormat("HH:mm", Locale.FRANCE).format(Date(m.at)) }
    Box(Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp)) {
        Row(
            Modifier.fillMaxWidth().glass(20.dp).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            TIcon(if (m.video) TIcons.Video else TIcons.Phone, tint = TColors.Gold, size = 20.dp)
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.appel_manque, m.peerName), style = TType.Label)
                Text(if (count > 1) stringResource(R.string.autre, time, count - 1) else time, style = TType.Small)
            }
            Text(
                stringResource(R.string.rappeler), style = TType.Label.copy(color = TColors.Jade),
                modifier = Modifier.clip(RoundedCornerShape(50)).clickable { onCallBack(m) }.padding(8.dp),
            )
            Box(Modifier.size(32.dp).clip(CircleShape).clickable(onClick = onClose).semantics { contentDescription = Tr.s(R.string.fermer) }, contentAlignment = Alignment.Center) {
                TIcon(TIcons.Close, tint = TColors.Text2, size = 16.dp)
            }
        }
    }
}

/** Durée qui avance chaque seconde pendant l'appel (recompose l'en-tête). */
@Composable
fun rememberCallTick(active: Boolean): Long {
    val t by produceState(0L, active) {
        while (active) {
            value = SystemClock.elapsedRealtime()
            delay(1000)
        }
    }
    return t
}
