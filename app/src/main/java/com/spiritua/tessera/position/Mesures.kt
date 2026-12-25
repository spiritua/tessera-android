package com.spiritua.tessera.position

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Plusieurs sources interrogées en même temps (sans Android : testé en temps virtuel). */
internal object Mesures {
    /** Rayon d'incertitude, en mètres, à partir duquel on n'attend plus mieux. */
    const val SUFFISANT_M = 50f
    /** Après une première mesure, temps laissé aux autres sources pour faire mieux. */
    const val AFFINAGE_MS = 8_000L

    /**
     * Mesure la plus précise reçue en [delaiMs] au plus. Une source muette (GPS en intérieur) ou en erreur ne retarde ni
     * n'annule les autres. [rayon] : incertitude en mètres, null si inconnue. Null si aucune source n'a répondu.
     */
    suspend fun <S, M : Any> meilleure(sources: List<S>, delaiMs: Long, rayon: (M) -> Float?, mesurer: suspend (S) -> M?): M? {
        var retenue: M? = null
        fun incertitude(m: M?): Float = m?.let(rayon) ?: Float.MAX_VALUE
        withTimeoutOrNull(delaiMs) {
            coroutineScope {
                val recues = Channel<M?>(Channel.UNLIMITED)
                val demandes = sources.map { s ->
                    launch {
                        val m = try {
                            mesurer(s)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                        recues.send(m)
                    }
                }
                var attendues = sources.size
                suspend fun suivante() {
                    val m = recues.receive()
                    attendues--
                    if (m != null && (retenue == null || incertitude(m) < incertitude(retenue))) retenue = m
                }
                while (attendues > 0 && retenue == null) suivante()
                withTimeoutOrNull(AFFINAGE_MS) { while (attendues > 0 && incertitude(retenue) > SUFFISANT_M) suivante() }
                demandes.forEach { it.cancel() }
            }
        }
        return retenue
    }
}
