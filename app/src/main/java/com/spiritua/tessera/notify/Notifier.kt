package com.spiritua.tessera.notify

import com.spiritua.tessera.i18n.Tr
import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.spiritua.tessera.MainActivity
import com.spiritua.tessera.R

/**
 * Notification LOCALE et générique : « Nouveau message scellé », rien d'autre (ni nom, ni aperçu),
 * masquée sur l'écran verrouillé (VISIBILITY_SECRET).
 */
object Notifier {
    private const val CHANNEL = "sealed"
    private const val NOTIF_ID = 7

    fun showSealed(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL) == null) {
            val ch = NotificationChannel(CHANNEL, Tr.s(R.string.notif_channel_name), NotificationManager.IMPORTANCE_DEFAULT)
            ch.description = Tr.s(R.string.notif_channel_desc)
            ch.lockscreenVisibility = Notification.VISIBILITY_SECRET
            nm.createNotificationChannel(ch)
        }
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notif = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(Tr.s(R.string.app_name))
            .setContentText(Tr.s(R.string.notif_new_message))
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(NOTIF_ID, notif) }
    }

    private const val CALL_CHANNEL = "calls"
    private const val CALL_NOTIF_ID = 8

    /**
     * Appel entrant reçu pendant une relève en arrière-plan (PushWake) : notification générique
     * « Appel entrant » (ni nom, ni numéro) qui ouvre l'écran d'appel en plein écran si Android le
     * permet (USE_FULL_SCREEN_INTENT), sinon en bandeau. Disparaît d'elle-même après la sonnerie.
     */
    fun showIncomingCall(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CALL_CHANNEL) == null) {
            val ch = NotificationChannel(CALL_CHANNEL, Tr.s(R.string.notif_call_channel_name), NotificationManager.IMPORTANCE_HIGH)
            ch.description = Tr.s(R.string.notif_call_channel_desc)
            ch.lockscreenVisibility = Notification.VISIBILITY_SECRET
            nm.createNotificationChannel(ch)
        }
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = PendingIntent.getActivity(context, 1, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notif = NotificationCompat.Builder(context, CALL_CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(Tr.s(R.string.app_name))
            .setContentText(Tr.s(R.string.notif_incoming_call))
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setFullScreenIntent(pi, true)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setTimeoutAfter(com.spiritua.tessera.calls.CallSignal.RING_TIMEOUT_MS)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(CALL_NOTIF_ID, notif) }
    }

    fun cancelIncomingCall(context: Context) {
        runCatching { NotificationManagerCompat.from(context).cancel(CALL_NOTIF_ID) }
    }
}
