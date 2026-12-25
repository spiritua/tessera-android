package com.spiritua.tessera.circles

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flow

/**
 * Lecture suivie des messages d'un Cercle, du plus ancien au plus récent, sans jamais demander plus de [LIMITE] documents
 * à la fois (borne des règles, `limit <= 200`). Sans Android ni Firestore : tests dans LectureMessagesTest.
 *
 * Une écoute ne montre que les [LIMITE] premiers messages après son départ. Quand elle est pleine, la suivante repart de
 * son dernier message : rien n'est sauté, et un message déjà lu n'est pas relu. Une écoute coupée (réseau, refus) est
 * reprise au même endroit.
 */
class LectureMessages(
    /** Écoute les [LIMITE] premiers messages déposés après [depuis] (ms, exclu) et après [apres] ; une erreur la termine. */
    private val ecouter: (depuis: Long, apres: Repere?) -> Flow<Page>,
    private val maintenant: () -> Long = System::currentTimeMillis,
    private val patienter: suspend (Long) -> Unit = { delay(it) },
) {
    /** Place exacte d'un message : l'heure du serveur seule ne départage pas deux dépôts simultanés. */
    data class Repere(val secondes: Long, val nanos: Int, val id: String) {
        val ms: Long get() = secondes * 1000 + nanos / 1_000_000
    }

    /** État complet d'une écoute, confirmé par le serveur. [fin] : dernier document ; [pleine] : il peut y en avoir d'autres. */
    class Page(val messages: List<ServerCircleMsg>, val fin: Repere?, val pleine: Boolean)

    /** Messages déposés après [depuis] (ms, heure du serveur). Chaque liste suit la précédente sans trou. Ne finit pas. */
    fun suivre(depuis: Long, fenetreMs: Long): Flow<List<ServerCircleMsg>> = flow {
        var base = depuis - RECUL_MS
        var apres: Repere? = null
        var essais = 0
        while (true) {
            var erreur: Throwable? = null
            var dernier: Repere? = null
            // Départ recalculé à chaque écoute : les règles refusent une borne de plus de 24 h.
            val pleine = ecouter(maxOf(base, maintenant() - fenetreMs), apres)
                .catch { erreur = it }
                .firstOrNull { p ->
                    essais = 0
                    dernier = p.fin ?: dernier
                    emit(p.messages)
                    p.pleine && p.fin != null
                }
            val f = dernier
            if (pleine != null && f != null) {
                val recul = f.ms - RECUL_MS
                // En direct, on recule un peu : un dépôt simultané peut apparaître juste après, avec une heure un peu plus ancienne.
                if (f.ms > maintenant() - RECUL_MS && recul > base) { base = recul; apres = null } else apres = f
                continue
            }
            if (erreur == null) return@flow
            if (f != null && f.ms - RECUL_MS > base) { base = f.ms - RECUL_MS; apres = null }
            patienter((PAUSE_MS shl essais.coerceAtMost(6)).coerceAtMost(PAUSE_MAX_MS))
            essais++
        }
    }

    companion object {
        const val LIMITE = 200
        /** Écart possible entre l'heure d'un dépôt et le moment où il devient visible. */
        const val RECUL_MS = 30_000L
        const val PAUSE_MS = 5_000L
        const val PAUSE_MAX_MS = 300_000L
    }
}
