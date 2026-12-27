package com.spiritua.tessera.notify

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.spiritua.tessera.TesseraApp
import com.spiritua.tessera.transport.Schema
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

/**
 * Filet de secours des réveils FCM (PushWake) : appli fermée, cette tâche vérifie aussi la boîte
 * toutes les 15 min (minimum imposé par Android) : s'il y a de nouveaux éléments scellés, notification
 * locale générique. Elle purge aussi les contenus locaux de plus de 24 h et, sur le serveur, les
 * documents expirés dont le compte est propriétaire (le forfait Spark n'a pas de TTL).
 */
class InboxCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as TesseraApp).container
        // Coffre local verrouillé (appli redémarrée, code pas encore saisi) : contenus illisibles, purgés au déverrouillage.
        if (container.sensitiveReadable) runCatching { container.vault.purgeExpired() }
        val transport = container.transport
        if (!transport.isRemote || transport.currentUid() == null) return Result.success()
        // Purge physique des documents expirés (sans TTL serveur) : au plus toutes les 6 h ici.
        runCatching { transport.purgeServer(minIntervalMs = 6L * 60 * 60 * 1000) }
        if (inputData.getBoolean(KEY_WAKE, false)) {
            // Relève de rattrapage après un réveil FCM : même traitement que le réveil lui-même.
            return if (withTimeoutOrNull(20_000) { PushWake.relever(applicationContext, container) } != null) Result.success() else Result.retry()
        }
        if (!container.devices.isLinked) runCatching { container.fleurs.passerEnFond(container.sensitiveReadable) }
        val items = withTimeoutOrNull(20_000) { runCatching { transport.inboxServeur() }.getOrNull() } ?: return Result.retry()
        notifyNew(applicationContext, container, items)
        return Result.success()
    }

    companion object {
        private const val NAME = "tessera-inbox-check"
        private const val NAME_ONCE = "tessera-inbox-check-once"

        /** Notification générique « Nouveau message scellé » si un élément scellé n'a pas encore été signalé. */
        fun notifyNew(context: Context, container: com.spiritua.tessera.di.AppContainer, items: List<com.spiritua.tessera.transport.InboxItem>) {
            val sealedIds = items.filter { it.state == Schema.State.SEALED }.map { it.id }.toSet()
            // Un signal d'appel (fin, réponse) n'est pas un message : pas de notification pour lui.
            val aSignaler = sealedIds.filterNot { it in container.messenger.signauxAppel }.toSet()
            // Coffre encore fermé (téléphone redémarré) : impossible de savoir si c'est un message ou un appel.
            if (container.notifications.hasUnseen(aSignaler)) Notifier.showSealed(context, lisible = container.sensitiveReadable)
            container.notifications.markSeen(sealedIds)
        }

        private const val KEY_WAKE = "wake"

        /**
         * Relève unique après un réveil FCM (PushWake) : immédiate si le réveil n'a pas pu finir dans le
         * temps imparti, sinon de rattrapage [delaySeconds] plus tard. Une seule en attente à la fois.
         */
        fun runOnce(context: Context, delaySeconds: Long = 0L) {
            val request = OneTimeWorkRequestBuilder<InboxCheckWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
                .setInputData(androidx.work.workDataOf(KEY_WAKE to true))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(NAME_ONCE, ExistingWorkPolicy.KEEP, request)
        }

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<InboxCheckWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
