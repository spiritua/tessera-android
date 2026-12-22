package com.spiritua.tessera.security

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * État de verrouillage de la session. Verrouillage automatique dès que l'appli passe en arrière-plan
 * (MainActivity.onStop) ; déverrouillage par biométrie + code.
 * Les écouteurs ([onLock]) effacent les contenus déchiffrés en mémoire (rebrouillage).
 */
class SessionLock {
    private val _locked = MutableStateFlow(true)
    val locked: StateFlow<Boolean> = _locked.asStateFlow()

    private val listeners = mutableListOf<() -> Unit>()

    fun onLock(listener: () -> Unit) {
        synchronized(listeners) { listeners += listener }
    }

    fun lock() {
        if (_locked.value) return
        _locked.value = true
        val copy = synchronized(listeners) { listeners.toList() }
        copy.forEach { runCatching { it() } }
    }

    fun unlock() {
        _locked.value = false
    }
}
