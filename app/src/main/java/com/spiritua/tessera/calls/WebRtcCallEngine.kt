package com.spiritua.tessera.calls

import com.spiritua.tessera.R
import com.spiritua.tessera.i18n.Tr
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.spiritua.tessera.calls.CallEngine.CallState
import com.spiritua.tessera.calls.CallEngine.MissedCall
import com.spiritua.tessera.calls.CallEngine.Phase
import com.spiritua.tessera.messaging.SealedContent
import com.spiritua.tessera.transport.Ids
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSink
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Appels WebRTC chiffrés de bout en bout.
 *
 * - Média : DTLS-SRTP natif de WebRTC (clés négociées par DTLS, jamais vues par le serveur).
 * - Signalisation : offre et réponse SDP complètes (candidats ICE et empreinte DTLS inclus) scellées
 *   dans des messages Signal ([CanalAppel.envoyer]) : Firestore ne voit qu'une enveloppe opaque.
 *   L'empreinte DTLS reçue est donc authentifiée par la session Signal du contact, et WebRTC refuse
 *   tout certificat DTLS qui ne lui correspond pas.
 * - Vérification : 4 emojis dérivés des deux empreintes ([CallSignal.verificationEmojis]).
 * - Canal de données chiffré (SCTP sur DTLS) : raccrocher et état de la caméra, sans passer par le serveur.
 * - Anti-capture : lecture en ALLOW_CAPTURE_BY_NONE, aucun enregistrement, rendus vidéo sécurisés.
 *
 * Toute la logique tourne sur un seul fil ([scope]) ; les rappels WebRTC y sont renvoyés.
 */
class WebRtcCallEngine(
    context: Context,
    private val canal: CanalAppel,
    private val myUid: () -> String,
    /** Appareil lié (docs/SECURITE.md § 13) : les appels restent sur le téléphone principal (raison affichée), null = autorisé. */
    private val callsBlocked: () -> String? = { null },
) : CallEngine {
    private val app = context.applicationContext
    private val dispatcher = Executors.newSingleThreadExecutor { r -> Thread(r, "tessera-appel") }.asCoroutineDispatcher()
    /** Une erreur imprévue termine l'appel avec un message : elle ne ferme jamais l'appli. */
    private val filet = CoroutineExceptionHandler { _, _ ->
        runCatching { release() }
        if (inCall) {
            _state.value = _state.value.copy(phase = Phase.ENDED, message = Tr.s(R.string.call_failed_reason, Tr.s(R.string.reason_webrtc_error)), cameraOn = false, remoteCameraOn = false)
            scheduleIdle()
        }
    }
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + dispatcher + filet)
    /** Envois réseau et écoute de la boîte, indépendants du nettoyage de l'appel. */
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, _ -> })

    private val _state = MutableStateFlow(CallState())
    override val state: StateFlow<CallState> = _state.asStateFlow()
    private val _missed = MutableStateFlow<List<MissedCall>>(emptyList())
    override val missed: StateFlow<List<MissedCall>> = _missed.asStateFlow()
    override val isAvailable: Boolean get() = canal.enLigne

    /** Réglage « toujours relayer » (AUD-17) : seuls les candidats TURN sont utilisés, l'IP reste cachée. Branché par AppContainer. */
    @Volatile var relayOnly: () -> Boolean = { false }

    /** Serveurs TURN utilisables, avec l'attente maximale en ms (vide : pas de relais). Branché par AppContainer ([RelaisAppel]). */
    @Volatile var relais: suspend (Long) -> List<ServeurIce> = { emptyList() }

    /** Un appel de groupe occupe-t-il déjà ce téléphone ? Branché par AppContainer. */
    @Volatile var occupeAilleurs: () -> Boolean = { false }

    private val audio = CallAudio(app)

    // ---- WebRTC (fabrique créée au premier appel, gardée ensuite) ----
    private var factory: PeerConnectionFactory? = null
    @Volatile private var egl: EglBase? = null
    override val eglContext: EglBase.Context? get() = egl?.eglBaseContext

    // ---- Appel courant (fil [scope] uniquement) ----
    private var pc: PeerConnection? = null
    private var dc: DataChannel? = null
    private var audioSource: AudioSource? = null
    private var audioTrack: AudioTrack? = null
    private var videoSource: VideoSource? = null
    private var capturer: CameraVideoCapturer? = null
    private var textureHelper: SurfaceTextureHelper? = null
    private var pendingOffer: String? = null
    /** L'appel courant dispose-t-il d'un relais ? */
    private var avecRelais = false
    private var offerSdp: String? = null
    private var answerSdp: String? = null
    private val gathering = MutableStateFlow(PeerConnection.IceGatheringState.NEW)
    private var timeoutJob: Job? = null
    private var disconnectJob: Job? = null
    private var endedJob: Job? = null
    private var inboxJob: Job? = null

    // ---- Rendus vidéo (fil principal de l'interface ↔ fil de l'appel) ----
    private val sinkLock = Any()
    private var videoTrack: VideoTrack? = null
    private var remoteVideo: VideoTrack? = null
    private var localSink: VideoSink? = null
    private var remoteSink: VideoSink? = null

    private fun granted(p: String) = ContextCompat.checkSelfPermission(app, p) == PackageManager.PERMISSION_GRANTED

    private val inCall: Boolean get() = _state.value.phase in setOf(Phase.OUTGOING, Phase.RINGING, Phase.CONNECTING, Phase.ACTIVE)

    // ======================================================================== Appel sortant

    override suspend fun startCall(peerUid: String, peerName: String, video: Boolean) { withContext(dispatcher) {
        if (inCall) return@withContext
        endedJob?.cancel()
        if (!isAvailable) {
            _state.value = CallState(Phase.UNAVAILABLE, peerUid = peerUid, peerName = peerName, video = video, message = Tr.s(R.string.appels_indisponibles_mode_demo_hors))
            return@withContext
        }
        callsBlocked()?.let { why ->
            _state.value = CallState(Phase.UNAVAILABLE, peerUid = peerUid, peerName = peerName, video = video, message = why)
            return@withContext
        }
        if (occupeAilleurs()) {
            _state.value = CallState(Phase.UNAVAILABLE, peerUid = peerUid, peerName = peerName, video = video, message = Tr.s(R.string.appel_groupe_deja))
            return@withContext
        }
        if (!granted(Manifest.permission.RECORD_AUDIO)) {
            _state.value = CallState(Phase.ENDED, peerUid = peerUid, peerName = peerName, message = Tr.s(R.string.autorise_micro_pour_appeler))
            scheduleIdle()
            return@withContext
        }
        val camera = video && granted(Manifest.permission.CAMERA)
        val callId = Ids.random()
        _state.value = CallState(
            Phase.OUTGOING, callId, peerUid, peerName, incoming = false, video = video,
            cameraOn = camera, speakerOn = video,
        )
        try {
            beginSession(speaker = video, camera = camera)
            val plan = planIce()
            // Raccroché (ou appel croisé) pendant l'attente du relais : ne rien ouvrir.
            if (!isCurrent(callId, Phase.OUTGOING)) return@withContext
            if (plan == null) {
                finish(Tr.s(R.string.relais_indisponible_appel_refuse), notifyPeer = false)
                return@withContext
            }
            val p = createPeer(callId, plan)
            addLocalTracks(p)
            if (camera && !startCamera()) _state.value = _state.value.copy(cameraOn = false)
            val offer = p.awaitCreate(offer = true)
            p.awaitSetLocal(offer)
            val sdp = awaitGathered(p)
            if (CallSignal.dtlsFingerprint(sdp) == null || !CallSignal.requiresDtlsSrtp(sdp)) {
                finish(Tr.s(R.string.appel_impossible_chiffrement_dtls_srtp), notifyPeer = false)
                return@withContext
            }
            if (plan.relaisSeulement && !RelaisAppel.relayeSeulement(sdp)) {
                finish(Tr.s(R.string.relais_indisponible_appel_refuse), notifyPeer = false)
                return@withContext
            }
            offerSdp = sdp
            if (!isCurrent(callId, Phase.OUTGOING)) return@withContext
            val sent = withContext(Dispatchers.IO) {
                envoyerSur(peerUid, signal(callId, CallSignal.OFFER, sdp = sdp, video = video))
            }
            if (!isCurrent(callId, Phase.OUTGOING)) return@withContext
            sent.onFailure { e ->
                finish(Tr.s(R.string.call_failed_reason, com.spiritua.tessera.transport.firebase.FirebaseErrors.safe(e, Tr.s(R.string.reason_network_unavailable))), notifyPeer = false)
                return@withContext
            }
            audio.startRingback()
            timeoutJob?.cancel()
            timeoutJob = scope.launch {
                delay(CallSignal.RING_TIMEOUT_MS)
                if (isCurrent(callId, Phase.OUTGOING)) finish(Tr.s(R.string.pas_reponse), notifyPeer = true, reason = CallSignal.TIMEOUT)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (_state.value.callId == callId) finish(Tr.s(R.string.call_failed_reason, com.spiritua.tessera.transport.firebase.FirebaseErrors.safe(e, Tr.s(R.string.reason_webrtc_error))), notifyPeer = false)
        }
    } }

    // ======================================================================== Appel entrant

    override suspend fun onSignal(fromUid: String, content: SealedContent, sentAt: Long) { withContext(dispatcher) {
        val callId = content.callId
        if (!CallSignal.validCallId(callId) || callId == null) return@withContext
        when (content.callOp) {
            CallSignal.OFFER -> handleOffer(fromUid, callId, content, sentAt)
            CallSignal.ANSWER -> handleAnswer(fromUid, callId, content)
            CallSignal.END -> handleEnd(fromUid, callId, content.reason)
            else -> Unit
        }
    } }

    private suspend fun handleOffer(from: String, callId: String, c: SealedContent, sentAt: Long) {
        val sdp = c.sdp ?: return
        if (sdp.length > CallSignal.MAX_SDP_CHARS || !CallSignal.requiresDtlsSrtp(sdp) || CallSignal.dtlsFingerprint(sdp) == null) return
        val name = canal.nom(from)
        val cur = _state.value
        if (cur.callId == callId) return // doublon
        if (!CallSignal.canRing(sentAt, System.currentTimeMillis()) || !isAvailable) {
            addMissed(from, name, sentAt, c.video)
            return
        }
        if (!inCall && occupeAilleurs()) {
            addMissed(from, name, sentAt, c.video)
            ioScope.launch { canal.envoyer(from, signal(callId, CallSignal.END, reason = CallSignal.BUSY)) }
            return
        }
        if (inCall) {
            val glare = cur.phase == Phase.OUTGOING && cur.peerUid == from
            if (glare && myUid() < from) return // appels croisés : mon offre l'emporte, il décrochera la mienne
            if (!glare && !(cur.phase == Phase.RINGING && cur.peerUid == from)) {
                // Occupé avec quelqu'un d'autre.
                addMissed(from, name, sentAt, c.video)
                ioScope.launch { canal.envoyer(from, signal(callId, CallSignal.END, reason = CallSignal.BUSY)) }
                return
            }
            // Appels croisés perdus, ou nouvelle sonnerie du même contact : on abandonne l'appel courant.
            release()
        }
        endedJob?.cancel()
        pendingOffer = sdp
        _state.value = CallState(Phase.RINGING, callId, from, name, incoming = true, video = c.video, speakerOn = c.video)
        audio.startRinging()
        startInboxWatch()
        // Relais demandé pendant la sonnerie : prêt quand on décroche.
        ioScope.launch { relais(RelaisAppel.ATTENTE_MS) }
        timeoutJob?.cancel()
        timeoutJob = scope.launch {
            delay(CallSignal.RING_TIMEOUT_MS)
            if (isCurrent(callId, Phase.RINGING)) {
                addMissed(from, name, sentAt, c.video)
                finish(Tr.s(R.string.appel_manque_2), notifyPeer = false)
            }
        }
    }

    override fun accept(withCamera: Boolean) {
        scope.launch {
            val cur = _state.value
            if (cur.phase != Phase.RINGING) return@launch
            val offer = pendingOffer ?: return@launch
            val callId = cur.callId
            audio.stopRinging()
            if (!granted(Manifest.permission.RECORD_AUDIO)) {
                _state.value = cur.copy(message = Tr.s(R.string.autorise_micro_pour_repondre))
                audio.startRinging()
                return@launch
            }
            timeoutJob?.cancel()
            val camera = withCamera && granted(Manifest.permission.CAMERA)
            _state.value = cur.copy(phase = Phase.CONNECTING, cameraOn = camera, message = null)
            try {
                beginSession(speaker = cur.speakerOn, camera = camera)
                val plan = planIce()
                if (!isCurrent(callId, Phase.CONNECTING)) return@launch
                if (plan == null) {
                    finish(Tr.s(R.string.relais_indisponible_appel_refuse), notifyPeer = true)
                    return@launch
                }
                val p = createPeer(callId, plan)
                p.awaitSetRemote(SessionDescription(SessionDescription.Type.OFFER, offer))
                addLocalTracks(p)
                if (camera && !startCamera()) _state.value = _state.value.copy(cameraOn = false)
                val answer = p.awaitCreate(offer = false)
                p.awaitSetLocal(answer)
                val sdp = awaitGathered(p)
                if (plan.relaisSeulement && !RelaisAppel.relayeSeulement(sdp)) {
                    finish(Tr.s(R.string.relais_indisponible_appel_refuse), notifyPeer = true)
                    return@launch
                }
                offerSdp = offer
                answerSdp = sdp
                updateVerification()
                if (!isCurrent(callId, Phase.CONNECTING)) return@launch
                val sent = withContext(Dispatchers.IO) {
                    envoyerSur(cur.peerUid, signal(callId, CallSignal.ANSWER, sdp = sdp))
                }
                if (_state.value.callId != callId) return@launch
                sent.onFailure { e ->
                    finish(Tr.s(R.string.answer_failed_reason, com.spiritua.tessera.transport.firebase.FirebaseErrors.safe(e, Tr.s(R.string.reason_network_unavailable))), notifyPeer = false)
                    return@launch
                }
                armConnectTimeout(callId)
            } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
                if (_state.value.callId == callId) finish(Tr.s(R.string.call_failed_reason, com.spiritua.tessera.transport.firebase.FirebaseErrors.safe(e, Tr.s(R.string.reason_webrtc_error))), notifyPeer = false)
            }
        }
    }

    override fun reject() {
        scope.launch {
            val cur = _state.value
            if (cur.phase != Phase.RINGING) return@launch
            ioScope.launch { canal.envoyer(cur.peerUid, signal(cur.callId, CallSignal.END, reason = CallSignal.REJECT)) }
            finish(Tr.s(R.string.appel_refuse), notifyPeer = false)
        }
    }

    private suspend fun handleAnswer(from: String, callId: String, c: SealedContent) {
        val cur = _state.value
        if (cur.callId != callId || cur.peerUid != from || cur.phase != Phase.OUTGOING) return
        val sdp = c.sdp ?: return
        if (sdp.length > CallSignal.MAX_SDP_CHARS || !CallSignal.requiresDtlsSrtp(sdp) || CallSignal.dtlsFingerprint(sdp) == null) {
            finish(Tr.s(R.string.reponse_invalide_appel_interrompu), notifyPeer = true)
            return
        }
        val p = pc ?: return
        audio.stopRingback()
        timeoutJob?.cancel()
        _state.value = cur.copy(phase = Phase.CONNECTING)
        try {
            p.awaitSetRemote(SessionDescription(SessionDescription.Type.ANSWER, sdp))
            answerSdp = sdp
            updateVerification()
            armConnectTimeout(callId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            finish(Tr.s(R.string.call_failed_reason, com.spiritua.tessera.transport.firebase.FirebaseErrors.safe(e, Tr.s(R.string.reason_answer_refused))), notifyPeer = true)
        }
    }

    private suspend fun handleEnd(from: String, callId: String, reason: String?) {
        val cur = _state.value
        if (cur.callId != callId || cur.peerUid != from || !inCall) return
        val message = when (cur.phase) {
            Phase.RINGING -> {
                addMissed(from, cur.peerName, System.currentTimeMillis(), cur.video)
                Tr.s(R.string.appel_manque_2)
            }
            Phase.OUTGOING -> when (reason) {
                CallSignal.REJECT -> Tr.s(R.string.appel_refuse)
                CallSignal.BUSY -> Tr.s(R.string.occupe_contact_est_deja_appel)
                CallSignal.TIMEOUT -> Tr.s(R.string.pas_reponse)
                else -> Tr.s(R.string.appel_annule)
            }
            else -> Tr.s(R.string.appel_termine_2)
        }
        finish(message, notifyPeer = false)
    }

    // ======================================================================== Commandes

    override fun hangUp() {
        scope.launch {
            when (_state.value.phase) {
                Phase.IDLE -> Unit
                Phase.ENDED, Phase.UNAVAILABLE -> _state.value = CallState()
                Phase.RINGING -> {
                    val cur = _state.value
                    ioScope.launch { canal.envoyer(cur.peerUid, signal(cur.callId, CallSignal.END, reason = CallSignal.REJECT)) }
                    finish(Tr.s(R.string.appel_refuse), notifyPeer = false)
                }
                else -> finish(Tr.s(R.string.appel_termine_2), notifyPeer = true)
            }
        }
    }

    override fun dismiss() {
        scope.launch {
            if (_state.value.phase == Phase.ENDED || _state.value.phase == Phase.UNAVAILABLE) _state.value = CallState()
        }
    }

    override fun clearMissed() {
        _missed.value = emptyList()
    }

    override fun toggleMute() {
        scope.launch {
            val cur = _state.value
            if (!inCall) return@launch
            val muted = !cur.muted
            runCatching { audioTrack?.setEnabled(!muted) }
            _state.value = cur.copy(muted = muted)
        }
    }

    override fun toggleSpeaker() {
        scope.launch {
            val cur = _state.value
            if (!inCall) return@launch
            val on = !cur.speakerOn
            if (cur.phase != Phase.RINGING) audio.setSpeaker(on)
            _state.value = cur.copy(speakerOn = on)
        }
    }

    override fun toggleCamera() {
        scope.launch {
            val cur = _state.value
            if (cur.phase !in setOf(Phase.OUTGOING, Phase.CONNECTING, Phase.ACTIVE)) return@launch
            if (cur.cameraOn) {
                stopCamera()
                _state.value = _state.value.copy(cameraOn = false)
                sendControl("cam:0")
            } else {
                if (!granted(Manifest.permission.CAMERA)) return@launch
                // Type « camera » ajouté au service au premier plan (Android 14+ : caméra en arrière-plan).
                CallService.start(app, camera = true)
                if (startCamera()) {
                    _state.value = _state.value.copy(cameraOn = true, frontCamera = frontCamera)
                    sendControl("cam:1")
                }
            }
        }
    }

    override fun switchCamera() {
        scope.launch {
            val cap = capturer ?: return@launch
            cap.switchCamera(object : CameraVideoCapturer.CameraSwitchHandler {
                override fun onCameraSwitchDone(isFrontCamera: Boolean) {
                    scope.launch {
                        frontCamera = isFrontCamera
                        _state.value = _state.value.copy(frontCamera = isFrontCamera)
                    }
                }

                override fun onCameraSwitchError(errorDescription: String?) {}
            })
        }
    }

    override fun setLocalSink(sink: VideoSink?) {
        synchronized(sinkLock) {
            localSink?.let { old -> runCatching { videoTrack?.removeSink(old) } }
            localSink = sink
            sink?.let { s -> runCatching { videoTrack?.addSink(s) } }
        }
    }

    override fun setRemoteSink(sink: VideoSink?) {
        synchronized(sinkLock) {
            remoteSink?.let { old -> runCatching { remoteVideo?.removeSink(old) } }
            remoteSink = sink
            sink?.let { s -> runCatching { remoteVideo?.addSink(s) } }
        }
    }

    // ======================================================================== WebRTC

    private fun ensureFactory(): PeerConnectionFactory {
        factory?.let { return it }
        if (!initialized) {
            PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(app).createInitializationOptions())
            initialized = true
        }
        val base = EglBase.create()
        egl = base
        val adm = JavaAudioDeviceModule.builder(app)
            .setUseHardwareAcousticEchoCanceler(JavaAudioDeviceModule.isBuiltInAcousticEchoCancelerSupported())
            .setUseHardwareNoiseSuppressor(JavaAudioDeviceModule.isBuiltInNoiseSuppressorSupported())
            // Lecture : voix, capture par d'autres applis interdite. Aucun rappel d'échantillons : rien n'est enregistré.
            .setAudioAttributes(audio.playbackAttributes)
            .createAudioDeviceModule()
        val f = PeerConnectionFactory.builder()
            .setAudioDeviceModule(adm)
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(base.eglBaseContext, true, true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(base.eglBaseContext))
            .createPeerConnectionFactory()
        // La fabrique garde sa propre référence au module audio.
        adm.release()
        factory = f
        return f
    }

    /** Serveurs du prochain appel ; null si « toujours relayer » est choisi et que le relais manque (appel refusé). */
    private suspend fun planIce(): PlanIce? {
        val seulement = relayOnly()
        val serveurs = relais(if (seulement) RelaisAppel.ATTENTE_RELAIS_SEUL_MS else RelaisAppel.ATTENTE_MS)
        return RelaisAppel.plan(serveurs, seulement)
    }

    private fun createPeer(callId: String, plan: PlanIce): PeerConnection {
        avecRelais = plan.avecRelais
        val f = ensureFactory()
        val config = PeerConnection.RTCConfiguration(CallConfig.iceServers(plan)).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_ONCE
            keyType = PeerConnection.KeyType.ECDSA
            // Ni candidat « host » ni « srflx » : l'adresse IP n'est jamais transmise au correspondant.
            if (plan.relaisSeulement) iceTransportsType = PeerConnection.IceTransportsType.RELAY
        }
        gathering.value = PeerConnection.IceGatheringState.NEW
        val p = f.createPeerConnection(config, peerObserver(callId)) ?: throw IllegalStateException(Tr.s(R.string.webrtc_indisponible))
        pc = p
        // Canal de données négocié (même identifiant des deux côtés) : raccrocher, état de la caméra.
        val init = DataChannel.Init().apply { negotiated = true; id = 0; ordered = true }
        dc = p.createDataChannel("tessera", init)?.also { it.registerObserver(channelObserver(callId, it)) }
        return p
    }

    /** Micro et (éventuelle) vidéo. Côté appelé, après setRemoteDescription : les transceivers de l'offre sont réutilisés. */
    private fun addLocalTracks(p: PeerConnection) {
        val f = factory ?: return
        val aSrc = f.createAudioSource(MediaConstraints())
        audioSource = aSrc
        val aTrack = f.createAudioTrack("tessera-a", aSrc)
        aTrack.setEnabled(!_state.value.muted)
        audioTrack = aTrack
        p.addTrack(aTrack, listOf("tessera"))
        // Piste vidéo toujours négociée (éteinte tant que la caméra ne tourne pas) : la caméra peut s'allumer en cours d'appel.
        val vSrc = f.createVideoSource(false)
        videoSource = vSrc
        val vTrack = f.createVideoTrack("tessera-v", vSrc)
        vTrack.setEnabled(false)
        synchronized(sinkLock) {
            videoTrack = vTrack
            localSink?.let { runCatching { vTrack.addSink(it) } }
        }
        p.addTrack(vTrack, listOf("tessera"))
    }

    private var frontCamera = true

    private fun startCamera(): Boolean {
        if (capturer != null) return true
        val src = videoSource ?: return false
        val ctx = egl?.eglBaseContext ?: return false
        return runCatching {
            val en = Camera2Enumerator(app)
            val names = en.deviceNames
            val name = names.firstOrNull { en.isFrontFacing(it) } ?: names.firstOrNull() ?: return false
            val cap = en.createCapturer(name, null) ?: return false
            val helper = SurfaceTextureHelper.create("tessera-camera", ctx)
            cap.initialize(helper, app, src.capturerObserver)
            cap.startCapture(1280, 720, 30)
            capturer = cap
            textureHelper = helper
            frontCamera = en.isFrontFacing(name)
            videoTrack?.setEnabled(true)
            true
        }.getOrDefault(false)
    }

    private fun stopCamera() {
        runCatching { videoTrack?.setEnabled(false) }
        runCatching { capturer?.stopCapture() }
        runCatching { capturer?.dispose() }
        runCatching { textureHelper?.dispose() }
        capturer = null
        textureHelper = null
    }

    private fun peerObserver(callId: String) = object : PeerConnection.Observer {
        override fun onSignalingChange(newState: PeerConnection.SignalingState?) {}
        override fun onIceConnectionChange(newState: PeerConnection.IceConnectionState?) {
            if (newState != null) scope.launch { onIce(callId, newState) }
        }
        override fun onIceConnectionReceivingChange(receiving: Boolean) {}
        override fun onIceGatheringChange(newState: PeerConnection.IceGatheringState?) {
            if (newState != null) gathering.value = newState
        }
        override fun onIceCandidate(candidate: IceCandidate?) {} // ICE non ruisselant : candidats inclus dans le SDP
        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}
        override fun onAddStream(stream: MediaStream?) {}
        override fun onRemoveStream(stream: MediaStream?) {}
        override fun onDataChannel(dataChannel: DataChannel?) {}
        override fun onRenegotiationNeeded() {}
        override fun onTrack(transceiver: RtpTransceiver?) {
            val track = runCatching { transceiver?.receiver?.track() }.getOrNull()
            if (track is VideoTrack) {
                scope.launch {
                    if (_state.value.callId != callId) return@launch
                    synchronized(sinkLock) {
                        remoteVideo = track
                        remoteSink?.let { runCatching { track.addSink(it) } }
                    }
                }
            }
        }
    }

    private fun channelObserver(callId: String, channel: DataChannel) = object : DataChannel.Observer {
        override fun onBufferedAmountChange(previousAmount: Long) {}
        override fun onStateChange() {
            val open = runCatching { channel.state() == DataChannel.State.OPEN }.getOrDefault(false)
            if (open) scope.launch {
                if (_state.value.callId == callId) sendControl(if (_state.value.cameraOn) "cam:1" else "cam:0")
            }
        }
        override fun onMessage(buffer: DataChannel.Buffer?) {
            val data = buffer?.data ?: return
            if (data.remaining() > 64) return
            val bytes = ByteArray(data.remaining()).also { data.get(it) }
            val text = bytes.toString(Charsets.UTF_8)
            scope.launch {
                if (_state.value.callId != callId) return@launch
                when (text) {
                    "bye" -> finish(Tr.s(R.string.appel_termine_2), notifyPeer = false)
                    "cam:1" -> _state.value = _state.value.copy(remoteCameraOn = true)
                    "cam:0" -> _state.value = _state.value.copy(remoteCameraOn = false)
                }
            }
        }
    }

    private fun sendControl(text: String): Boolean {
        val channel = dc ?: return false
        return runCatching {
            channel.state() == DataChannel.State.OPEN &&
                channel.send(DataChannel.Buffer(ByteBuffer.wrap(text.toByteArray()), false))
        }.getOrDefault(false)
    }

    private suspend fun onIce(callId: String, s: PeerConnection.IceConnectionState) {
        val cur = _state.value
        if (cur.callId != callId || !inCall) return
        when (s) {
            PeerConnection.IceConnectionState.CONNECTED, PeerConnection.IceConnectionState.COMPLETED -> {
                disconnectJob?.cancel()
                if (cur.phase == Phase.CONNECTING || cur.phase == Phase.OUTGOING) {
                    timeoutJob?.cancel()
                    audio.stopRingback()
                    _state.value = cur.copy(
                        phase = Phase.ACTIVE,
                        activeSince = if (cur.activeSince == 0L) SystemClock.elapsedRealtime() else cur.activeSince,
                        message = null,
                    )
                    updateVerification()
                }
            }
            PeerConnection.IceConnectionState.DISCONNECTED -> {
                disconnectJob?.cancel()
                disconnectJob = scope.launch {
                    delay(10_000)
                    if (_state.value.callId == callId && inCall) finish(Tr.s(R.string.connexion_perdue), notifyPeer = false)
                }
            }
            PeerConnection.IceConnectionState.FAILED -> finish(
                if (avecRelais) Tr.s(R.string.connexion_impossible) else
                    Tr.s(R.string.connexion_impossible_ce_reseau_bloque),
                notifyPeer = true,
            )
            else -> Unit
        }
    }

    private fun armConnectTimeout(callId: String) {
        timeoutJob?.cancel()
        timeoutJob = scope.launch {
            delay(20_000)
            if (isCurrent(callId, Phase.CONNECTING)) {
                finish(Tr.s(if (avecRelais) R.string.connexion_impossible else R.string.connexion_impossible_ce_reseau_bloque_2), notifyPeer = true)
            }
        }
    }

    private fun updateVerification() {
        val o = offerSdp?.let { CallSignal.dtlsFingerprint(it) } ?: return
        val a = answerSdp?.let { CallSignal.dtlsFingerprint(it) } ?: return
        _state.value = _state.value.copy(verification = CallSignal.verificationEmojis(_state.value.callId, o, a))
    }

    /**
     * À appeler après chaque attente : si l'on a raccroché entre-temps, la connexion est déjà détruite et la toucher
     * ferait fermer l'appli (mémoire native libérée).
     */
    private fun encoreLa(p: PeerConnection) {
        if (pc !== p) throw IllegalStateException("appel terminé")
    }

    /**
     * Envoi borné d'un signal d'appel : sans réseau, l'écriture au serveur attendrait indéfiniment et l'écran d'appel
     * resterait figé. Deuxième essai si le premier n'aboutit pas (un doublon est ignoré : même identifiant d'appel).
     */
    private suspend fun envoyerSur(uid: String, s: SealedContent): Result<Unit> {
        repeat(2) { withTimeoutOrNull(9_000) { canal.envoyer(uid, s) }?.let { return it } }
        return Result.failure(java.io.IOException("délai dépassé"))
    }

    private suspend fun awaitGathered(p: PeerConnection): String {
        // Une adresse joignable depuis Internet est indispensable pour relier deux réseaux différents : on l'attend
        // jusqu'à 7 s sur un réseau lent, mais on part dès qu'elle est là (sans attendre les serveurs muets).
        val utile = if (avecRelais) "typ relay" else "typ srflx"
        val debut = SystemClock.elapsedRealtime()
        while (gathering.value != PeerConnection.IceGatheringState.COMPLETE) {
            val ecoule = SystemClock.elapsedRealtime() - debut
            if (ecoule > 7_000) break
            if (ecoule > 1_200 && p.localDescription?.description?.contains(utile) == true) break
            delay(100)
            encoreLa(p)
        }
        encoreLa(p)
        return p.localDescription?.description ?: throw IllegalStateException("description locale absente")
    }

    // ======================================================================== Session, fin

    private fun beginSession(speaker: Boolean, camera: Boolean) {
        // Le bouton haut-parleur montre la sortie réelle : éteint dès qu'un casque a pris le son.
        audio.onSortie = { parleur -> scope.launch { if (inCall && _state.value.speakerOn != parleur) _state.value = _state.value.copy(speakerOn = parleur) } }
        audio.start(speaker)
        CallService.start(app, camera)
        startInboxWatch()
    }

    /**
     * Pendant un appel, la boîte est écoutée ici aussi : l'appli peut se verrouiller (arrière-plan),
     * l'écoute de l'écran principal s'arrête alors, mais la réponse ou la fin d'appel doivent arriver.
     */
    private fun startInboxWatch() {
        if (inboxJob?.isActive == true || !canal.enLigne) return
        inboxJob = ioScope.launch {
            runCatching {
                canal.ecouter()
            }
        }
    }

    private suspend fun finish(message: String, notifyPeer: Boolean, reason: String = CallSignal.HANGUP) {
        val cur = _state.value
        if (!inCall) return
        timeoutJob?.cancel()
        disconnectJob?.cancel()
        if (notifyPeer) {
            if (sendControl("bye")) {
                delay(300) // laisse partir le message sur le canal chiffré avant de fermer
            } else {
                ioScope.launch { canal.envoyer(cur.peerUid, signal(cur.callId, CallSignal.END, reason = reason)) }
            }
        }
        release()
        _state.value = cur.copy(phase = Phase.ENDED, message = message, cameraOn = false, remoteCameraOn = false)
        scheduleIdle()
    }

    private fun scheduleIdle() {
        endedJob?.cancel()
        val ended = _state.value
        endedJob = scope.launch {
            delay(2_500)
            if (_state.value === ended) _state.value = CallState()
            // Écoute de la boîte arrêtée un peu plus tard (jamais depuis l'intérieur de son propre traitement).
            if (!inCall) {
                inboxJob?.cancel()
                inboxJob = null
            }
        }
    }

    private fun release() {
        audio.stop()
        stopCamera()
        synchronized(sinkLock) {
            localSink?.let { s -> runCatching { videoTrack?.removeSink(s) } }
            remoteSink?.let { s -> runCatching { remoteVideo?.removeSink(s) } }
            remoteVideo = null
        }
        dc?.let { ch ->
            runCatching { ch.unregisterObserver() }
            runCatching { ch.close() }
            runCatching { ch.dispose() }
        }
        dc = null
        runCatching { pc?.dispose() }
        pc = null
        synchronized(sinkLock) {
            runCatching { videoTrack?.dispose() }
            videoTrack = null
        }
        runCatching { audioTrack?.dispose() }
        audioTrack = null
        runCatching { videoSource?.dispose() }
        videoSource = null
        runCatching { audioSource?.dispose() }
        audioSource = null
        pendingOffer = null
        offerSdp = null
        answerSdp = null
        CallService.stop(app)
    }

    private fun isCurrent(callId: String, phase: Phase): Boolean = _state.value.callId == callId && _state.value.phase == phase

    private fun addMissed(from: String, name: String, at: Long, video: Boolean) {
        _missed.value = (listOf(MissedCall(from, name, at, video)) + _missed.value).take(20)
    }

    private fun signal(callId: String, op: String, sdp: String? = null, video: Boolean = false, reason: String? = null) =
        SealedContent(
            Ids.random(), SealedContent.CALL, sentAt = System.currentTimeMillis(),
            callId = callId, callOp = op, sdp = sdp, video = video, reason = reason,
        )

    // ======================================================================== Outils SDP

    /** Attente bornée d'une réponse de WebRTC : une connexion fermée peut ne jamais répondre. */
    private suspend fun <T : Any> borne(p: PeerConnection, bloc: suspend () -> T): T {
        encoreLa(p)
        val r = withTimeoutOrNull(10_000) { bloc() } ?: throw IllegalStateException("WebRTC ne répond pas")
        encoreLa(p)
        return r
    }

    private suspend fun PeerConnection.awaitCreate(offer: Boolean): SessionDescription = borne(this) {
        suspendCancellableCoroutine { cont ->
            val obs = object : SdpObserver {
                override fun onCreateSuccess(sdp: SessionDescription?) {
                    if (!cont.isActive) return
                    if (sdp != null) cont.resume(sdp) else cont.resumeWithException(IllegalStateException("SDP vide"))
                }
                override fun onCreateFailure(error: String?) {
                    if (cont.isActive) cont.resumeWithException(IllegalStateException(error ?: "création SDP"))
                }
                override fun onSetSuccess() {}
                override fun onSetFailure(error: String?) {}
            }
            if (offer) createOffer(obs, MediaConstraints()) else createAnswer(obs, MediaConstraints())
        }
    }

    private suspend fun PeerConnection.awaitSetLocal(sdp: SessionDescription) = borne(this) { awaitSet { setLocalDescription(it, sdp) } }

    private suspend fun PeerConnection.awaitSetRemote(sdp: SessionDescription) = borne(this) { awaitSet { setRemoteDescription(it, sdp) } }

    private suspend fun awaitSet(call: (SdpObserver) -> Unit): Unit = suspendCancellableCoroutine { cont ->
        call(object : SdpObserver {
            override fun onCreateSuccess(sdp: SessionDescription?) {}
            override fun onCreateFailure(error: String?) {}
            override fun onSetSuccess() {
                if (cont.isActive) cont.resume(Unit)
            }
            override fun onSetFailure(error: String?) {
                if (cont.isActive) cont.resumeWithException(IllegalStateException(error ?: "SDP refusé"))
            }
        })
    }

    private companion object {
        @Volatile var initialized = false
    }
}
