package com.spiritua.tessera.messaging

/**
 * Version des fonctions que ce téléphone sait afficher, annoncée DANS chaque contenu scellé ([SealedContent.ver]) : le
 * serveur ne la voit pas, une ancienne version l'ignore. Elle sert seulement à avertir l'expéditeur, jamais à bloquer.
 */
object Fonctions {
    /** À augmenter avec chaque contenu qu'une version déjà publiée ignorerait en silence. 0 : rien d'annoncé. */
    const val VERSION = 2

    /** Modification d'un texte, à deux ou dans un Cercle. */
    const val MODIFICATION = 1
    /** Photos, vidéos, vocaux, fichiers et sondages dans un Cercle. */
    const val CONTENUS_CERCLE = 1
    /** Anneaux, pétales et fleurs (docs/FLEURS.md). */
    const val FLEURS = 2

    /** Valeur reçue, bornée. */
    fun lue(c: SealedContent): Int = c.ver.coerceIn(0, 1_000)
}
