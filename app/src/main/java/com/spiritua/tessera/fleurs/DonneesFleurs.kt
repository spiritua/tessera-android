package com.spiritua.tessera.fleurs

import kotlinx.serialization.Serializable

/** Photo ou vidéo d'un pétale : clé et description, jamais le contenu (le chiffré est dans [FichiersFleurs]). */
@Serializable
data class Petale(
    override val id: String,
    /** Alias de l'auteur dans une fleur reçue ; identifiant de compte dans un Anneau à moi. */
    val de: String,
    override val at: Long,
    val texte: String = "",
    val video: Boolean = false,
    val cle: String,
    val nonce: String,
    /** Donnée liée au chiffrement (identifiant tiré au moment de chiffrer). */
    val aad: String,
    val taille: Long = 0L,
    val dureeMs: Long = 0L,
    val largeur: Int = 0,
    val hauteur: Int = 0,
    /** Pièce jointe sur le serveur ; null une fois effacée ou inutile. */
    val blob: String? = null,
    /** Le chiffré est sur ce téléphone, sous ce nom. */
    val fichier: String,
    /** Heure déjà corrigée une fois par l'autre téléphone. */
    val corrige: Boolean = false,
) : ReglesFleurs.Rangeable

/** Ce que deux personnes partagent : leurs pétales en cours, et combien de fleurs sont déjà parties. */
@Serializable
data class Lien(
    val petales: List<Petale> = emptyList(),
    val parties: Int = 0,
    /** Fin du dernier tour rangé : un pétale plus ancien, arrivé après coup, ne rouvre pas un vieil Anneau. */
    val depuis: Long = 0L,
)

@Serializable
data class Personne(val alias: String, val nom: String, val animal: String = "")

@Serializable
data class Commentaire(
    val id: String,
    val parent: String? = null,
    val auteur: String,
    val nom: String,
    val animal: String = "",
    val texte: String,
    val at: Long,
    val efface: Boolean = false,
    /** Écrit pendant que la fleur était privée : reste entre les deux personnes, même si elle devient publique. */
    val prive: Boolean = false,
)

/** Une fleur : la mienne ([lien] = l'autre personne) ou celle qu'un contact m'a montrée ([sources]). */
@Serializable
data class Fleur(
    val id: String,
    val lien: String? = null,
    val sources: List<String> = emptyList(),
    val gens: List<Personne> = emptyList(),
    /** Fleur reçue, ou fleur à moi figée au moment où elle est montrée. Sinon : pétales de l'Anneau. */
    val petales: List<Petale> = emptyList(),
    val numero: Int = 1,
    val eclosion: Long = 0L,
    /** Accords, chacun pour des images précises ([ReglesFleurs.accordSur]) ; null : pas d'accord. */
    val ouiMoi: String? = null,
    val ouiLui: String? = null,
    /** Numéro de ma dernière décision, de la sienne, et de mon dernier retrait : un vieux oui ne revient jamais. */
    val rangMoi: Int = 0,
    val rangLui: Int = 0,
    val retraitMoi: Int = 0,
    val nonLui: Boolean = false,
    val publique: Boolean = false,
    /** À qui JE l'ai montrée, et à qui il reste à la montrer. [petales] y garde ce qui est montré. */
    val audience: List<String> = emptyList(),
    val aMontrer: List<String> = emptyList(),
    val lucioles: List<String> = emptyList(),
    /** Nombre annoncé par la source (fleur reçue). */
    val lucioleAutres: Int = 0,
    val commentaires: List<Commentaire> = emptyList(),
    /** Commentaires que je ne veux plus voir (signalés par moi). */
    val masques: List<String> = emptyList(),
    /** Commentaires que quelqu'un a signalés aux propriétaires de la fleur. */
    val signales: List<String> = emptyList(),
    val vue: Boolean = false,
    /** Changements pas encore racontés à mon audience, depuis cette heure (0 : rien). */
    val aRaconter: Long = 0L,
    val raconteeLe: Long = 0L,
    /** Contacts qui n'ont pas encore reçu le dernier état raconté. */
    val etatPour: List<String> = emptyList(),
) {
    val aMoi: Boolean get() = lien != null
    val fane: Long get() = eclosion + ReglesFleurs.FLEUR_MS
}

/** Pétale choisi, pas encore parti : visible ici tout de suite, annulable quelques secondes. */
@Serializable
data class Depot(val petale: Petale, val cibles: List<Cible>, val creeA: Long) {
    /** [petale] : identifiant du pétale dans l'Anneau de ce contact (différent pour chacun). */
    @Serializable
    data class Cible(val uid: String, val petale: String, val blob: String? = null, /** Heure du premier envoi tenté (0 : pas encore) ; plus annulable ensuite. */ val at: Long = 0L)
}

/** Dernière décision reçue pour une fleur qui n'a pas encore éclos ici. */
@Serializable
data class Avance(val oui: String?, val rang: Int, val le: Long)

/** Petit envoi (accord, luciole, commentaire…) en attente de réseau ; [pasAvant] laisse le temps d'annuler. */
@Serializable
data class Envoi(val id: String, val uid: String, val wire: FleurWire, val creeA: Long, val pasAvant: Long = 0L)

@Serializable
data class EtatFleurs(
    val liens: Map<String, Lien> = emptyMap(),
    val fleurs: Map<String, Fleur> = emptyMap(),
    val depots: List<Depot> = emptyList(),
    val envois: List<Envoi> = emptyList(),
    /** Décisions arrivées avant l'éclosion (horloges légèrement décalées), par fleur. */
    val avances: Map<String, Avance> = emptyMap(),
    /** Budget des mises à jour racontées aux contacts : il se remplit peu à peu. */
    val jetons: Double = ReglesFleurs.JETONS,
    val jetonsLe: Long = 0L,
)

// ------------------------------------------------------------------------------------------------ Entre téléphones

/** Pétale d'une fleur montrée à un contact. */
@Serializable
data class PetaleWire(
    val id: String, val de: String, val at: Long, val texte: String = "", val video: Boolean = false,
    val blob: String, val cle: String, val nonce: String, val aad: String, val taille: Long,
    val dureeMs: Long = 0L, val largeur: Int = 0, val hauteur: Int = 0,
)

/** Charge utile de SealedContent.ext pour le type [FleursMoteur.KIND] ; champs selon [op]. */
@Serializable
data class FleurWire(
    val op: String,
    val fleur: String? = null,
    /** Pétale posé dans notre Anneau. */
    val petale: PetaleWire? = null,
    val numero: Int = 0,
    // Accord : images approuvées, numéro de la décision, dernière décision connue de l'autre
    val sur: String? = null,
    val rang: Int = 0,
    val vu: Int = 0,
    /** Heure retenue pour un pétale reçu, quand elle diffère de celle annoncée. */
    val at: Long = 0L,
    // Fleur montrée
    val gens: List<Personne>? = null,
    val petales: List<PetaleWire>? = null,
    val eclosion: Long = 0L,
    // Lucioles et commentaires
    val oui: Boolean = false,
    val prive: Boolean = false,
    val com: String? = null,
    val parent: String? = null,
    val texte: String? = null,
    /** Entre les deux propriétaires : l'auteur d'une réaction venue d'un contact. */
    val auteur: Personne? = null,
    val lucioles: Int = 0,
    val commentaires: List<Commentaire>? = null,
) {
    companion object {
        const val PETALE = "petale"
        const val HEURE = "heure"
        const val OUI = "oui"
        const val NON = "non"
        const val PRIVE = "prive"
        const val FLEUR = "fleur"
        const val RETIREE = "retiree"
        const val LUCIOLE = "luciole"
        const val COMMENTAIRE = "com"
        const val EFFACER = "effacer"
        const val SIGNALER = "signaler"
        const val ETAT = "etat"
    }
}

// ------------------------------------------------------------------------------------------------ Pour les écrans

data class PetaleVu(val petale: Petale, val deMoi: Boolean, val nom: String, val animal: String, /** Pas encore parti. */ val enAttente: Boolean = false)

/** L'Anneau en cours avec un contact (vide : à commencer). */
data class AnneauVu(
    val uid: String, val nom: String, val animal: String, val numero: Int, val petales: List<PetaleVu>,
    /** Fin des 24 h ; null tant qu'aucun pétale n'est posé. */
    val fin: Long?,
    /** Pétales de l'Anneau précédent, effacé faute de 4 pétales (0 : rien à dire). */
    val efface: Int = 0,
) {
    val commence: Boolean get() = petales.isNotEmpty()
    val manque: Int get() = (ReglesFleurs.MINIMUM - petales.size).coerceAtLeast(0)
}

enum class Accord { AUCUN, ATTENTE_LUI, ATTENTE_MOI, REFUS, PUBLIQUE }

data class CommentaireVu(val c: Commentaire, val deMoi: Boolean, val effacable: Boolean, val signale: Boolean)

data class FilCommentaires(val tete: CommentaireVu, val reponses: List<CommentaireVu>)

data class FleurVue(
    val id: String,
    /** « Léa et toi », « Toi, pour Léa », « Hugo et Inès ». */
    val gens: List<PetalesDe>,
    val aMoi: Boolean,
    /** L'autre personne de ma fleur, ou le contact qui m'a montré celle-ci (pour « Répondre par un pétale »). */
    val contact: String,
    val petales: List<PetaleVu>,
    val numero: Int,
    val fane: Long,
    val accord: Accord,
    /** Toutes les images sont à moi : mon accord suffit. / Aucune n'est à moi : la décision ne m'appartient pas. */
    val seule: Boolean,
    val decide: Boolean,
    val vue: Boolean,
    val lucioles: Int,
    val maLuciole: Boolean,
    val commentaires: List<FilCommentaires>,
) {
    data class PetalesDe(val nom: String, val animal: String, val moi: Boolean, val nombre: Int)

    val publique: Boolean get() = accord == Accord.PUBLIQUE || !aMoi
    val nombreCommentaires: Int get() = commentaires.sumOf { f -> (if (f.tete.c.efface) 0 else 1) + f.reponses.size }
}
