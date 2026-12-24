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
 * Notification LOCALE et générique : une phrase de la luciole annonce un nouveau message, rien d'autre (ni nom, ni aperçu),
 * visible aussi sur l'écran verrouillé puisqu'elle ne dit rien d'autre.
 */
object Notifier {
    /** Nouveaux canaux (24/12/2026) : bannière, son et écran verrouillé ; Android ne permet pas de relever un ancien canal. */
    private const val CHANNEL = "messages"
    private const val NOTIF_ID = 7

    private val JOUR = intArrayOf(R.string.notif_luciole_1, R.string.notif_luciole_2, R.string.notif_luciole_3, R.string.notif_luciole_4)
    private val NUIT = intArrayOf(R.string.notif_luciole_nuit_1, R.string.notif_luciole_nuit_2, R.string.notif_luciole_3)
    private val MATIN = intArrayOf(R.string.notif_luciole_matin, R.string.notif_luciole_1, R.string.notif_luciole_2)

    /** Phrase de la luciole selon l'heure du téléphone ; elle ne dépend jamais du message ni de son auteur. */
    internal fun phraseLuciole(heure: Int, tirage: Int): Int {
        val choix = when (heure) {
            in 5..9 -> MATIN
            in 10..19 -> JOUR
            else -> NUIT
        }
        return choix[Math.floorMod(tirage, choix.size)]
    }

    /** La luciole de l'icône, en rond, à côté du texte. */
    private fun luciole(context: Context): android.graphics.Bitmap? = runCatching {
        val n = 192
        val bmp = android.graphics.Bitmap.createBitmap(n, n, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        c.clipPath(android.graphics.Path().apply { addCircle(n / 2f, n / 2f, n / 2f, android.graphics.Path.Direction.CW) })
        // Les calques d'une icône adaptative débordent d'un quart de chaque côté.
        val m = n / 4
        for (id in intArrayOf(R.drawable.ic_launcher_background, R.drawable.ic_launcher_foreground)) {
            ContextCompat.getDrawable(context, id)?.apply { setBounds(-m, -m, n + m, n + m); draw(c) }
        }
        bmp
    }.getOrNull()

    /** L'appli est à l'écran (même verrouillée) : le message s'y voit déjà, aucune notification. */
    private fun appliVisible(): Boolean = runCatching {
        androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
    }.getOrDefault(false)

    fun showSealed(context: Context, lisible: Boolean = true) {
        if (appliVisible()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL) == null) {
            val ch = NotificationChannel(CHANNEL, Tr.s(R.string.notif_channel_name), NotificationManager.IMPORTANCE_HIGH)
            ch.description = Tr.s(R.string.notif_channel_desc)
            ch.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            ch.enableVibration(true)
            runCatching { nm.deleteNotificationChannel("sealed") }
            nm.createNotificationChannel(ch)
        }
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val phrase = Tr.s(phraseLuciole(java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY), (System.currentTimeMillis() / 1000).toInt()))
        val notif = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setLargeIcon(luciole(context))
            .setColor(0xFFD0EC68.toInt())
            .setContentTitle(Tr.s(if (lisible) R.string.notif_new_message else R.string.notif_message_ou_appel))
            .setContentText(phrase)
            .setStyle(NotificationCompat.BigTextStyle().bigText(phrase))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(NOTIF_ID, notif) }
    }

    /** Distinct du canal silencieux « calls » de l'appel en cours (CallService). */
    private const val CALL_CHANNEL = "appels-entrants"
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
            ch.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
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
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setFullScreenIntent(pi, true)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setTimeoutAfter(com.spiritua.tessera.calls.CallSignal.RING_TIMEOUT_MS)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(CALL_NOTIF_ID, notif) }
    }

    /** Appli ouverte et déverrouillée : les messages sont sous les yeux, la notification n'a plus lieu d'être. */
    fun cancelSealed(context: Context) {
        runCatching { NotificationManagerCompat.from(context).cancel(NOTIF_ID) }
    }

    fun cancelIncomingCall(context: Context) {
        runCatching { NotificationManagerCompat.from(context).cancel(CALL_NOTIF_ID) }
    }
}
