package com.spiritua.tessera.ui.guide

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Préférences locales du guide : tutoriels vus (une lueur sur la carte, jamais de compteur) et proposition
 * « Découvrir Luzelle en 2 minutes » déjà faite. Rien ne quitte le téléphone.
 */
object GuidePrefs {
    private const val PREFS = "guide"
    private const val K_VUS = "vus"
    private const val K_PROPOSE = "propose"

    private val _vus = MutableStateFlow<Set<String>>(emptySet())
    val vus: StateFlow<Set<String>> = _vus
    @Volatile private var loaded = false

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun init(context: Context) {
        if (loaded) return
        loaded = true
        _vus.value = runCatching { prefs(context).getStringSet(K_VUS, emptySet())?.toSet() }.getOrNull() ?: emptySet()
    }

    fun marquerVu(context: Context, id: String) {
        init(context)
        if (id in _vus.value) return
        _vus.value = _vus.value + id
        runCatching { prefs(context).edit().putStringSet(K_VUS, HashSet(_vus.value)).apply() }
    }

    /** Vrai tant que la proposition d'accueil n'a été ni acceptée ni passée. */
    fun aProposer(context: Context): Boolean =
        runCatching { !prefs(context).getBoolean(K_PROPOSE, false) }.getOrDefault(false)

    fun proposee(context: Context) {
        runCatching { prefs(context).edit().putBoolean(K_PROPOSE, true).apply() }
    }
}
