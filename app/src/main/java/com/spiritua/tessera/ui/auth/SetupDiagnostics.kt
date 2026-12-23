package com.spiritua.tessera.ui.auth

import androidx.annotation.StringRes
import com.spiritua.tessera.R
import com.spiritua.tessera.i18n.Tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withTimeout
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Journal de diagnostic LOCAL de la mise en service (et de la connexion) : étapes horodatées, durées,
 * type d'erreur. Jamais de clé, d'e-mail, de pseudo, d'uid ni de contenu : les détails sont filtrés
 * par [sanitize] avant d'être écrits. Consultable et copiable depuis l'écran d'attente (« Détails »)
 * et depuis Réglages, pour l'envoyer à qui aide au dépannage. 200 lignes au plus, sur ce téléphone seul.
 */
object SetupJournal {
    private const val MAX_LINES = 200
    private val lock = Any()
    private val lines = ArrayDeque<String>()
    @Volatile private var file: File? = null
    /** Horloge injectable (tests). */
    @Volatile internal var clock: () -> Long = { System.currentTimeMillis() }

    private val _step = MutableStateFlow<SetupStep?>(null)
    /** Étape en cours (affichée sous le bouton pendant l'attente), null au repos. */
    val step: StateFlow<SetupStep?> = _step

    private val _revision = MutableStateFlow(0)
    /** Change à chaque ligne (rafraîchit l'affichage du journal). */
    val revision: StateFlow<Int> = _revision

    /** Fichier de persistance (sans données sensibles) ; appelé une fois par AppContainer. */
    fun attach(dir: File) {
        synchronized(lock) {
            if (file != null) return
            val f = File(dir, "diagnostic-mise-en-service.log")
            file = f
            runCatching {
                if (f.exists()) f.readLines().takeLast(MAX_LINES).forEach { lines.addLast(it) }
            }
        }
    }

    fun log(event: String, detail: String = "") {
        val stamp = SimpleDateFormat("dd/MM HH:mm:ss.SSS", Locale.ROOT).format(Date(clock()))
        val d = sanitize(detail)
        val line = if (d.isEmpty()) "$stamp $event" else "$stamp $event · $d"
        synchronized(lock) {
            lines.addLast(line)
            while (lines.size > MAX_LINES) lines.removeFirst()
            file?.let { f -> runCatching { f.parentFile?.mkdirs(); f.writeText(lines.joinToString("\n")) } }
        }
        _revision.value = _revision.value + 1
    }

    internal fun setStep(s: SetupStep?) { _step.value = s }

    fun text(): String = synchronized(lock) { lines.joinToString("\n") }

    fun clear() {
        synchronized(lock) {
            lines.clear()
            file?.let { runCatching { it.delete() } }
        }
        _revision.value = _revision.value + 1
    }

    private val EMAIL = Regex("[^\\s@]+@[^\\s@]+")
    private val LONG_TOKEN = Regex("[A-Za-z0-9+/=_-]{16,}")

    /** Retire e-mails et toute suite longue (uid, jetons, clés, empreintes) ; 160 caractères au plus. */
    fun sanitize(s: String): String =
        s.replace('\n', ' ')
            .replace(EMAIL, "<e-mail>")
            .replace(LONG_TOKEN, "<id>")
            .take(160)
}

/** Étapes de la mise en service, dans l'ordre (le nom technique sert au journal). */
enum class SetupStep(val code: String, @StringRes val label: Int) {
    AUTH("auth", R.string.diag_etape_auth),
    PROFILE_READ("profil.lecture", R.string.diag_etape_profil),
    HANDLE_CLAIM("pseudo.reservation", R.string.diag_etape_pseudo),
    DEVICE_CHECK("appareil.verification", R.string.diag_etape_appareil),
    IDENTITY("identite.locale", R.string.diag_etape_identite),
    KEYS_PUBLISH("cles.publication", R.string.diag_etape_cles),
    ONE_TIME_GENERATE("prekeys.generation", R.string.diag_etape_prekeys),
    ONE_TIME_PUBLISH("prekeys.publication", R.string.diag_etape_prekeys_envoi),
    MAILBOX("boite.configuration", R.string.diag_etape_boite),
}

/** Échec d'une étape, avec un message clair pour l'écran (le détail technique va au journal). */
class SetupFailure(val kind: Kind, val stepCode: String, cause: Throwable?) :
    Exception(Tr.s(kind.message), cause) {
    enum class Kind(@StringRes val message: Int) {
        TIMEOUT(R.string.diag_err_delai),
        CONFIG(R.string.diag_err_config),
        NETWORK(R.string.diag_err_reseau),
        QUOTA(R.string.diag_err_quota),
        SESSION(R.string.diag_err_session),
        OTHER(R.string.diag_err_autre),
    }

    companion object {
        /**
         * Classe une exception sans dépendre des classes Firebase (tests JVM) : nom de classe, code
         * Firestore (champ « code » lu par réflexion) et message.
         */
        fun classify(t: Throwable): Kind {
            if (t is SetupFailure) return t.kind
            if (t is TimeoutCancellationException) return Kind.TIMEOUT
            var e: Throwable? = t
            while (e != null) {
                val name = e.javaClass.simpleName
                val code = firestoreCode(e)
                when {
                    name == "QuotaWait" -> return Kind.QUOTA
                    code == "PERMISSION_DENIED" || code == "FAILED_PRECONDITION" || code == "INVALID_ARGUMENT" -> return Kind.CONFIG
                    code == "UNAUTHENTICATED" || name.contains("InvalidUser") || name.contains("RecentLogin") -> return Kind.SESSION
                    code == "UNAVAILABLE" || code == "DEADLINE_EXCEEDED" || name.contains("Network") ||
                        e is java.io.IOException -> return Kind.NETWORK
                    code == "RESOURCE_EXHAUSTED" -> return Kind.QUOTA
                }
                e = e.cause
            }
            return Kind.OTHER
        }

        private fun firestoreCode(e: Throwable): String? = runCatching {
            if (!e.javaClass.name.contains("firestore", ignoreCase = true)) return null
            e.javaClass.getMethod("getCode").invoke(e)?.toString()
        }.getOrNull()
    }
}

/** Exécution d'une étape : journal (début, fin, durée), délai maximal, échec classé. */
object SetupSteps {
    /** Écritures et lectures Firestore d'une étape. */
    const val NET_MS = 30_000L
    /** Lots volumineux (200 prékeys, ~170 Kio). */
    const val NET_LONG_MS = 90_000L

    suspend fun <T> run(step: SetupStep, timeoutMs: Long?, block: suspend () -> T): T {
        val t0 = SetupJournal.clock()
        SetupJournal.setStep(step)
        SetupJournal.log("→ ${step.code}")
        try {
            val r = if (timeoutMs != null) withTimeout(timeoutMs) { block() } else block()
            SetupJournal.log("✓ ${step.code}", "${SetupJournal.clock() - t0} ms")
            return r
        } catch (e: Throwable) {
            val kind = SetupFailure.classify(e)
            SetupJournal.log("✗ ${step.code}", "${kind.name} ${SetupJournal.clock() - t0} ms ${e.javaClass.simpleName} ${e.message.orEmpty()}")
            if (e is CancellationException && e !is TimeoutCancellationException) throw e
            throw if (e is SetupFailure) e else SetupFailure(kind, step.code, e)
        }
    }
}
