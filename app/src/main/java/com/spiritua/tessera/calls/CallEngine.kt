package com.spiritua.tessera.calls

import com.spiritua.tessera.R
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.messaging.SealedContent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.webrtc.EglBase
import org.webrtc.VideoSink

/**
 * Appels audio/vidéo chiffrés de bout en bout.
 *
 * Implémentation réelle : [WebRtcCallEngine] (WebRTC, DTLS-SRTP, signalisation par messages scellés
 * Signal). Mode démo hors ligne : [UnavailableCallEngine].
 */
interface CallEngine {
    enum class Phase {
        IDLE,
        /** Appel sortant : offre envoyée, ça sonne chez le contact. */
        OUTGOING,
        /** Appel entrant : ça sonne ici. */
        RINGING,
        /** Accepté : connexion pair-à-pair et poignée de main DTLS en cours. */
        CONNECTING,
        ACTIVE,
        ENDED,
        UNAVAILABLE,
    }

    data class CallState(
        val phase: Phase = Phase.IDLE,
        val callId: String = "",
        val peerUid: String = "",
        val peerName: String = "",
        val incoming: Boolean = false,
        /** Appel lancé en vidéo (caméra allumée d'emblée, haut-parleur par défaut). */
        val video: Boolean = false,
        /** SystemClock.elapsedRealtime() au moment où l'appel est devenu actif (0 avant). */
        val activeSince: Long = 0L,
        val muted: Boolean = false,
        val cameraOn: Boolean = false,
        /** Caméra avant (aperçu local en miroir). */
        val frontCamera: Boolean = true,
        val speakerOn: Boolean = false,
        val remoteCameraOn: Boolean = false,
        /** 4 emojis dérivés des empreintes DTLS des deux côtés (vides tant qu'elles ne sont pas connues). */
        val verification: List<CallSignal.SasEmoji> = emptyList(),
        /** Message de fin ou d'erreur, en français. */
        val message: String? = null,
    )

    data class MissedCall(val peerUid: String, val peerName: String, val at: Long, val video: Boolean)

    val state: StateFlow<CallState>
    val missed: StateFlow<List<MissedCall>>
    val isAvailable: Boolean

    /** Contexte OpenGL partagé par les rendus vidéo (null hors appel ou en mode démo). */
    val eglContext: EglBase.Context? get() = null

    /** Lance un appel. RECORD_AUDIO (et CAMERA si [video]) doivent déjà être accordées. */
    suspend fun startCall(peerUid: String, peerName: String, video: Boolean)
    /** Décroche l'appel entrant. RECORD_AUDIO doit déjà être accordée (CAMERA si [withCamera]). */
    fun accept(withCamera: Boolean) {}
    fun reject() {}
    fun toggleMute()
    /** Allume/éteint la caméra (CAMERA doit être accordée pour l'allumer). */
    fun toggleCamera() {}
    fun switchCamera() {}
    fun toggleSpeaker() {}
    fun hangUp()
    /** Ferme l'écran de fin d'appel. */
    fun dismiss() {}
    fun clearMissed() {}

    fun setLocalSink(sink: VideoSink?) {}
    fun setRemoteSink(sink: VideoSink?) {}

    /** Signal d'appel authentifié reçu d'un contact (offre, réponse, fin). */
    suspend fun onSignal(fromUid: String, content: SealedContent, sentAt: Long) {}
}

/** Mode démo hors ligne : aucun serveur, donc pas d'appel réel. */
class UnavailableCallEngine : CallEngine {
    private val _state = MutableStateFlow(CallEngine.CallState())
    override val state: StateFlow<CallEngine.CallState> = _state.asStateFlow()
    override val missed: StateFlow<List<CallEngine.MissedCall>> = MutableStateFlow(emptyList())
    override val isAvailable: Boolean = false

    override suspend fun startCall(peerUid: String, peerName: String, video: Boolean) {
        _state.value = CallEngine.CallState(
            CallEngine.Phase.UNAVAILABLE, peerUid = peerUid, peerName = peerName, video = video,
            message = Tr.s(R.string.appels_indisponibles_mode_demo_hors),
        )
    }

    override fun toggleMute() {
        _state.value = _state.value.copy(muted = !_state.value.muted)
    }

    override fun hangUp() {
        _state.value = CallEngine.CallState()
    }

    override fun dismiss() {
        _state.value = CallEngine.CallState()
    }
}
