package com.spiritua.tessera.sauvegarde

/** Lecture de la clé pendant la frappe : les six groupes tels qu'ils sont compris, et la faute la plus précise possible. */
object SaisieCle {
    const val GROUPES = CleRecuperation.SYMBOLES / CleRecuperation.GROUPE

    sealed interface Faute {
        /** Groupe à montrer (1 à 6), ou null si on ne sait pas lequel. */
        val groupe: Int?

        /** [saisis] symboles au lieu de 30. */
        data class Longueur(val saisis: Int, override val groupe: Int?) : Faute
        /** Signe absent de l'alphabet de la clé. */
        data class Signe(val signe: String, override val groupe: Int?) : Faute
        /** Groupe différent de celui de la clé affichée (confirmation seulement). */
        data class Different(override val groupe: Int) : Faute
        /** Somme de contrôle fausse : on ne peut pas dire où. */
        data object Copie : Faute { override val groupe: Int? get() = null }
    }

    fun compte(saisie: String): Int = CleRecuperation.normaliser(saisie).length

    /** Toujours [GROUPES] éléments, éventuellement vides ; au-delà de 30 symboles, le surplus n'est pas montré. */
    fun groupes(saisie: String): List<String> {
        val lus = CleRecuperation.normaliser(saisie).chunked(CleRecuperation.GROUPE)
        return List(GROUPES) { lus.getOrElse(it) { "" } }
    }

    /** null si la clé est bien formée et, avec [attendue], identique à la clé affichée. */
    fun faute(saisie: String, attendue: CleRecuperation? = null): Faute? {
        val saisis = groupes(saisie)
        val ecart = attendue?.texte()?.split('-')?.let { bons -> bons.indices.firstOrNull { bons[it] != saisis[it] } }?.plus(1)
        return when (val r = CleRecuperation.lire(saisie)) {
            is CleRecuperation.Lecture.Caractere -> Faute.Signe(
                CleRecuperation.normaliser(saisie)[r.rang - 1].toString(),
                ((r.rang - 1) / CleRecuperation.GROUPE + 1).takeIf { it <= GROUPES },
            )
            is CleRecuperation.Lecture.Longueur -> Faute.Longueur(r.saisis, ecart)
            CleRecuperation.Lecture.Somme -> if (ecart != null) Faute.Different(ecart) else Faute.Copie
            is CleRecuperation.Lecture.Valide -> ecart?.let { Faute.Different(it) }
        }
    }
}
