package com.spiritua.tessera.calls

import com.spiritua.tessera.circles.CircleEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import org.webrtc.EglBase
import org.webrtc.VideoSink

/**
 * Appels de groupe audio et vidéo d'un Cercle : pair à pair en maillage, une connexion chiffrée par paire de personnes
 * ([GroupeSignal.MAX] au plus). Implémentation : [MoteurAppelGroupe]. Protocole : docs/CERCLES.md § 1 ter.
 *
 * L'écran observe [etat], [enCours] et [manques] ; toutes les commandes rendent la main aussitôt.
 */
interface AppelsGroupe {
    enum class Phase {
        REPOS,
        /** Ça sonne ici : [accepter] ou [raccrocher]. */
        SONNE,
        /** J'appelle, personne n'a encore répondu. */
        LANCEMENT,
        /** Je rejoins un appel. */
        CONNEXION,
        ACTIF,
        /** Fini : [Etat.message] dit pourquoi. Retour à REPOS après 2,5 s, ou par [fermer]. */
        TERMINE,
    }

    enum class PhaseParticipant {
        /** Membre appelé qui n'a pas (encore) répondu. */
        SONNE,
        CONNEXION, CONNECTE,
        /** Coupure réseau, reprise automatique. */
        RECONNEXION,
        /** [Participant.erreur] dit pourquoi ; [relancer] pour réessayer. */
        ECHEC,
    }

    enum class Erreur {
        INJOIGNABLE,
        /** « Toujours relayer » choisi et relais indisponible. */
        RELAIS_ABSENT,
        /**
         * Cette personne n'est pas dans mes contacts et le relais manque : la relier montrerait mon adresse IP.
         * Demander l'accord, puis [accepterConnexionDirecte].
         */
        ACCORD_REQUIS,
        REFUS_SECURITE,
    }

    data class Participant(
        val uid: String,
        /** « @pseudo » vérifié. */
        val nom: String,
        val contact: Boolean,
        val phase: PhaseParticipant,
        val parle: Boolean = false,
        /** Niveau sonore, de 0 à 1. */
        val niveau: Float = 0f,
        val cameraAllumee: Boolean = false,
        val microCoupe: Boolean = false,
        /** 4 emojis à comparer de vive voix, propres à cette paire (vides avant la connexion). */
        val verification: List<CallSignal.SasEmoji> = emptyList(),
        /** La connexion passe par un relais ; null tant qu'on ne sait pas. */
        val relaye: Boolean? = null,
        val erreur: Erreur? = null,
        /** Image de profil : code « animal-tenue » ; null = son initiale. */
        val animal: String? = null,
    )

    data class Etat(
        val phase: Phase = Phase.REPOS,
        val cid: String = "",
        val nomCercle: String = "",
        val appelId: String = "",
        /** Appelant (sonnerie). */
        val lancePar: String = "",
        val video: Boolean = false,
        /** Tous les autres, sans moi. */
        val participants: List<Participant> = emptyList(),
        /** SystemClock.elapsedRealtime() de la première connexion (0 avant). */
        val actifDepuis: Long = 0L,
        val microCoupe: Boolean = false,
        val cameraAllumee: Boolean = false,
        val cameraAvant: Boolean = true,
        val hautParleur: Boolean = false,
        val jeParle: Boolean = false,
        val monNiveau: Float = 0f,
        /** « Toujours relayer » appliqué à cet appel. */
        val relaisSeulement: Boolean = false,
        /** Fin ou erreur, dans la langue de l'appli. */
        val message: String? = null,
    ) {
        val occupe: Boolean get() = phase == Phase.SONNE || phase == Phase.LANCEMENT || phase == Phase.CONNEXION || phase == Phase.ACTIF
        /** Personne qui parle le plus fort, à mettre en avant. */
        val orateur: String? get() = participants.filter { it.parle }.maxByOrNull { it.niveau }?.uid
    }

    /** Appel d'un Cercle que je peux rejoindre. */
    data class EnCours(val cid: String, val appelId: String, val participants: List<String>, val video: Boolean, val complet: Boolean)

    data class Manque(val cid: String, val nomCercle: String, val par: String, val nom: String, val at: Long, val video: Boolean)

    val etat: StateFlow<Etat>
    val enCours: StateFlow<List<EnCours>>
    val manques: StateFlow<List<Manque>>
    val eglContext: EglBase.Context?

    /** Appelle le Cercle, ou rejoint l'appel qui y est déjà en cours. RECORD_AUDIO (et CAMERA si [video]) déjà accordées. */
    fun lancer(cid: String, video: Boolean)
    /** Rejoint l'appel en cours ; ne fait sonner personne. */
    fun rejoindre(cid: String, camera: Boolean)
    /** Décroche. */
    fun accepter(camera: Boolean)
    /** Refuse la sonnerie, ou quitte l'appel. */
    fun raccrocher()
    fun fermer()
    fun oublierManques()
    fun basculerMicro()
    fun basculerCamera()
    fun retournerCamera()
    fun basculerHautParleur()
    /** Réessaie une personne en échec (null : toutes). */
    fun relancer(uid: String? = null)
    /** Accord explicite, pour cet appel seulement : relier en direct des personnes hors de mes contacts. Sans effet sur « toujours relayer ». */
    fun accepterConnexionDirecte()
    fun imageLocale(sink: VideoSink?)
    fun imageDistante(uid: String, sink: VideoSink?)
}

/** Ce que le moteur attend des Cercles. */
interface CanalGroupe {
    val enLigne: Boolean
    /** Dépose un document scellé pour les membres signés ; renvoie son identifiant. */
    suspend fun envoyer(cid: String, signal: GroupeWire, liens: Map<String, LienWire>): Result<String>
    /** Heure serveur d'un de mes dépôts, si le serveur l'a déjà renvoyée. */
    fun heureServeur(cid: String, mid: String): Long?
    /** Voir [LogiqueAppelGroupe.autorises]. */
    fun autorises(cid: String): Set<String>?
    /** Émet à chaque changement possible de composition ou de clé. */
    val compositions: Flow<Any>
    fun nom(cid: String, uid: String): String
    fun nomCercle(cid: String): String
    /** Image de profil d'un membre ([AppelsGroupe.Participant.animal]). */
    fun animal(cid: String, uid: String): String?
    fun contact(uid: String): Boolean
    fun bloque(uid: String): Boolean
    /** Écoute le Cercle jusqu'à annulation, même appli verrouillée. */
    suspend fun ecouter(cid: String)
}

class CanalCercle(private val cercles: () -> CircleEngine) : CanalGroupe {
    private val c get() = cercles()
    override val enLigne: Boolean get() = c.available
    override suspend fun envoyer(cid: String, signal: GroupeWire, liens: Map<String, LienWire>) = c.envoyerAppel(cid, signal, liens)
    override fun heureServeur(cid: String, mid: String) = c.heureServeur(cid, mid)
    override fun autorises(cid: String) = c.autorisesAppel(cid)
    override val compositions: Flow<Any> get() = c.compositionsAppel().distinctUntilChanged()
    override fun nom(cid: String, uid: String) = c.nomAppel(cid, uid)
    override fun nomCercle(cid: String) = c.store.circle(cid)?.name.orEmpty()
    override fun animal(cid: String, uid: String) = c.animalAppel(cid, uid)
    override fun contact(uid: String) = c.contactAppel(uid)
    override fun bloque(uid: String) = c.bloqueAppel(uid)
    override suspend fun ecouter(cid: String) = c.ecouterAppel(cid)
}
