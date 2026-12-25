package com.spiritua.tessera.sauvegarde

import com.spiritua.tessera.data.Contact
import com.spiritua.tessera.security.InputRules
import com.spiritua.tessera.transport.Schema
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.Base64

/**
 * Ce que la sauvegarde contient, et rien d'autre : jamais de message, de clé privée, d'état de session
 * Signal, de clé d'accès de boîte (la mienne ou celle d'un contact), de part de coffre ni de code.
 */
@Serializable
data class ContenuSauvegarde(
    val f: Int = FORMAT,
    val creeLe: Long = 0L,
    val pseudo: String = "",
    /** Mon image de profil (code « animal-tenue »). */
    val animal: String = "",
    val reglages: ReglagesSauves = ReglagesSauves(),
    val contacts: List<ContactSauve> = emptyList(),
    val cercles: List<CercleSauve> = emptyList(),
) {
    fun octets(): ByteArray = json.encodeToString(serializer(), this).toByteArray()

    /** Écarte ce qui n'a pas la forme attendue (défense en profondeur : le contenu est déjà authentifié). */
    private fun assaini() = copy(
        animal = animal.takeIf { ANIMAL.matches(it) }.orEmpty(),
        contacts = contacts.filter { it.valide() }.distinctBy { it.uid }
            .map { c -> c.copy(animal = c.animal?.takeIf { ANIMAL.matches(it) }) },
        cercles = cercles.filter { ID.matches(it.id) }.distinctBy { it.id }
            .map { it.copy(nom = InputRules.singleLine(it.nom, InputRules.CIRCLE_NAME_MAX)) },
    )

    companion object {
        const val FORMAT = 1
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
        internal val ANIMAL = Regex("[a-z]{2,20}-[a-z]{2,12}")
        internal val UID = Regex("[A-Za-z0-9]{6,128}")
        private val ID = Regex("[A-Za-z0-9_-]{22,40}")

        fun lire(octets: ByteArray): ContenuSauvegarde {
            val c = try {
                json.decodeFromString(serializer(), octets.toString(Charsets.UTF_8))
            } catch (e: IllegalArgumentException) {
                throw SauvegardeException(SauvegardeException.Raison.ALTEREE, e)
            }
            if (c.f > FORMAT) throw SauvegardeException(SauvegardeException.Raison.FORMAT)
            return c.assaini()
        }
    }
}

/** Réglages sans lien avec un appareil. Exclus : code, biométrie, effacement sur codes faux, mode simple, Guetteur. */
@Serializable
data class ReglagesSauves(val abrege: Boolean = true, val lu: Boolean = false, val cercle: Boolean = false, val relais: Boolean = false) {
    /**
     * Réglages à appliquer sur un téléphone qui a déjà les siens ([ici]) : le plus protecteur des deux l'emporte. Une
     * sauvegarde ancienne ne peut ni montrer l'adresse IP (relais), ni montrer « lu », ni découvrir les photos entières.
     */
    fun sansAffaiblir(ici: ReglagesSauves) = copy(lu = lu && ici.lu, cercle = cercle || ici.cercle, relais = relais || ici.relais)
}

@Serializable
data class ContactSauve(
    val uid: String,
    val pseudo: String,
    /** Clé d'identité épinglée (base64, 33 octets). */
    val ik: String,
    val verifie: Boolean = false,
    val cleChangee: Boolean = false,
    val bloque: Boolean = false,
    val sourdine: Boolean = false,
    val ajoute: Long = 0L,
    val animal: String? = null,
) {
    fun valide(): Boolean = ContenuSauvegarde.UID.matches(uid) && Schema.HANDLE_REGEX.matches(pseudo) &&
        runCatching { Base64.getDecoder().decode(ik).size }.getOrNull() == Schema.IDENTITY_KEY_SIZE
}

/** Cercle dont j'étais membre, pour savoir à qui demander une nouvelle invitation. */
@Serializable
data class CercleSauve(val id: String, val nom: String, val responsable: String, val pseudoResponsable: String = "", val membres: Int = 0)

/** Fusion des contacts restaurés avec ceux déjà présents (sans Android : testée sur la JVM). */
object FusionSauvegarde {
    class Resultat(
        val aEcrire: List<Contact>,
        /** Contacts recréés : leur clé doit aussi être épinglée côté Signal. */
        val nouveaux: List<Contact>,
        /** uid déjà présents ici avec une AUTRE clé que celle de la sauvegarde. */
        val clesDifferentes: List<String>,
    )

    fun aSauver(contacts: List<Contact>): List<ContactSauve> = contacts
        .filter { it.status != Contact.RECEIVED || it.blocked }
        .sortedBy { it.uid }
        .map { ContactSauve(it.uid, it.handle, it.ik, it.verified, it.keyChanged, it.blocked, it.muted, it.addedAt, it.animal) }

    fun fusionner(locaux: List<Contact>, sauves: List<ContactSauve>): Resultat {
        val ici = locaux.associateBy { it.uid }
        val nouveaux = ArrayList<Contact>()
        val changes = ArrayList<Contact>()
        val differentes = ArrayList<String>()
        for (s in sauves) {
            val c = ici[s.uid]
            if (c == null) {
                nouveaux += Contact(
                    uid = s.uid, handle = s.pseudo, ik = s.ik,
                    // Sans sa clé d'accès, on ne peut pas encore lui écrire : une demande doit repartir.
                    status = if (s.bloque) Contact.ACTIVE else Contact.SENT,
                    verified = s.verifie && !s.cleChangee, keyChanged = s.cleChangee, muted = s.sourdine, blocked = s.bloque,
                    addedAt = s.ajoute, animal = s.animal,
                    restauration = if (s.bloque) Contact.PAS_RESTAURE else Contact.A_RENOUER,
                )
                continue
            }
            // Déjà là : ce que ce téléphone sait est plus récent et garde la priorité.
            val memeCle = c.ik == s.ik
            if (!memeCle) differentes += s.uid
            val fusion = c.copy(
                verified = c.verified || (memeCle && s.verifie && !s.cleChangee && !c.keyChanged),
                // Un bloqué a pu redemander avant la restauration ; un lien accepté depuis est un choix récent.
                blocked = c.blocked || (s.bloque && c.status == Contact.RECEIVED),
                animal = c.animal ?: s.animal,
            )
            if (fusion != c) changes += fusion
        }
        return Resultat(changes + nouveaux, nouveaux, differentes)
    }
}
