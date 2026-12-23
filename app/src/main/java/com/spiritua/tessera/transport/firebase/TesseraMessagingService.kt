package com.spiritua.tessera.transport.firebase

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.spiritua.tessera.TesseraApp
import com.spiritua.tessera.notify.PushSetup
import com.spiritua.tessera.notify.PushWake

/**
 * Réception FCM. Les fonctions serveur (functions/src/reveil.js) n'envoient qu'un réveil « data-only »
 * { t: "w" } sans contenu ni expéditeur : le téléphone relève lui-même sa boîte chiffrée (PushWake).
 * Tout autre message est ignoré (aucune notification affichée sur la foi d'un contenu reçu).
 */
class TesseraMessagingService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        if (message.data["t"] == "w") PushWake.handle(this)
    }

    override fun onNewToken(token: String) {
        val app = applicationContext as? TesseraApp ?: return
        PushSetup.syncAsync(app.container, token)
    }
}
