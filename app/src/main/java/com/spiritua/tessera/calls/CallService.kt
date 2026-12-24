package com.spiritua.tessera.calls

import com.spiritua.tessera.i18n.Tr
import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.spiritua.tessera.MainActivity
import com.spiritua.tessera.R
import com.spiritua.tessera.TesseraApp

/**
 * Service au premier plan pendant un appel : garde le micro (et la caméra) actifs quand l'appli passe
 * en arrière-plan ou se verrouille. Type « microphone » (+ « camera » si la caméra est allumée),
 * déclaré dans le manifeste (obligatoire sur Android 14+) ; démarré seulement depuis l'appli au premier
 * plan, après l'octroi de RECORD_AUDIO (et CAMERA).
 *
 * Notification générique (« Appel chiffré en cours », sans nom), masquée sur l'écran verrouillé, avec
 * un bouton « Raccrocher ».
 */
class CallService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_HANG_UP) {
            (application as? TesseraApp)?.container?.let { c -> c.calls.hangUp(); if (com.spiritua.tessera.di.AppContainer.ECRANS_APPEL_GROUPE) c.appelsGroupe?.raccrocher() }
            return START_NOT_STICKY
        }
        val wantsCamera = intent?.getBooleanExtra(EXTRA_CAMERA, false) == true
        var type = 0
        if (granted(Manifest.permission.RECORD_AUDIO)) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        if (wantsCamera && granted(Manifest.permission.CAMERA)) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        val started = runCatching {
            ServiceCompat.startForeground(this, NOTIF_ID, notification(), type)
        }.isSuccess
        if (!started) stopSelf()
        return START_NOT_STICKY
    }

    private fun granted(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm != null && nm.getNotificationChannel(CHANNEL) == null) {
            val ch = NotificationChannel(CHANNEL, Tr.s(R.string.call_channel_name), NotificationManager.IMPORTANCE_LOW)
            ch.description = Tr.s(R.string.call_channel_desc)
            ch.lockscreenVisibility = Notification.VISIBILITY_SECRET
            ch.setSound(null, null)
            nm.createNotificationChannel(ch)
        }
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val hangUp = PendingIntent.getService(
            this, 1,
            Intent(this, CallService::class.java).setAction(ACTION_HANG_UP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(Tr.s(R.string.call_ongoing))
            .setContentText(Tr.s(R.string.call_ongoing_desc))
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(open)
            .addAction(0, Tr.s(R.string.call_hang_up), hangUp)
            .build()
    }

    companion object {
        private const val CHANNEL = "calls"
        private const val NOTIF_ID = 11
        private const val EXTRA_CAMERA = "camera"
        private const val ACTION_HANG_UP = "com.spiritua.tessera.calls.HANG_UP"

        /** Démarre (ou met à jour le type de) service au premier plan. À appeler appli au premier plan. */
        fun start(context: Context, camera: Boolean) {
            val i = Intent(context, CallService::class.java).putExtra(EXTRA_CAMERA, camera)
            // startService et non startForegroundService : l'appli est au premier plan, et un appel qui échoue aussitôt
            // (service arrêté avant startForeground) ferait fermer l'appli par Android.
            runCatching { context.startService(i) }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, CallService::class.java)) }
        }
    }
}
