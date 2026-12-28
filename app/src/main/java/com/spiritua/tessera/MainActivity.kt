package com.spiritua.tessera

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import com.spiritua.tessera.i18n.AppLocale
import com.spiritua.tessera.security.ClavierDiscret
import com.spiritua.tessera.ui.TesseraRoot
import com.spiritua.tessera.ui.theme.TesseraTheme

/**
 * Activité unique (Compose). FragmentActivity est une ComponentActivity : elle est requise par
 * androidx.biometric (BiometricPrompt).
 *
 * Anti-capture : FLAG_SECURE dès onCreate (captures, enregistrement d'écran, aperçu des applis récentes),
 * aperçu « Récents » désactivé (Android 13+), capture du son par d'autres applis interdite (Android 10+).
 * Verrouillage automatique dès que l'activité n'est plus visible.
 */
class MainActivity : FragmentActivity() {

    // Android 8 à 12 : langue choisie dans Réglages (Android 13+ : LocaleManager s'en charge).
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            setRecentsScreenshotEnabled(false)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            getSystemService(AudioManager::class.java)?.setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_NONE)
        }
        // Aucune autre appli ne peut dessiner par-dessus Luzelle (faux boutons, touches détournées). Android 12 et plus.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) window.setHideOverlayWindows(true)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        val container = (application as TesseraApp).container
        if (savedInstanceState == null) recevoirPartage(intent)
        setContent {
            TesseraTheme {
                ClavierDiscret { TesseraRoot(container = container, activity = this) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        recevoirPartage(intent)
    }

    /** Menu « Partager » : gardé jusqu'au déverrouillage ; l'Intent est vidé pour ne pas resservir à la recréation. */
    private fun recevoirPartage(i: Intent?) {
        if ((application as TesseraApp).container.partage.recevoir(i)) setIntent(Intent(this, MainActivity::class.java))
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            (application as TesseraApp).container.sessionLock.lock()
        }
    }
}
