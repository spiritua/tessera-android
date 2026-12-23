package com.spiritua.tessera.security

/**
 * Attente après des codes faux, sur une horloge MONOTONE (AUD-04).
 *
 * - Le temps écoulé se mesure avec `SystemClock.elapsedRealtime()` (injecté : [elapsed]) : changer
 *   l'heure ou le fuseau dans les Réglages n'a aucun effet.
 * - `elapsedRealtime` repart de zéro au démarrage : l'identifiant de démarrage ([bootId], par ex.
 *   `Settings.Global.BOOT_COUNT`) détecte un redémarrage ; l'attente en cours RECOMMENCE alors en
 *   entier (redémarrer ne fait jamais gagner de temps).
 * - Le compteur d'échecs est persistant (magasin chiffré, [State]) et il est incrémenté, attente
 *   comprise, AVANT la vérification ([beginAttempt]) : tuer l'appli pendant le calcul ne sert à rien.
 * - Attente : 30 s après [FREE_ATTEMPTS] échecs, puis doublée à chaque échec, plafonnée à 32 min.
 * - Effacement facultatif après [wipeAfter] échecs (réglage de l'utilisateur, désactivé par défaut).
 *
 * Code pur (tests JVM : PinLockoutTest).
 */
class PinLockout(
    private val load: () -> State,
    private val save: (State) -> Unit,
    private val elapsed: () -> Long,
    private val bootId: () -> String,
) {
    /** État persistant : échecs consécutifs, attente imposée (ms), ancre monotone et démarrage de l'ancre. */
    data class State(val fails: Int = 0, val waitMs: Long = 0L, val anchor: Long = 0L, val boot: String = "")

    /** Temps d'attente restant (ms) ; 0 = un essai est permis. */
    fun remainingMs(): Long {
        val s = load()
        if (s.waitMs <= 0L) return 0L
        val now = elapsed()
        val boot = bootId()
        if (s.boot != boot || now < s.anchor) {
            // Redémarrage (ou horloge monotone incohérente) : l'attente reprend en entier à partir de maintenant.
            save(s.copy(anchor = now, boot = boot))
            return s.waitMs
        }
        return (s.waitMs - (now - s.anchor)).coerceAtLeast(0L)
    }

    /**
     * À appeler juste AVANT de vérifier un code : l'essai est compté comme un échec ET l'attente
     * correspondante est déjà imposée, jusqu'à preuve du contraire ([onSuccess]). Tuer l'appli pendant
     * la vérification ne fait donc gagner ni un essai ni du temps.
     */
    fun beginAttempt(): Int {
        val s = load()
        val fails = s.fails + 1
        save(State(fails, waitFor(fails), elapsed(), bootId()))
        return fails
    }

    /** Code faux : impose l'attente correspondant au nombre d'échecs ; renvoie l'attente (ms, 0 si aucune). */
    fun onFailure(): Long {
        val s = load()
        val wait = waitFor(s.fails)
        save(s.copy(waitMs = wait, anchor = elapsed(), boot = bootId()))
        return wait
    }

    /** Code juste : tout est remis à zéro. */
    fun onSuccess() = save(State())

    fun fails(): Int = load().fails

    /** Essais restants avant la première attente. */
    fun freeLeft(): Int = (FREE_ATTEMPTS - load().fails).coerceAtLeast(0)

    /** Vrai si l'effacement est activé ([wipeAfter] > 0) et que le nombre d'échecs l'atteint. */
    fun shouldWipe(wipeAfter: Int): Boolean = wipeAfter > 0 && load().fails >= wipeAfter

    companion object {
        const val FREE_ATTEMPTS = 5
        const val BASE_WAIT_MS = 30_000L
        const val MAX_SHIFT = 6 // 30 s × 2^6 = 32 min
        /** Seuil proposé pour l'effacement facultatif. */
        const val WIPE_THRESHOLD = 15

        fun waitFor(fails: Int): Long =
            if (fails < FREE_ATTEMPTS) 0L else BASE_WAIT_MS shl (fails - FREE_ATTEMPTS).coerceAtMost(MAX_SHIFT)

        fun encode(s: State): String = "${s.fails}|${s.waitMs}|${s.anchor}|${s.boot.replace("|", "")}"

        fun decode(raw: String?): State {
            val p = raw?.split('|') ?: return State()
            if (p.size != 4) return State(fails = FREE_ATTEMPTS, waitMs = waitFor(FREE_ATTEMPTS)) // état abîmé : prudence
            return State(p[0].toIntOrNull() ?: FREE_ATTEMPTS, p[1].toLongOrNull() ?: 0L, p[2].toLongOrNull() ?: 0L, p[3])
        }
    }
}
