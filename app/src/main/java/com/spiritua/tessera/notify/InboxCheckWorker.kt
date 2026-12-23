package com.spiritua.tessera.notify

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.spiritua.tessera.TesseraApp
import com.spiritua.tessera.transport.Schema
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

/**
 * Forfait Spark : aucun serveur ne peut envoyer de push. Appli fermée, cette tâche vérifie la boîte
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
        val items = withTimeoutOrNull(20_000) { transport.inbox().first() } ?: return Result.retry()
        val sealedIds = items.filter { it.state == Schema.State.SEALED }.map { it.id }.toSet()
        if (container.notifications.hasUnseen(sealedIds)) Notifier.showSealed(applicationContext)
        container.notifications.markSeen(sealedIds)
        return Result.success()
    }

    companion object {
        private const val NAME = "tessera-inbox-check"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<InboxCheckWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
