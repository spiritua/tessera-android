package com.spiritua.tessera.fleurs

import com.spiritua.tessera.domain.Expiry
import java.security.MessageDigest
import java.util.Base64

/**
 * Règles de l'Anneau et des fleurs, en Kotlin pur (décidées avec Boris, docs/FLEURS.md).
 *
 * Un Anneau relie deux personnes : 8 pétales au plus, 24 h à partir du premier. Plein, ou à la fin des 24 h avec au
 * moins 4 pétales, il devient une fleur, qui fane 24 h plus tard ; sinon il s'efface.
 */
object ReglesFleurs {
    const val PETALES = 8
    const val MINIMUM = 4
    const val ANNEAU_MS = Expiry.LIFETIME_MS
    const val FLEUR_MS = Expiry.LIFETIME_MS
    const val DESCRIPTION_MAX = 80
    const val VIDEO_MAX_MS = 10_000L
    const val VIDEO_MIN_MS = 700L
    /** Durée d'une photo dans la fleur ; une vidéo passe en entier. */
    const val PHOTO_MS = 3_000L
    const val COMMENTAIRE_MAX = 300
    /** Commentaires gardés par fleur, et par personne (une fleur publique ne peut pas être noyée). */
    const val COMMENTAIRES_MAX = 200
    const val COMMENTAIRES_PAR_PERSONNE = 40
    /** Fleurs publiques gardées par source : au-delà, les plus anciennes partent. */
    const val FLEURS_PAR_SOURCE = 12
    /** Délai pour annuler un pétale : rien ne part avant. */
    const val ANNULER_MS = 4_000L
    /** Écart toléré entre l'horloge de l'expéditeur et l'heure du serveur ; au-delà, celle du serveur fait foi. */
    const val HORLOGE_MS = 10 * 60_000L

    /** Pétales gardés avec une même personne (Anneaux successifs des dernières 48 h). */
    const val PETALES_PAR_LIEN = 96
    /** Place prise au plus par les pétales d'une même personne. */
    const val OCTETS_PAR_LIEN = 192L shl 20
    /** Lucioles posées ou reprises par une même personne sur une fleur : au-delà, ignorées. */
    const val GESTES_LUCIOLE = 10
    /** Un Anneau perdu reste rangé un moment : un pétale en route peut encore le sauver. */
    const val SURSIS_MS = 10 * 60_000L
    /** Appli tout juste ouverte : la boîte est relevée avant d'effacer un Anneau perdu. */
    const val EVEIL_MS = 60_000L
    /** Budget des nouvelles d'une fleur publique : réserve, et temps pour regagner un envoi. */
    const val JETONS = 60.0
    const val JETON_MS = 6 * 60_000.0
    const val ENTRE_NOUVELLES_MS = 20_000L

    /** Heure et identifiant d'un pétale : tout ce qu'il faut pour le ranger. */
    interface Rangeable { val id: String; val at: Long }

    /** Un tour d'Anneau : ses pétales dans l'ordre (1 à 8). */
    data class Tour<P : Rangeable>(val petales: List<P>) {
        val tete: P get() = petales.first()
        val plein: Boolean get() = petales.size >= PETALES
        val finAnneau: Long get() = tete.at + ANNEAU_MS
        /** Heure de l'éclosion, connue seulement une fois l'Anneau plein ou terminé. */
        fun eclosion(): Long = if (plein) petales.last().at else finAnneau
        fun eclos(now: Long): Boolean = plein || (petales.size >= MINIMUM && now >= finAnneau)
        fun perdu(now: Long): Boolean = !plein && petales.size < MINIMUM && now >= finAnneau
        fun ouvert(now: Long): Boolean = !plein && now < finAnneau
        fun fane(now: Long): Boolean = eclos(now) && now >= eclosion() + FLEUR_MS
    }

    /**
     * Range les pétales connus en tours successifs. Même résultat sur les deux téléphones, quel que soit l'ordre
     * d'arrivée : deux pétales posés au même instant prennent les places dans l'ordre (heure, identifiant).
     */
    fun <P : Rangeable> classer(petales: Collection<P>): List<Tour<P>> {
        val tours = ArrayList<Tour<P>>()
        for (p in petales.sortedWith(compareBy({ it.at }, { it.id }))) {
            val t = tours.lastOrNull()
            if (t == null || t.plein || p.at >= t.finAnneau) tours += Tour(listOf(p))
            else tours[tours.lastIndex] = Tour(t.petales + p)
        }
        return tours
    }

    /** Heure retenue pour un contenu reçu : celle de l'expéditeur si elle est crédible, sinon celle du serveur. */
    fun heure(annoncee: Long, serveur: Long): Long = if (kotlin.math.abs(annoncee - serveur) <= HORLOGE_MS) annoncee else serveur

    /** Identifiant de la fleur née d'un tour : le même sur les deux téléphones, propre à ces deux personnes. */
    fun idFleur(tete: String, a: String, b: String): String = empreinte("luzelle/fleur/v1|$tete|${minOf(a, b)}|${maxOf(a, b)}")

    /** Empreinte des pétales d'une fleur : un accord ne vaut que pour exactement ces images. */
    fun accordSur(petales: Collection<Rangeable>): String = empreinte("luzelle/accord/v1|" + petales.map { it.id }.sorted().joinToString("|"))

    /**
     * Nom de code d'une personne DANS une fleur : sert à compter ses lucioles et à reconnaître ses commentaires sans
     * donner son identifiant de compte à des inconnus. Différent dans chaque fleur.
     */
    fun alias(uid: String, fleur: String): String = empreinte("luzelle/alias/v1|$fleur|$uid")

    private fun empreinte(s: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).copyOf(16))

    val ID = Regex("^[A-Za-z0-9_-]{22}$")
}
