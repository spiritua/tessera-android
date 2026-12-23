package com.spiritua.tessera.ui.theme

import android.content.Context
import android.os.Build
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Réglages d'ambiance (Réglages → Ambiance) : « Ciel vivant », « Parallaxe », « Vibrations ».
 * Rien de sensible : simples préférences d'affichage, dans des SharedPreferences dédiées.
 * « Supprimer les animations » (échelle d'animation système à 0) arrête tout mouvement, quels que soient ces réglages.
 */
object Ambiance {
    private const val PREFS = "ambiance"
    private const val K_SKY = "cielVivant"
    private const val K_PARALLAX = "parallaxe"
    private const val K_HAPTICS = "vibrations"

    private val _livingSky = MutableStateFlow(true)
    private val _parallax = MutableStateFlow(true)
    private val _haptics = MutableStateFlow(true)
    val livingSky: StateFlow<Boolean> = _livingSky
    val parallax: StateFlow<Boolean> = _parallax
    val haptics: StateFlow<Boolean> = _haptics

    @Volatile private var loaded = false
    @Volatile private var appContext: Context? = null

    /** Charge les préférences une fois (idempotent). */
    fun init(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val app = context.applicationContext ?: context
            appContext = app
            runCatching {
                val p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                _livingSky.value = p.getBoolean(K_SKY, true)
                _parallax.value = p.getBoolean(K_PARALLAX, true)
                _haptics.value = p.getBoolean(K_HAPTICS, true)
            }
            loaded = true
        }
    }

    fun setLivingSky(v: Boolean) { _livingSky.value = v; save(K_SKY, v) }
    fun setParallax(v: Boolean) { _parallax.value = v; save(K_PARALLAX, v) }
    fun setHaptics(v: Boolean) { _haptics.value = v; save(K_HAPTICS, v) }

    private fun save(key: String, v: Boolean) {
        runCatching { appContext?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit()?.putBoolean(key, v)?.apply() }
    }

    /** « Supprimer les animations » : échelle d'animation système à 0. */
    fun systemReducedMotion(context: Context): Boolean =
        runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)

    /** Vibration « tick » (scellé, touche) : seulement si « Vibrations » est actif. */
    fun tick(view: View) {
        if (!_haptics.value) return
        val c = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY
        view.performHapticFeedback(c)
    }

    /** Vibration « soft » (arrivée, touche du clavier). */
    fun soft(view: View) {
        if (!_haptics.value) return
        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }
}

/** Mouvement autorisé pour l'écran courant (faux si « Supprimer les animations »). Surchargé dans les tests de capture. */
val LocalMotion = compositionLocalOf<Boolean?> { null }

/** true si l'appli peut animer (système + préférence de l'écran). */
@Composable
fun motionAllowed(): Boolean {
    LocalMotion.current?.let { return it }
    val context = LocalContext.current
    return remember { !Ambiance.systemReducedMotion(context) }
}

@Composable
fun ambianceState(flow: StateFlow<Boolean>): State<Boolean> {
    val context = LocalContext.current
    remember { Ambiance.init(context) }
    return flow.collectAsState()
}
