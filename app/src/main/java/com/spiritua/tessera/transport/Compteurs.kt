package com.spiritua.tessera.transport

import kotlinx.coroutines.CancellationException

/** Compteur anti-abus d'un compte supprimé (sans Firebase : testé sur la JVM). */
internal object Compteurs {
    /**
     * [vider] efface l'étiquette du dernier objet payé AVANT [supprimer] : encore actif, le compteur est conservé par les
     * règles et ne doit garder que des nombres et des dates. Étiquette déjà vide : refus sans conséquence.
     * Vrai si le compteur n'existe plus.
     */
    suspend fun retirer(existe: suspend () -> Boolean, vider: suspend () -> Unit, supprimer: suspend () -> Unit): Boolean = try {
        if (existe()) {
            try {
                vider()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
            supprimer()
        }
        true
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }
}
