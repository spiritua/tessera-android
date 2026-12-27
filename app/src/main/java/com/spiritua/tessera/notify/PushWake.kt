package com.spiritua.tessera.notify

import android.content.Context
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import com.spiritua.tessera.TesseraApp
import com.spiritua.tessera.calls.CallEngine
import com.spiritua.tessera.di.AppContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Réveil FCM reçu (message « data-only » { t: "w" }, sans contenu ni expéditeur : functions/src/reveil.js).
 *
 *  - Appli au premier plan : rien à faire, l'écoute Firestore de TesseraRoot a déjà tout.
 *  - Coffre local ouvert (processus encore vivant, code déjà saisi) : relève et traitement de la boîte
 *    comme le ferait l'écran (Messenger.processInbox) ; une offre d'appel fait sonner le moteur d'appel
 *    et affiche « Appel entrant » en plein écran.
 *  - Coffre verrouillé (appli redémarrée, code pas encore saisi) : rien n'est déchiffrable ; on ne peut
 *    donc pas distinguer un appel d'un message (le serveur non plus) → « Nouveau message scellé ».
 *
 * Le serveur n'envoie qu'un réveil par 10 s et par appareil (les créations suivantes y sont regroupées) :
 * chaque réveil programme donc une relève de rattrapage [FOLLOW_UP_S] secondes plus tard (WorkManager,
 * InboxCheckWorker.runOnce), qui récupère ce qui est arrivé pendant la fenêtre. Le tout tient dans le
 * délai qu'Android accorde à un message FCM prioritaire ; au-delà, la relève passe aussi à WorkManager.
 * Le filet de 15 min reste actif.
 */
object PushWake {
    private const val BUDGET_MS = 8_000L
    const val FOLLOW_UP_S = 12L

    /** Appelé sur le fil de FirebaseMessagingService (hors fil principal). */
    fun handle(context: Context) {
        val app = context.applicationContext as? TesseraApp ?: return
        val container = app.container
        if (!container.transport.isRemote || container.transport.currentUid() == null) return
        val done = runBlocking { withTimeoutOrNull(BUDGET_MS) { relever(context, container) } }
        InboxCheckWorker.runOnce(context, delaySeconds = if (done == null) 0L else FOLLOW_UP_S)
    }

    /** Relève unique : traitement si le coffre est ouvert, puis notification générique éventuelle. */
    suspend fun relever(context: Context, container: AppContainer) {
        val foreground = withContext(Dispatchers.Main) {
            ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        }
        // Appli ouverte ET déverrouillée : l'écran principal écoute déjà. Verrouillée, personne n'écoute : on continue.
        if (foreground && !container.sessionLock.locked.value) return
        val transport = container.transport
        val items = transport.inboxServeur()
        var ringing = false
        if (container.sensitiveReadable) {
            runCatching { container.messenger.processInbox(items) }
            // Les demandes sont scellées pour l'appareil principal : un appareil lié ne les traite pas
            // (il ne peut pas les ouvrir et les effaçait avant que le principal les voie).
            if (!container.devices.isLinked) {
                runCatching { container.messenger.processRequests(transport.contactRequests().first()) }
            }
            val call = container.calls.state.value
            // Pétales reçus : téléchargés tant que le serveur les a encore.
            if (!container.devices.isLinked && container.fleurs.ensureLoaded()) {
                kotlinx.coroutines.withTimeoutOrNull(12_000) { runCatching { container.fleurs.travailler() } }
            }
            ringing = call.phase == CallEngine.Phase.RINGING && call.incoming
        }
        if (ringing) {
            // L'élément scellé relevé est (au moins) l'offre d'appel : pas de « Nouveau message » en plus.
            Notifier.showIncomingCall(context)
            container.notifications.markSeen(items.map { it.id }.toSet())
        } else {
            InboxCheckWorker.notifyNew(context, container, items)
        }
    }
}
