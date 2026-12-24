package com.spiritua.tessera.domain

/**
 * Règles métier de Luzelle, en Kotlin pur (testées en JVM, sans Android).
 * Toutes les heures sont en millisecondes depuis l'époque Unix.
 */

/** Modes de lecture choisis à l'envoi (écran « Sceller »). */
enum class ReadMode(val label: String, val detail: String, val windowMs: Long, val singleView: Boolean) {
    MURMURE("Murmure", "30 s", 30_000L, false),
    SOUFFLE("Souffle", "60 s", 60_000L, false),
    ECLAIR("Éclair", "une vue", 15_000L, true);

    companion object {
        fun fromKey(key: String?): ReadMode = entries.firstOrNull { it.name == key } ?: MURMURE
    }
}

object Expiry {
    /** Tout disparaît 24 h après l'envoi : des deux téléphones et du serveur (TTL Firestore). */
    const val LIFETIME_MS: Long = 24L * 60 * 60 * 1000

    fun expiresAt(sentAt: Long): Long = sentAt + LIFETIME_MS

    fun isExpired(sentAt: Long, now: Long): Boolean = now >= expiresAt(sentAt)

    /** Temps restant (>= 0). */
    fun remaining(sentAt: Long, now: Long): Long = (expiresAt(sentAt) - now).coerceAtLeast(0)

    /** « disparaît dans 23 h », « dans 12 min »… */
    fun label(sentAt: Long, now: Long): String {
        val r = remaining(sentAt, now)
        val h = r / 3_600_000
        val m = (r / 60_000) % 60
        return when {
            r <= 0 -> "effacé"
            h >= 1 -> "disparaît dans $h h"
            m >= 1 -> "disparaît dans $m min"
            else -> "disparaît dans moins d'une minute"
        }
    }
}

/** Fenêtre d'ouverture temporaire d'un message scellé (déverrouillage). */
data class UnlockWindow(val mode: ReadMode, val openedAt: Long) {
    fun closesAt(): Long = openedAt + mode.windowMs
    fun isOpen(now: Long): Boolean = now in openedAt until closesAt()
    fun secondsLeft(now: Long): Int = (((closesAt() - now) + 999) / 1000).toInt().coerceAtLeast(0)
}

/**
 * Règle de retrait d'un message envoyé (décidée avec Boris) :
 *  - pendant 5 minutes après l'envoi seulement ;
 *  - seulement s'il n'a pas encore été ouvert par le destinataire ;
 *  - qui masque son statut « lu » ne peut pas retirer ses messages (sinon l'échec du retrait
 *    trahirait la lecture).
 * La décision finale est prise (et signée) par le téléphone du destinataire ; le serveur vérifie le délai.
 */
object RetractionRule {
    const val WINDOW_MS: Long = 5L * 60 * 1000

    enum class Verdict { ALLOWED, TOO_LATE, ALREADY_OPENED, READ_STATUS_HIDDEN, EXPIRED }

    /** Vérification côté expéditeur (affichage du bouton « Retirer · 3:42 »). */
    fun senderCheck(sentAt: Long, now: Long, senderHidesReadStatus: Boolean): Verdict = when {
        senderHidesReadStatus -> Verdict.READ_STATUS_HIDDEN
        Expiry.isExpired(sentAt, now) -> Verdict.EXPIRED
        now - sentAt > WINDOW_MS -> Verdict.TOO_LATE
        now < sentAt -> Verdict.TOO_LATE // horloge incohérente : on refuse
        else -> Verdict.ALLOWED
    }

    /**
     * Décision côté destinataire (c'est elle qui fait foi). Si le DESTINATAIRE masque son « lu »,
     * aucun retrait n'est possible (sinon un échec trahirait la lecture) : le serveur le refuse aussi
     * (rv == true et rvAt <= at exigés pour les deux boîtes).
     */
    fun recipientDecision(
        sentAt: Long,
        requestedAt: Long,
        openedByRecipient: Boolean,
        recipientHidesReadStatus: Boolean = false,
    ): Verdict = when {
        recipientHidesReadStatus -> Verdict.READ_STATUS_HIDDEN
        openedByRecipient -> Verdict.ALREADY_OPENED
        requestedAt - sentAt > WINDOW_MS || requestedAt < sentAt -> Verdict.TOO_LATE
        else -> Verdict.ALLOWED
    }

    /**
     * L'état « o » (ouvert) n'est JAMAIS écrit sur le serveur par qui masque son « lu » :
     * l'ouverture reste purement locale.
     */
    fun mayPublishOpened(readStatusVisible: Boolean): Boolean = readStatusVisible

    /** Secondes restantes pour retirer (0 si plus possible). */
    fun secondsLeft(sentAt: Long, now: Long): Int =
        (((sentAt + WINDOW_MS) - now) / 1000).toInt().coerceIn(0, (WINDOW_MS / 1000).toInt())

    fun formatCountdown(seconds: Int): String = "%d:%02d".format(seconds / 60, seconds % 60)
}

/**
 * Modification d'un message texte par son auteur. Même délai que le retrait : le temps de corriger une faute ou un
 * mauvais mot, une seule durée à retenir ; au-delà, on ne réécrit pas ce que l'autre a lu et auquel il a répondu.
 * Le téléphone qui reçoit fait foi : il compare les deux heures du SERVEUR (message et modification).
 */
object ModificationRule {
    const val WINDOW_MS: Long = RetractionRule.WINDOW_MS
    /** Temps d'envoi toléré à la réception : une modification lancée à 4 min 59 n'est pas perdue. */
    const val TRANSIT_MS: Long = 60_000L
    /** Modifications par message (chacune coûte une unité de quota). */
    const val MAX = 5

    enum class Verdict { ALLOWED, TOO_LATE, TOO_MANY }

    fun senderCheck(sentAt: Long, now: Long, revision: Int): Verdict = when {
        now < sentAt || now - sentAt > WINDOW_MS -> Verdict.TOO_LATE
        revision >= MAX -> Verdict.TOO_MANY
        else -> Verdict.ALLOWED
    }

    /** [revision] : version affichée ; [proposee] : version reçue. Un rejeu ou une version dépassée est refusé. */
    fun recipientAccepts(sentAt: Long, editedAt: Long, revision: Int, proposee: Int): Boolean =
        proposee in 1..MAX && proposee > revision && editedAt - sentAt in 0..(WINDOW_MS + TRANSIT_MS)
}

/**
 * Effacement local fondé sur l'heure SERVEUR d'envoi (champ at = serverTimestamp) et une horloge
 * MONOTONE (SystemClock.elapsedRealtime) : changer l'heure du téléphone ne prolonge rien.
 *
 * À la réception on note (atServeur, heureMurale, elapsedRealtime). L'âge du message à la réception
 * est estimé par max(0, heureMurale - atServeur) ; ensuite seul le temps monotone écoulé compte.
 */
data class LocalExpiry(val serverSentAt: Long, val receivedWall: Long, val receivedElapsed: Long) {
    /** Âge (ms) du message à la réception, jamais négatif ni supérieur à 24 h. */
    fun ageAtReceipt(): Long = (receivedWall - serverSentAt).coerceIn(0L, Expiry.LIFETIME_MS)

    /** Instant (horloge monotone) où le message doit être effacé du téléphone. */
    fun eraseAtElapsed(): Long = receivedElapsed + (Expiry.LIFETIME_MS - ageAtReceipt())

    fun isExpired(nowElapsed: Long): Boolean = nowElapsed >= eraseAtElapsed()

    /**
     * Après un redémarrage, elapsedRealtime repart de zéro : [nowElapsed] < [receivedElapsed]
     * signifie qu'on a redémarré ; on retombe alors sur l'heure murale, bornée par l'heure serveur.
     */
    fun isExpiredAfterReboot(nowElapsed: Long, nowWall: Long): Boolean =
        if (nowElapsed >= receivedElapsed) isExpired(nowElapsed)
        else nowWall >= serverSentAt + Expiry.LIFETIME_MS || nowWall < serverSentAt - Expiry.LIFETIME_MS
}
