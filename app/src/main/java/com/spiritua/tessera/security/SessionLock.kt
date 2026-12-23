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

    /**
     * Fenêtre de grâce pendant qu'un sélecteur système (galerie, fichiers) est ouvert À LA DEMANDE de
     * l'utilisateur : sans elle, l'appli se verrouillerait et le résultat serait perdu. Bornée à 3 min,
     * levée dès le retour ([endExternal]).
     */
    @Volatile private var graceUntil = 0L

    fun beginExternal(maxMs: Long = 180_000L) {
        graceUntil = System.nanoTime() / 1_000_000L + maxMs
    }

    fun endExternal() {
        graceUntil = 0L
    }

    fun lock() {
        if (System.nanoTime() / 1_000_000L < graceUntil) return
        if (_locked.value) return
        _locked.value = true
        val copy = synchronized(listeners) { listeners.toList() }
        copy.forEach { runCatching { it() } }
    }

    private val unlockListeners = mutableListOf<() -> Unit>()

    /** Écouteurs appelés au déverrouillage (relecture des magasins du coffre local, AUD-04). */
    fun onUnlock(listener: () -> Unit) {
        synchronized(unlockListeners) { unlockListeners += listener }
    }

    fun unlock() {
        _locked.value = false
        val copy = synchronized(unlockListeners) { unlockListeners.toList() }
        copy.forEach { runCatching { it() } }
    }
}
