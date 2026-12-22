package com.spiritua.tessera.ui.screens

import com.spiritua.tessera.R
import androidx.compose.ui.res.stringResource
import com.spiritua.tessera.i18n.Tr
import android.Manifest
import android.content.pm.PackageManager
import android.os.SystemClock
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
import androidx.compose.ui.input.pointer.PointerEventPass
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
import com.spiritua.tessera.ui.components.glass
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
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
                            stringResource(R.string.tessera_besoin_micro_pendant_appel),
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

private val CallBg = Brush.verticalGradient(0f to Color(0xFF0E2A22), 0.55f to Color(0xFF2F6B5A), 1f to Color(0xFF141716))
private val Veil = Color(0xCC0D0B26)

/**
 * Écran d'appel fidèle au canevas « Appel » : vidéo du contact en plein écran, aperçu « Toi » en
 * incrustation, filigrane anti-photo, durée, pastilles « Chiffré de bout en bout » / « Enregistrement
 * bloqué », 4 emojis de vérification, commandes micro · caméra · haut-parleur · raccrocher.
 * Sonnerie entrante : accepter / refuser. Bandeau « appel manqué » quand aucun appel n'est en cours.
 */
@Composable
fun CallOverlay(container: AppContainer, onCallBack: (uid: String, video: Boolean) -> Unit) {
    val engine = container.calls
    val st by engine.state.collectAsStateWithLifecycle()
    val missed by engine.missed.collectAsStateWithLifecycle()
    if (st.phase == Phase.IDLE) {
        if (missed.isNotEmpty()) MissedBanner(missed.first(), missed.size, onCallBack = { m -> engine.clearMissed(); onCallBack(m.peerUid, m.video) }, onClose = { engine.clearMissed() })
        return
    }
    val context = LocalContext.current
    fun has(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    var permissionNote by remember { mutableStateOf<String?>(null) }
    val acceptLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r[Manifest.permission.RECORD_AUDIO] == true || has(Manifest.permission.RECORD_AUDIO)) {
            engine.accept(withCamera = st.video && (r[Manifest.permission.CAMERA] == true || has(Manifest.permission.CAMERA)))
        } else {
            permissionNote = Tr.s(R.string.micro_refuse_impossible_repondre_autoris)
        }
    }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) engine.toggleCamera() else permissionNote = Tr.s(R.string.camera_refusee)
    }
    // Pendant un appel, le retour arrière ne fait rien (l'appel reste au premier plan) ; à la fin, il ferme.
    BackHandler { if (st.phase == Phase.ENDED || st.phase == Phase.UNAVAILABLE) engine.dismiss() }

    val me = container.account.state.value.handle
    Box(
        Modifier.fillMaxSize().background(CallBg)
            // Écran opaque : aucun toucher ne traverse vers l'appli en dessous.
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) awaitPointerEvent(PointerEventPass.Main).changes.forEach { it.consume() }
                }
            },
    ) {
        val inMedia = st.phase == Phase.CONNECTING || st.phase == Phase.ACTIVE
        // Vidéo du contact (plein écran) ou avatar.
        if (inMedia && st.remoteCameraOn) {
            VideoSurface(engine, local = false, mirror = false, modifier = Modifier.fillMaxSize())
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Rosette(Modifier.size(320.dp), alpha = 0.14f, rings = 4)
                Avatar(st.peerName.removePrefix("@"), TColors.Jade, size = 120.dp, ring = true)
            }
        }
        Watermark(me)

        // En-tête : nom, durée ou état, pastilles.
        Column(
            Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xBF0D0B26), Color.Transparent)))
                .statusBarsPadding().padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(st.peerName, style = TType.Heading.copy(fontSize = 20.sp, fontWeight = FontWeight.SemiBold))
            Spacer(Modifier.height(4.dp))
            val tick = rememberCallTick(st.phase == Phase.ACTIVE)
            Text(statusLine(st, tick), style = TType.Label.copy(color = TColors.Text))
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                VeilPill(stringResource(R.string.chiffre_bout_bout))
                VeilPill(stringResource(R.string.enregistrement_bloque))
            }
            if (st.verification.size == 4 && inMedia) {
                Spacer(Modifier.height(10.dp))
                VerificationRow(st.verification)
            }
        }

        // Aperçu local « Toi ».
        if (st.phase != Phase.RINGING && st.phase != Phase.ENDED && st.phase != Phase.UNAVAILABLE) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(top = 150.dp, end = 16.dp).statusBarsPadding()
                    .requiredSize(96.dp, 132.dp).clip(RoundedCornerShape(16.dp)).background(TColors.Deep)
                    .border(2.dp, Color.White.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
                    .clickable(enabled = st.cameraOn) { engine.switchCamera() }
                    .semantics { contentDescription = if (st.cameraOn) Tr.s(R.string.video_touche_pour_changer_camera) else Tr.s(R.string.camera_est_eteinte) },
                contentAlignment = Alignment.Center,
            ) {
                if (st.cameraOn) {
                    VideoSurface(engine, local = true, mirror = st.frontCamera, modifier = Modifier.fillMaxSize())
                } else {
                    Text(stringResource(R.string.toi), style = TType.Small.copy(color = TColors.Text2))
                }
            }
        }

        // Bas : avertissement anti-capture, puis commandes.
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            val note = permissionNote ?: st.message
            if (note != null) {
                Text(
                    note, style = TType.Body.copy(color = TColors.Text), textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
                )
            }
            Row(
                Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Veil)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TIcon(TIcons.Shield, tint = TColors.JadeLight, size = 20.dp)
                Text(
                    stringResource(R.string.captures_enregistrement_ecran_capture_so),
                    style = TType.Small.copy(color = TColors.Text, fontSize = 13.sp, lineHeight = 18.sp),
                )
            }
            Box(
                Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xD90D0B26))))
                    .navigationBarsPadding().padding(start = 24.dp, end = 24.dp, top = 18.dp, bottom = 28.dp),
            ) {
                when (st.phase) {
                    Phase.RINGING -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        LabeledRound(stringResource(R.string.refuser), TIcons.Close, TColors.Danger) { engine.reject() }
                        LabeledRound(if (st.video) stringResource(R.string.accepter_video) else stringResource(R.string.accepter), if (st.video) TIcons.Video else TIcons.Phone, TColors.Jade) {
                            permissionNote = null
                            val wanted = if (st.video) arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA) else arrayOf(Manifest.permission.RECORD_AUDIO)
                            val missing = wanted.filter { !has(it) }
                            if (missing.isEmpty()) engine.accept(withCamera = st.video) else acceptLauncher.launch(missing.toTypedArray())
                        }
                    }
                    Phase.ENDED, Phase.UNAVAILABLE -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                        GhostButton(stringResource(R.string.fermer), Modifier.width(180.dp)) { engine.dismiss() }
                    }
                    else -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        RoundControl(
                            if (st.muted) stringResource(R.string.reactiver_micro) else stringResource(R.string.couper_micro),
                            TIcons.Mic, active = !st.muted, crossed = st.muted,
                        ) { engine.toggleMute() }
                        RoundControl(
                            if (st.cameraOn) stringResource(R.string.couper_camera) else stringResource(R.string.allumer_camera),
                            TIcons.Video, active = st.cameraOn, crossed = !st.cameraOn,
                        ) {
                            if (st.cameraOn || has(Manifest.permission.CAMERA)) engine.toggleCamera()
                            else cameraLauncher.launch(Manifest.permission.CAMERA)
                        }
                        RoundControl(
                            if (st.speakerOn) stringResource(R.string.haut_parleur_active) else stringResource(R.string.activer_haut_parleur),
                            TIcons.Bell, active = st.speakerOn, crossed = false,
                        ) { engine.toggleSpeaker() }
                        Box(
                            Modifier.size(60.dp).clip(CircleShape).background(Color(0xFFFF3B30)).clickable { engine.hangUp() }
                                .semantics { contentDescription = Tr.s(R.string.raccrocher) },
                            contentAlignment = Alignment.Center,
                        ) { TIcon(TIcons.Phone, tint = Color.White, modifier = Modifier.rotate(135f)) }
                    }
                }
            }
        }
    }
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

private fun formatElapsed(since: Long, now: Long): String {
    val s = ((maxOf(now, SystemClock.elapsedRealtime()) - since) / 1000L).coerceAtLeast(0L)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60) else "%02d:%02d".format(s / 60, s % 60)
}

@Composable
private fun VeilPill(text: String) {
    Box(Modifier.clip(RoundedCornerShape(50)).background(Color(0xB30D0B26)).padding(horizontal = 10.dp, vertical = 5.dp)) {
        Text(text, style = TType.Small.copy(color = TColors.JadeLight, fontSize = 12.sp))
    }
}

/** Les 4 emojis de vérification : identiques des deux côtés = personne n'est au milieu. */
@Composable
private fun VerificationRow(emojis: List<com.spiritua.tessera.calls.CallSignal.SasEmoji>) {
    var open by remember { mutableStateOf(false) }
    Column(
        Modifier.clip(RoundedCornerShape(16.dp)).background(Veil).clickable { open = !open }.padding(horizontal = 14.dp, vertical = 8.dp)
            .semantics { contentDescription = Tr.s(R.string.emojis_verification) + emojis.joinToString(", ") { it.name } },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            emojis.forEach { e ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(e.glyph, fontSize = 24.sp)
                    if (open) Text(e.name, style = TType.Small.copy(color = TColors.Text2, fontSize = 10.sp))
                }
            }
        }
        if (open) {
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.comparez_ces_4_emojis_vive),
                style = TType.Small.copy(color = TColors.Text2), textAlign = TextAlign.Center, modifier = Modifier.width(260.dp),
            )
        }
    }
}

/** Filigrane anti-photo (pseudo et heure), comme sur le canevas. */
@Composable
private fun BoxScope.Watermark(handle: String) {
    val stamp = remember { SimpleDateFormat("dd/MM HH:mm", Locale.FRANCE).format(Date()) }
    val label = (if (handle.isNotBlank()) "@$handle" else "Tessera") + " · " + stamp
    Column(
        Modifier.matchParentSize().rotate(-28f),
        verticalArrangement = Arrangement.SpaceAround,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        repeat(6) {
            Text("$label · $label · $label", style = TType.Small.copy(color = Color.White.copy(alpha = 0.12f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold), maxLines = 1, softWrap = false)
        }
    }
}

@Composable
private fun RoundControl(label: String, icon: String, active: Boolean, crossed: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(60.dp).clip(CircleShape)
            .background(if (active) Color.White.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.12f))
            .clickable(onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        TIcon(icon, tint = Color.White)
        if (crossed) TIcon("M4 4l16 16", tint = Color.White)
    }
}

@Composable
private fun LabeledRound(label: String, icon: String, color: Color, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(68.dp).clip(CircleShape).background(color).clickable(onClick = onClick).semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) { TIcon(icon, tint = if (color == TColors.Jade) TColors.Bg else Color.White, size = 26.dp) }
        Spacer(Modifier.height(8.dp))
        Text(label, style = TType.Label)
    }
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
