package com.spiritua.tessera

import android.app.Application
import android.content.res.Configuration
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.spiritua.tessera.di.AppContainer
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.notify.InboxCheckWorker
import com.spiritua.tessera.security.AppCheckInstaller

class TesseraApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        Tr.init(this)
        container = AppContainer(this)
        if (container.firebaseEnabled) {
            runCatching { AppCheckInstaller.install() }
        }
        // Verrouillage dès que toute l'appli passe en arrière-plan (en plus de MainActivity.onStop).
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) {
                container.sessionLock.lock()
            }
            // Jeton FCM des réveils instantanés : (re)publié seulement s'il a changé (notify/PushSetup).
            override fun onStart(owner: LifecycleOwner) {
                if (container.firebaseEnabled) com.spiritua.tessera.notify.PushSetup.syncAsync(container)
            }
        })
        // On efface les contenus de plus de 24 h à chaque rebrouillage.
        container.sessionLock.onLock { if (container.sensitiveReadable) container.vault.relockAll() }
        container.sessionLock.onLock { com.spiritua.tessera.ui.screens.PhotosClaires.vider() }
        container.sessionLock.onLock { container.partage.oublier() }
        container.sessionLock.onUnlock { container.onVaultUnlocked() }
        runCatching { InboxCheckWorker.schedule(this) }
        com.spiritua.tessera.messaging.Autocollants.catalogue = {
            com.spiritua.tessera.ui.components.Portraits.catalogue(this).mapTo(HashSet()) { it.code }
        }
        // Restes de vidéo en cours de préparation (appli tuée pendant un transcodage) : effacés.
        Thread { runCatching { com.spiritua.tessera.media.VideoPrep.wipeTemp(this) } }.start()
        // Emojis maison : catalogue lu une fois, hors du fil principal.
        Thread { runCatching { com.spiritua.tessera.ui.emoji.EmojiCatalog.init(this) } }.start()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        Tr.invalidate() // langue changée (réglages Android 13+ ou langue du système)
    }
}
