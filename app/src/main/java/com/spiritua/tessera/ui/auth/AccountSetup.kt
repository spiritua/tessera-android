package com.spiritua.tessera.ui.auth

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

    suspend fun finish(container: AppContainer, uid: String, handle: String, email: String, claimHandle: Boolean): Result<Unit> =
        withContext(Dispatchers.Default) {
            runCatching {
                val t = container.transport
                if (claimHandle) t.claimHandle(handle).getOrThrow()
                // L'identité est liée au compte : uid connu avant la génération des clés.
                container.account.update { it.copy(uid = uid, handle = handle, email = email, demo = !t.isRemote) }
                container.crypto.ensureIdentity()
                t.publishKeys(container.crypto.publicBundle()).getOrThrow()
                runCatching { t.publishOneTimeKeys(container.crypto.generateOneTimePreKeys(100)).getOrThrow() }
                val ak = container.mailboxKeys.get(KEY_ACCESS) ?: Ids.secret32().also { container.mailboxKeys.put(KEY_ACCESS, it) }
                t.configureMailbox(sha256(ak), container.account.state.value.readStatusVisible).getOrThrow()
                container.account.update { it.copy(signedIn = true) }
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
