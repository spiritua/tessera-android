package com.spiritua.tessera.ui.auth

import com.spiritua.tessera.devices.DeviceRole
import com.spiritua.tessera.di.AppContainer
import com.spiritua.tessera.domain.sha256
import com.spiritua.tessera.transport.Ids
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Mise en service du compte sur ce téléphone, après connexion (e-mail vérifié) :
 * pseudo + profil (15 ans et plus), identité Signal générée localement, paquet de clés publié
 * (Kyber obligatoire), 100 prékeys à usage unique, boîte aux lettres (empreinte de la clé d'accès).
 */
object AccountSetup {

    /** [asPrimary] : un appareil « en attente » (compte déjà en service ailleurs) choisit de devenir le principal. */
    suspend fun finish(container: AppContainer, uid: String, handle: String, email: String, claimHandle: Boolean, asPrimary: Boolean = false): Result<Unit> =
        withContext(Dispatchers.Default) {
            runCatching {
                val t = container.transport
                if (claimHandle) t.claimHandle(handle).getOrThrow()
                // L'identité est liée au compte : uid connu avant la génération des clés.
                container.account.update { it.copy(uid = uid, handle = handle, email = email, demo = !t.isRemote) }
                // Appareils liés (docs/SECURITE.md § 12) : un appareil lié ne publie JAMAIS keys/{uid} ;
                // un compte déjà en service ailleurs n'est pas écrasé : choix « lier par QR » ou « devenir principal ».
                val role = container.deviceStore.role.value
                if (role == DeviceRole.LINKED || (role == DeviceRole.PENDING && !asPrimary)) {
                    container.account.update { it.copy(signedIn = true) }
                    return@runCatching
                }
                if (!claimHandle && t.isRemote && role == DeviceRole.UNSET && !container.crypto.hasIdentity() &&
                    t.fetchIdentityKey(uid) != null
                ) {
                    container.devices.markPending()
                    container.account.update { it.copy(signedIn = true) }
                    return@runCatching
                }
                container.crypto.ensureIdentity()
                t.publishKeys(container.crypto.publicBundle()).getOrThrow()
                runCatching { t.publishOneTimeKeys(container.crypto.generateOneTimePreKeys(100)).getOrThrow() }
                val ak = container.mailboxKeys.get(KEY_ACCESS) ?: Ids.secret32().also { container.mailboxKeys.put(KEY_ACCESS, it) }
                t.configureMailbox(sha256(ak), container.account.state.value.readStatusVisible).getOrThrow()
                container.account.update { it.copy(signedIn = true) }
                container.devices.choosePrimary() // en dernier : l'écran « en attente » reste affiché jusqu'ici
            }
        }

    /** Fait tourner la clé d'accès (bloquer un contact = nouvelle clé remise aux autres seulement). */
    suspend fun rotateAccessKey(container: AppContainer): Result<Unit> = withContext(Dispatchers.Default) {
        runCatching {
            val ak = Ids.secret32()
            container.mailboxKeys.put(KEY_ACCESS, ak)
            container.transport.configureMailbox(sha256(ak), container.account.state.value.readStatusVisible).getOrThrow()
        }
    }

    const val KEY_ACCESS = "accessKey"

    /** Force du mot de passe sur 4 (jauge de l'inscription). */
    fun passwordScore(pw: String): Int {
        if (pw.isEmpty()) return 0
        var score = 0
        if (pw.length >= 10) score++
        if (pw.length >= 14) score++
        if (pw.any { it.isUpperCase() } && pw.any { it.isLowerCase() }) score++
        if (pw.any { it.isDigit() } && pw.any { !it.isLetterOrDigit() }) score++
        return score.coerceIn(if (pw.length >= 6) 1 else 0, 4)
    }
}
