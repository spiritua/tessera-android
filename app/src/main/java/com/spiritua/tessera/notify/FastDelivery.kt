package com.spiritua.tessera.notify

import com.spiritua.tessera.i18n.Tr
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.spiritua.tessera.MainActivity
import com.spiritua.tessera.R
import com.spiritua.tessera.TesseraApp
import com.spiritua.tessera.security.EncryptedFileStore
import com.spiritua.tessera.transport.Schema
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * « Livraison rapide » (docs/NOTIFICATIONS.md) : le forfait Spark ne permet aucun push serveur.
 * Option, DÉSACTIVÉE par défaut : un service au premier plan discret garde l'écoute Firestore de la
 * boîte ouverte, appli fermée, et affiche la notification générique « Nouveau message scellé » dès
 * qu'une enveloppe arrive (rien n'est déchiffré : le code et la biométrie restent exigés).
 * Coût : connexion réseau permanente → batterie (quelques % par jour selon le réseau et le fabricant).
 * Sans elle : vérification toutes les 15 min par [InboxCheckWorker] (minimum imposé par Android).
 */
class FastDelivery(private val store: EncryptedFileStore) {
    private val _enabled = MutableStateFlow(store.getString(KEY) == "1")
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    fun set(context: Context, on: Boolean) {
        store.putString(KEY, if (on) "1" else "0")
        _enabled.value = on
        if (on) FastDeliveryService.start(context) else FastDeliveryService.stop(context)
    }

    /** À l'ouverture de l'appli (premier plan : démarrage autorisé par Android 12+). */
    fun ensureRunning(context: Context) {
        if (_enabled.value) FastDeliveryService.start(context)
    }

    private companion object { const val KEY = "on" }
}

/**
 * Service au premier plan de type « specialUse » (Android 14+) : le type « dataSync » est limité à
 * 6 h par 24 h pour les applis qui visent Android 15+, inadapté à une écoute permanente. À déclarer
 * dans la Play Console (« Déclaration des services au premier plan ») avec la justification du manifeste.
 */
class FastDeliveryService : Service() {
    private var scope: CoroutineScope? = null
    private var listening: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val ok = runCatching {
            ServiceCompat.startForeground(
                this, NOTIF_ID, ongoing(this),
                if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
            )
        }.isSuccess
        if (!ok) {
            stopSelf()
            return START_NOT_STICKY
        }
        val container = (application as TesseraApp).container
        if (!container.fastDelivery.enabled.value || !container.transport.isRemote || container.transport.currentUid() == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (listening?.isActive != true) {
            val s = scope ?: CoroutineScope(SupervisorJob() + Dispatchers.Default).also { scope = it }
            listening = s.launch {
                // L'écoute se rétablit seule (réseau, jeton) ; on la relance si le flux se termine.
                while (container.transport.currentUid() != null && container.fastDelivery.enabled.value) {
                    runCatching {
                        container.transport.inbox().collect { items ->
                            val ids = items.filter { it.state == Schema.State.SEALED }.map { it.id }.toSet()
                            if (container.notifications.hasUnseen(ids)) Notifier.showSealed(applicationContext)
                            container.notifications.markSeen(ids)
                        }
                    }
                    delay(30_000)
                }
                stopSelf()
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        scope?.cancel()
        scope = null
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "connexion"
        private const val NOTIF_ID = 11

        fun start(context: Context) {
            runCatching { ContextCompat.startForegroundService(context, Intent(context, FastDeliveryService::class.java)) }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, FastDeliveryService::class.java)) }
        }

        /** Notification permanente minimale : importance la plus basse, rien sur l'écran verrouillé. */
        private fun ongoing(context: Context): Notification {
            val nm = context.getSystemService(NotificationManager::class.java)
            if (nm != null && nm.getNotificationChannel(CHANNEL) == null) {
                val ch = NotificationChannel(CHANNEL, Tr.s(R.string.livraison_rapide), NotificationManager.IMPORTANCE_MIN)
                ch.description = Tr.s(R.string.connexion_maintenue_pour_etre_prevenu)
                ch.lockscreenVisibility = Notification.VISIBILITY_SECRET
                ch.setShowBadge(false)
                nm.createNotificationChannel(ch)
            }
            val pi = PendingIntent.getActivity(
                context, 1, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            return NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_launcher_monochrome)
                .setContentTitle(Tr.s(R.string.app_name))
                .setContentText(Tr.s(R.string.livraison_rapide_active))
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .setVisibility(NotificationCompat.VISIBILITY_SECRET)
                .setOngoing(true)
                .setShowWhen(false)
                .setSilent(true)
                .setContentIntent(pi)
                .build()
        }
    }
}

/** Redémarrage après le démarrage du téléphone ou une mise à jour, seulement si l'option est active. */
class FastDeliveryBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val container = (context.applicationContext as? TesseraApp)?.container ?: return
        container.fastDelivery.ensureRunning(context)
    }
}

/** Alertes de sécurité (appareil lié ajouté, liste falsifiée) : texte masqué sur l'écran verrouillé. */
object SecurityNotifier {
    private const val CHANNEL = "securite"
    private const val NOTIF_ID = 12

    fun show(context: Context, text: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL) == null) {
            val ch = NotificationChannel(CHANNEL, Tr.s(R.string.alertes_securite), NotificationManager.IMPORTANCE_HIGH)
            ch.lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            nm.createNotificationChannel(ch)
        }
        val pi = PendingIntent.getActivity(
            context, 2, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val public = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(Tr.s(R.string.alerte_securite_tessera))
            .build()
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(Tr.s(R.string.alerte_securite))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(public)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        runCatching { androidx.core.app.NotificationManagerCompat.from(context).notify(NOTIF_ID, n) }
    }
}
