package com.spiritua.tessera.messaging

import com.spiritua.tessera.R
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.ui.auth.SetupFailure
import com.spiritua.tessera.ui.auth.SetupJournal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import java.security.MessageDigest

/**
 * Demandes de contact (envoi, acceptation) : chaque étape réseau a un délai maximal et laisse une
 * trace dans le journal de diagnostic local ([SetupJournal], même masquage : jamais de pseudo, d'uid,
 * de clé ni de contenu — seulement le code de l'étape, sa durée et le type d'erreur).
 */
object ContactSteps {
    /** Lecture (clé publiée, pseudo). */
    const val READ_MS = 20_000L
    /** Lot d'écriture avec unité de quota (relecture du compteur + réessai inclus). */
    const val SEND_MS = 30_000L
    /** Plafond de toute l'opération (plusieurs étapes, repli éventuel compris). */
    const val TOTAL_MS = 90_000L

    fun log(event: String) = SetupJournal.log("contact.$event")

    suspend fun <T> run(code: String, timeoutMs: Long, block: suspend () -> T): T {
        val t0 = SetupJournal.clock()
        SetupJournal.log("→ contact.$code")
        try {
            val r = withTimeout(timeoutMs) { block() }
            SetupJournal.log("✓ contact.$code", "${SetupJournal.clock() - t0} ms")
            return r
        } catch (e: Throwable) {
            val kind = SetupFailure.classify(e)
            SetupJournal.log("✗ contact.$code", "${kind.name} ${SetupJournal.clock() - t0} ms ${journalDetail(e)}")
            if (e is CancellationException && e !is TimeoutCancellationException) throw e
            throw ContactFailure.of(e)
        }
    }

    /**
     * Détail journalisé : nom de la classe ; texte de l'exception seulement s'il vient de Firebase
     * (code et message fixes, en anglais) — les messages de l'appli peuvent contenir un pseudo.
     */
    internal fun journalDetail(e: Throwable): String {
        val name = e.javaClass.simpleName
        val firebase = e.javaClass.name.contains("firebase", ignoreCase = true)
        return if (firebase) "$name ${e.message.orEmpty()}" else name
    }
}

/**
 * Échec d'une étape de contact, au message affichable tel quel (FirebaseErrors.safe le laisse passer).
 * [kind] : classement de [SetupFailure] (délai, réseau, quota, refus du serveur…).
 */
class ContactFailure(val kind: SetupFailure.Kind, message: String?, cause: Throwable?) : IllegalStateException(message, cause) {
    companion object {
        fun of(e: Throwable): ContactFailure {
            if (e is ContactFailure) return e
            val kind = SetupFailure.classify(e)
            val msg = when (kind) {
                SetupFailure.Kind.TIMEOUT -> Tr.s(R.string.diag_err_delai)
                SetupFailure.Kind.NETWORK -> Tr.s(R.string.diag_err_reseau)
                SetupFailure.Kind.QUOTA -> if (e.javaClass.simpleName == "QuotaWait") e.message else Tr.s(R.string.diag_err_quota)
                SetupFailure.Kind.SESSION -> Tr.s(R.string.diag_err_session)
                SetupFailure.Kind.CONFIG -> Tr.s(R.string.contact_err_refuse)
                // Message écrit par l'appli (« aucun compte… ») : FirebaseErrors.safe filtre le technique.
                SetupFailure.Kind.OTHER -> e.message
            }
            return ContactFailure(kind, msg, e)
        }
    }
}

/**
 * Décisions de la demande de contact, sans dépendance Android (testées sur la JVM).
 * Bogue du 23/12/2026 : une demande reçue AVANT que son auteur remplace la clé de son compte (ou fasse
 * tourner la clé d'accès de sa boîte après un blocage) porte une clé d'accès périmée ; l'acceptation
 * était refusée par les règles (mail/{uid}/items : SHA-256(ak) ≠ akh) et le bouton échouait à chaque fois.
 */
object ContactPlan {
    enum class Accept {
        /** Clé publiée = clé de la demande : on remet notre acceptation scellée dans sa boîte. */
        SEND_ACCEPT,
        /** Demande périmée (nouvelle identité ou clé d'accès refusée) : on lui envoie une demande neuve. */
        RESEND_REQUEST,
    }

    fun beforeAccept(pinnedIk: ByteArray, publishedIk: ByteArray): Accept =
        if (MessageDigest.isEqual(pinnedIk, publishedIk)) Accept.SEND_ACCEPT else Accept.RESEND_REQUEST

    /** Après un échec de l'envoi de l'acceptation : refus des règles = clé d'accès périmée → demande neuve. */
    fun afterAcceptFailure(kind: SetupFailure.Kind): Accept? = if (kind == SetupFailure.Kind.CONFIG) Accept.RESEND_REQUEST else null

    enum class Incoming {
        /** Contact bloqué : ignorée. */
        IGNORE,
        /** Inconnu, ou demande déjà en attente : (re)mise en attente avec la clé et la clé d'accès de CETTE demande. */
        RECEIVED,
        /** Demandes croisées : acceptée directement (clé épinglée = clé de la demande). */
        CROSSED_ACCEPT,
        /** Déjà lié, même clé : il a perdu notre lien (réinstallation) ; on lui renvoie notre acceptation. */
        ACTIVE_REACCEPT,
        /** Déjà lié, AUTRE clé : alerte « clé changée » ; l'acceptation repartira quand l'utilisateur l'aura acceptée. */
        ACTIVE_KEY_CHANGED,
    }

    /** [restaure] : contact revenu d'une sauvegarde ; sa clé épinglée ne change jamais sans alerte, même en demandes croisées. */
    fun incoming(status: String?, blocked: Boolean, pinnedIk: ByteArray?, requestIk: ByteArray, restaure: Boolean = false): Incoming = when {
        blocked -> Incoming.IGNORE
        restaure && status == com.spiritua.tessera.data.Contact.SENT &&
            (pinnedIk == null || !MessageDigest.isEqual(pinnedIk, requestIk)) -> Incoming.ACTIVE_KEY_CHANGED
        status == com.spiritua.tessera.data.Contact.SENT -> Incoming.CROSSED_ACCEPT
        status == com.spiritua.tessera.data.Contact.ACTIVE ->
            if (pinnedIk != null && MessageDigest.isEqual(pinnedIk, requestIk)) Incoming.ACTIVE_REACCEPT else Incoming.ACTIVE_KEY_CHANGED
        else -> Incoming.RECEIVED
    }
}
