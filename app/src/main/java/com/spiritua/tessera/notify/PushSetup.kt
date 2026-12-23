package com.spiritua.tessera.notify

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.messaging.FirebaseMessaging
import com.spiritua.tessera.devices.DeviceRole
import com.spiritua.tessera.di.AppContainer
import com.spiritua.tessera.transport.firebase.FirebaseTransport
import com.spiritua.tessera.transport.firebase.PushTokens
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await

/**
 * Enregistrement du jeton FCM de CE téléphone sur le serveur (push/{uid}/tok/{d}), pour les réveils
 * instantanés envoyés par les fonctions (functions/src/reveil.js). Le réveil ne contient rien : le
 * téléphone relève ensuite lui-même sa boîte (PushWake).
 *
 *  - publication : au passage au premier plan et à chaque nouveau jeton (onNewToken), seulement si le
 *    jeton, le compte ou le numéro d'appareil a changé, ou si la dernière publication date de plus de
 *    30 jours (le nettoyage quotidien supprime les jetons non renouvelés depuis 60 jours) ;
 *  - jamais pendant une liaison (rôle PENDING : le téléphone n'a pas encore son numéro et écraserait
 *    le jeton de l'appareil principal) ;
 *  - suppression : déconnexion / effacement de l'appareil ([unregister]) et suppression du compte
 *    (FirebaseTransport.deleteAccountData).
 * Le filet de secours (InboxCheckWorker, toutes les 15 min) reste en place.
 */
object PushSetup {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private const val K_TOKEN = "t"
    private const val K_UID = "u"
    private const val K_DEVICE = "d"
    private const val K_AT = "at"
    private const val REFRESH_MS = 30L * 24 * 3600 * 1000

    /** À appeler sans attendre (premier plan, nouveau jeton). */
    fun syncAsync(container: AppContainer, freshToken: String? = null) {
        scope.launch { runCatching { sync(container, freshToken) } }
    }

    private fun ready(container: AppContainer): Boolean {
        if (!container.firebaseEnabled || container.transport !is FirebaseTransport) return false
        val user = FirebaseAuth.getInstance().currentUser ?: return false
        val account = container.account.state.value
        return user.isEmailVerified && account.signedIn && !account.demo && account.uid == user.uid &&
            account.handle.isNotBlank() && container.deviceStore.role.value != DeviceRole.PENDING
    }

    suspend fun sync(container: AppContainer, freshToken: String? = null) = mutex.withLock {
        if (!ready(container)) return@withLock
        val transport = container.transport as FirebaseTransport
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return@withLock
        val device = container.deviceStore.deviceId()
        val token = freshToken ?: FirebaseMessaging.getInstance().token.await()
        val s = container.pushState
        val last = s.getString(K_AT)?.toLongOrNull() ?: 0L
        val same = s.getString(K_TOKEN) == token && s.getString(K_UID) == uid && s.getInt(K_DEVICE) == device
        if (same && System.currentTimeMillis() - last < REFRESH_MS) return@withLock
        val tokens = PushTokens(transport)
        // Numéro d'appareil changé sur ce téléphone (liaison) : l'ancien document ne doit pas rester.
        val oldDevice = s.getInt(K_DEVICE)
        if (s.getString(K_UID) == uid && oldDevice != null && oldDevice != device) runCatching { tokens.remove(oldDevice) }
        tokens.publish(device, token)
        s.putString(K_TOKEN, token)
        s.putString(K_UID, uid)
        s.putInt(K_DEVICE, device)
        s.putString(K_AT, System.currentTimeMillis().toString())
    }

    /** Déconnexion ou effacement de CE téléphone : retire son jeton du serveur, puis l'invalide chez Google. */
    suspend fun unregister(container: AppContainer) = mutex.withLock {
        val s = container.pushState
        val device = s.getInt(K_DEVICE)
        val transport = container.transport as? FirebaseTransport
        if (transport != null && device != null && FirebaseAuth.getInstance().currentUser?.uid == s.getString(K_UID)) {
            runCatching { PushTokens(transport).remove(device) }
        }
        if (container.firebaseEnabled) runCatching { FirebaseMessaging.getInstance().deleteToken().await() }
        listOf(K_TOKEN, K_UID, K_DEVICE, K_AT).forEach { runCatching { s.remove(it) } }
    }
}
