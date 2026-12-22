package com.spiritua.tessera.calls

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Appels audio/vidéo chiffrés de bout en bout — interface seulement.
 *
 * L'implémentation prévue repose sur WebRTC (DTLS-SRTP, clés vérifiées par la session Signal), par
 * exemple io.getstream:stream-webrtc-android, branchée derrière cette interface. La signalisation
 * passera par des enveloppes scellées dans la boîte aux lettres. Tant qu'elle n'est pas branchée,
 * [UnavailableCallEngine] répond « à venir » sans bloquer la compilation.
 */
interface CallEngine {
    enum class Phase { IDLE, RINGING, CONNECTING, ACTIVE, ENDED, UNAVAILABLE }

    data class CallState(
        val phase: Phase = Phase.IDLE,
        val peerName: String = "",
        val video: Boolean = false,
        val elapsedSeconds: Int = 0,
        val muted: Boolean = false,
    )

    val state: StateFlow<CallState>
    val isAvailable: Boolean

    suspend fun startCall(peerUid: String, peerName: String, video: Boolean)
    fun toggleMute()
    fun hangUp()
}

class UnavailableCallEngine : CallEngine {
    private val _state = MutableStateFlow(CallEngine.CallState())
    override val state: StateFlow<CallEngine.CallState> = _state.asStateFlow()
    override val isAvailable: Boolean = false

    override suspend fun startCall(peerUid: String, peerName: String, video: Boolean) {
        _state.value = CallEngine.CallState(CallEngine.Phase.UNAVAILABLE, peerName, video)
    }

    override fun toggleMute() {
        _state.value = _state.value.copy(muted = !_state.value.muted)
    }

    override fun hangUp() {
        _state.value = CallEngine.CallState(CallEngine.Phase.ENDED)
    }
}
