package com.spiritua.tessera.ui.auth

import com.spiritua.tessera.devices.DeviceRole
import com.spiritua.tessera.di.AppContainer
import com.spiritua.tessera.domain.sha256
import com.spiritua.tessera.transport.Ids
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext

/**
 * Mise en service du compte sur ce téléphone, après connexion (e-mail vérifié) :
 * pseudo + profil (15 ans et plus), identité Signal générée localement, paquet de clés publié
 * (Kyber obligatoire), 100 prékeys à usage unique, boîte aux lettres (empreinte de la clé d'accès).
 */
object AccountSetup {

    /**
     * [asPrimary] : un appareil « en attente » (compte déjà en service ailleurs) choisit de devenir le principal.
     *
     * Chaque étape réseau a un délai maximal ([SetupSteps]) et laisse une trace dans [SetupJournal] ;
     * un échec renvoie un [SetupFailure] au message clair. Reprise idempotente : relancer finish après
     * une interruption reprend sans rien casser (pseudo déjà réservé par soi, paquet de clés déjà en
     * ligne à l'identique, prékeys déjà publiées, boîte déjà configurée).
     */
    suspend fun finish(container: AppContainer, uid: String, handle: String, email: String, claimHandle: Boolean, asPrimary: Boolean = false): Result<Unit> =
        withContext(Dispatchers.Default) {
            val t0 = System.currentTimeMillis()
            SetupJournal.log("mise en service : début", (if (claimHandle) "inscription" else "connexion") + (if (asPrimary) ", devenir principal" else ""))
            val r = runCatching {
                val t = container.transport
                var claim = claimHandle
                var effectiveHandle = handle
                if (t.isRemote) {
                    // Reprise : profil déjà créé par une tentative précédente => on garde son pseudo.
                    // Profil absent (lien cliqué puis connexion directe, sans « Vérifier ») => on le crée,
                    // sinon les règles refuseraient le paquet de clés (keys exige users/{uid}.age15).
                    val mine = SetupSteps.run(SetupStep.PROFILE_READ, SetupSteps.NET_MS) { t.myHandle().getOrThrow() }
                    if (mine != null) {
                        if (claim) SetupJournal.log("pseudo déjà réservé par ce compte : réservation sautée")
                        claim = false
                        effectiveHandle = mine
                    } else if (!claim) {
                        claim = true
                        SetupJournal.log("profil absent : réservation du pseudo")
                    }
                }
                if (claim) SetupSteps.run(SetupStep.HANDLE_CLAIM, SetupSteps.NET_MS) { t.claimHandle(effectiveHandle).getOrThrow() }
                // L'identité est liée au compte : uid connu avant la génération des clés.
                container.account.update { it.copy(uid = uid, handle = effectiveHandle, email = email, demo = !t.isRemote) }
                // Appareils liés (docs/SECURITE.md § 13) : un appareil lié ne publie JAMAIS keys/{uid} ;
                // un compte déjà en service ailleurs n'est pas écrasé : choix « lier par QR » ou « devenir principal ».
                val role = container.deviceStore.role.value
                SetupJournal.log("rôle de l'appareil", role.name)
                if (role == DeviceRole.LINKED || (role == DeviceRole.PENDING && !asPrimary)) {
                    container.account.update { it.copy(signedIn = true) }
                    SetupJournal.log("mise en service : appareil lié ou en attente, rien à publier")
                    return@runCatching
                }
                if (!claimHandle && t.isRemote && role == DeviceRole.UNSET && !container.crypto.hasIdentity() &&
                    SetupSteps.run(SetupStep.DEVICE_CHECK, SetupSteps.NET_MS) { t.fetchIdentityKey(uid) } != null
                ) {
                    container.devices.markPending()
                    container.account.update { it.copy(signedIn = true) }
                    SetupJournal.log("mise en service : compte déjà actif ailleurs, appareil en attente")
                    return@runCatching
                }
                // Étapes locales sans délai : un calcul bloquant ne s'interrompt pas ; leur durée est journalisée.
                SetupSteps.run(SetupStep.IDENTITY, null) { container.crypto.ensureIdentity() }
                val bundle = container.crypto.publicBundle()
                SetupSteps.run(SetupStep.KEYS_PUBLISH, SetupSteps.NET_MS) { t.publishKeys(bundle).getOrThrow() }
                // Prékeys à usage unique : une seule fois par identité (marqueur local), sinon chaque tentative
                // en régénérerait 100. Leur échec ne bloque pas la mise en service (prékeys de dernier recours).
                val marker = KEY_OTK_PREFIX + sha256(bundle.identityKey).take(8).joinToString("") { "%02x".format(it) }
                if (container.mailboxKeys.get(marker) == null) {
                    val otk = SetupSteps.run(SetupStep.ONE_TIME_GENERATE, null) { container.crypto.generateOneTimePreKeys(100) }
                    val published = runCatching {
                        SetupSteps.run(SetupStep.ONE_TIME_PUBLISH, SetupSteps.NET_LONG_MS) { t.publishOneTimeKeys(otk).getOrThrow() }
                    }.isSuccess
                    if (published && t.isRemote) container.mailboxKeys.put(marker, byteArrayOf(1))
                } else {
                    SetupJournal.log("prékeys déjà publiées pour cette identité")
                }
                val ak = container.mailboxKeys.get(KEY_ACCESS) ?: Ids.secret32().also { container.mailboxKeys.put(KEY_ACCESS, it) }
                SetupSteps.run(SetupStep.MAILBOX, SetupSteps.NET_MS) {
                    t.configureMailbox(sha256(ak), container.account.state.value.readStatusVisible).getOrThrow()
                }
                container.account.update { it.copy(signedIn = true) }
                container.devices.choosePrimary() // en dernier : l'écran « en attente » reste affiché jusqu'ici
                SetupJournal.log("mise en service : terminée", "${System.currentTimeMillis() - t0} ms")
            }
            SetupJournal.setStep(null)
            val e = r.exceptionOrNull() ?: return@withContext r
            if (e is CancellationException && e !is TimeoutCancellationException) throw e
            if (e !is SetupFailure) SetupJournal.log("mise en service : échec", "${SetupFailure.classify(e).name} ${e.javaClass.simpleName}")
            Result.failure(if (e is SetupFailure) e else SetupFailure(SetupFailure.classify(e), "inconnue", e))
        }

    /**
     * « Réessayer » après un échec de [finish] : la session Firebase est déjà ouverte ; on reprend avec
     * l'uid courant et le pseudo connu (local, sinon celui du profil en ligne). Idempotent.
     */
    suspend fun resume(container: AppContainer, claimHandle: Boolean): Result<Unit> {
        val t = container.transport
        val uid = t.currentUid() ?: return Result.failure(SetupFailure(SetupFailure.Kind.SESSION, "auth", null))
        val st = container.account.state.value
        val handle = st.handle.ifBlank {
            runCatching { SetupSteps.run(SetupStep.PROFILE_READ, SetupSteps.NET_MS) { t.myHandle().getOrThrow() } }.getOrNull().orEmpty()
        }
        if (handle.isBlank()) return Result.failure(SetupFailure(SetupFailure.Kind.SESSION, "auth", null))
        SetupJournal.log("réessai de la mise en service")
        return finish(container, uid, handle, st.email, claimHandle)
    }

    /** Message à afficher pour un échec quelconque (classé, jamais de détail technique à l'écran). */
    fun userMessage(e: Throwable): String = (e as? SetupFailure)?.message ?: SetupFailure(SetupFailure.classify(e), "écran", e).message.orEmpty()

    /** Fait tourner la clé d'accès (bloquer un contact = nouvelle clé remise aux autres seulement). */
    suspend fun rotateAccessKey(container: AppContainer): Result<Unit> = withContext(Dispatchers.Default) {
        runCatching {
            val ak = Ids.secret32()
            container.mailboxKeys.put(KEY_ACCESS, ak)
            container.transport.configureMailbox(sha256(ak), container.account.state.value.readStatusVisible).getOrThrow()
        }
    }

    const val KEY_ACCESS = "accessKey"
    /** Marqueur local « prékeys à usage unique publiées pour l'identité <empreinte> ». */
    private const val KEY_OTK_PREFIX = "otk.published."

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
