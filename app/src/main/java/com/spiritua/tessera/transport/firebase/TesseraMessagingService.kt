package com.spiritua.tessera.transport.firebase

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.spiritua.tessera.notify.Notifier

/**
 * Réception FCM (pour un futur relais : impossible en Spark, faute de Cloud Functions).
 * Le contenu d'un message FCM est IGNORÉ : seule la notification générique est affichée.
 * Aujourd'hui les notifications viennent de l'écouteur Firestore (appli ouverte) et d'InboxCheckWorker.
 */
class TesseraMessagingService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        Notifier.showSealed(this)
    }

    override fun onNewToken(token: String) {
        // Jeton non publié : aucun serveur d'envoi n'existe en Spark.
    }
}
