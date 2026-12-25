package com.spiritua.tessera.sauvegarde

import com.spiritua.tessera.sauvegarde.SauvegardeException.Raison
import com.spiritua.tessera.security.EncryptedFileStore
import com.spiritua.tessera.ui.auth.SetupFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.Base64

/** Document privé du serveur ; [enveloppe] null = sauvegarde supprimée (seul son numéro de version reste). */
class SauvegardeDistante(val version: Long, val enveloppe: ByteArray?, val date: Long)

/** Stockage distant (Firebase : transport/firebase/FirebaseSauvegarde.kt). Lève une exception en cas d'échec. */
interface SauvegardeTransport {
    suspend fun lire(): SauvegardeDistante?
    /** [version] = version actuelle du serveur + 1 (1 si aucun document) : sinon refus des règles. */
    suspend fun ecrire(version: Long, enveloppe: ByteArray)
    /** Efface le contenu et garde le numéro : une ancienne copie ne peut pas être remise en place. */
    suspend fun effacer(version: Long)
}

/** Ce que la sauvegarde lit et écrit dans l'appli ([SourceLuzelle]) ; injecté pour les tests JVM. */
interface SauvegardeSource {
    /** Raison pour laquelle CE téléphone ne peut pas toucher à la sauvegarde, ou null. */
    suspend fun interdit(): Raison?
    fun lire(): ContenuSauvegarde
    suspend fun appliquer(c: ContenuSauvegarde): BilanRestauration
    suspend fun renouer(): BilanLiens
}

data class ApercuSauvegarde(val version: Long, val creeLe: Long, val pseudo: String, val contacts: Int, val cercles: Int)

data class BilanRestauration(
    /** Contacts recréés ; [bloques] d'entre eux sont bloqués. */
    val contacts: Int,
    val bloques: Int,
    /** uid déjà présents avec une autre clé que celle sauvegardée : numéro de sécurité à comparer. */
    val clesDifferentes: List<String> = emptyList(),
    val cerclesARejoindre: List<CercleSauve> = emptyList(),
)

/** Demandes reparties, contacts dont la clé a changé (à confirmer), contacts encore à relancer (quota, réseau). */
data class BilanLiens(val demandes: Int, val clesChangees: Int, val restants: Int)

data class EtatSauvegarde(val active: Boolean, val version: Long = 0L, val date: Long = 0L, val cerclesARejoindre: List<CercleSauve> = emptyList())

/**
 * Sauvegarde chiffrée des contacts (docs/SECURITE.md § 21) : interface pour les écrans.
 *
 *  1. [nouvelleCle] : l'écran l'affiche ; rien n'est encore envoyé ni enregistré ;
 *  2. [creer] avec la clé retapée par l'utilisateur ;
 *  3. [mettreAJour] quand on veut : sans changement, aucun accès réseau ;
 *  4. sur un nouveau téléphone (compte connecté, devenu principal) : [verifierCle], [restaurer], [renouer].
 *
 * Tout échec est un Result en erreur portant une [SauvegardeException]. Coffre local ouvert exigé.
 */
class SauvegardeService(
    private val store: EncryptedFileStore,
    private val transport: SauvegardeTransport,
    private val source: SauvegardeSource,
    private val uid: () -> String,
    private val horloge: () -> Long = { System.currentTimeMillis() },
) {
    /** État local : clés DÉRIVÉES (jamais la clé de récupération) et dernière version connue. */
    @Serializable
    private data class Local(
        val uid: String,
        val contenu: String,
        val temoin: String,
        val v: Long,
        val date: Long = 0L,
        /** Empreinte du dernier contenu envoyé ; null = à renvoyer. */
        val empreinte: String? = null,
        /** Écriture commencée sans réponse connue : version et empreinte de l'enveloppe. */
        val attenteV: Long = 0L,
        val attenteH: String? = null,
        val cercles: List<CercleSauve> = emptyList(),
    )

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val verrou = Mutex()

    fun etat(): EtatSauvegarde = local()?.let { EtatSauvegarde(true, it.v, it.date, it.cercles) } ?: EtatSauvegarde(false)

    /** Ce qui serait sauvegardé maintenant (sert à repérer les changements). */
    fun contenu(): ContenuSauvegarde = source.lire()

    fun nouvelleCle(): CleRecuperation = CleRecuperation.nouvelle()

    /** Une sauvegarde existe-t-elle sur le serveur ? Sa date (heure du serveur), ou null. */
    suspend fun presente(): Result<Long?> = operation { distante()?.takeIf { it.enveloppe != null }?.date }

    /**
     * Première sauvegarde, avec la clé affichée [cle] et ce que l'utilisateur a retapé ([confirmation]).
     * Sauvegarde déjà présente : [Raison.DEJA_PRESENTE], sauf [remplacer] (l'ancienne clé ne sert alors plus).
     */
    suspend fun creer(cle: CleRecuperation, confirmation: String, remplacer: Boolean = false): Result<Unit> = operation {
        val saisie = decoder(confirmation)
        if (!saisie.memeQue(cle)) refus(Raison.CONFIRMATION)
        val d = distante()
        if (d?.enveloppe != null && !remplacer) refus(Raison.DEJA_PRESENTE)
        val cles = EnveloppeSauvegarde.deriver(saisie, uid())
        val base = Local(uid(), b64(cles.contenu), b64(cles.temoin), 0L, cercles = local()?.cercles.orEmpty())
        // Pas de note d'attente : tant que l'envoi n'a pas réussi, l'état précédent reste valable.
        ecrire(base, (d?.version ?: 0L) + 1, attente = false)
    }

    /** La clé retapée ouvre-t-elle la sauvegarde du serveur ? Rien n'est modifié. */
    suspend fun verifierCle(saisie: String): Result<ApercuSauvegarde> = operation {
        val (_, d, c) = ouvrir(saisie)
        ApercuSauvegarde(d.version, c.creeLe, c.pseudo, c.contacts.size, c.cercles.size)
    }

    /** Envoie une nouvelle version si le contenu a changé ; faux si elle était déjà à jour. */
    suspend fun mettreAJour(): Result<Boolean> = operation(controle = false) {
        val l = local() ?: refus(Raison.INACTIVE)
        if (l.attenteV == 0L && l.empreinte == empreinte(composer(l))) return@operation false
        controler()
        val d = distante()
        val env = d?.enveloppe ?: refus(Raison.ABSENTE)
        // Notre dernier envoi avait abouti sans que la réponse nous parvienne.
        val connue = if (l.attenteV == d.version && l.attenteH == EnveloppeSauvegarde.empreinte(env)) d.version else l.v
        if (d.version < connue) refus(Raison.ANCIENNE)
        if (d.version > connue) refus(Raison.CONFLIT)
        ecrire(l.copy(v = connue), connue + 1, attente = true)
        true
    }

    /**
     * Restaure sur ce téléphone et y reprend les mises à jour. Les liens ne sont pas rétablis tout de suite :
     * appeler ensuite [renouer]. Peut être relancée sans dommage.
     */
    suspend fun restaurer(saisie: String): Result<BilanRestauration> = operation {
        val (cles, d, c) = ouvrir(saisie)
        val bilan = source.appliquer(c)
        val actifs = source.lire().cercles.map { it.id }.toSet()
        val cercles = c.cercles.filterNot { it.id in actifs }
        noter(Local(uid(), b64(cles.contenu), b64(cles.temoin), d.version, d.date, cercles = cercles))
        bilan.copy(cerclesARejoindre = cercles)
    }

    /**
     * Redemande le lien aux contacts restaurés (3 unités de quota chacun, la moitié du quota au plus) : à rappeler tant
     * que [BilanLiens.restants] n'est pas nul. Chaque contact voit l'alerte « clé changée ».
     */
    suspend fun renouer(): Result<BilanLiens> = operation { source.renouer() }

    /** Retire un Cercle de la liste « à rejoindre ». */
    suspend fun oublierCercle(id: String): Result<Unit> = operation(controle = false) {
        local()?.let { l -> noter(l.copy(cercles = l.cercles.filterNot { it.id == id })) }
    }

    /** Efface la sauvegarde du serveur et arrête les mises à jour. Ne demande pas la clé. */
    suspend fun supprimer(): Result<Unit> = operation {
        val d = distante()
        if (d?.enveloppe != null) reseau { transport.effacer(d.version + 1) }
        store.remove(ETAT)
    }

    /** Ce téléphone est vidé : oublie l'état local, sans toucher au serveur. */
    suspend fun oublier() = verrou.withLock { store.remove(ETAT) }

    // ------------------------------------------------------------------ Interne

    private fun refus(r: Raison): Nothing = throw SauvegardeException(r)

    private fun b64(o: ByteArray): String = Base64.getEncoder().encodeToString(o)

    private fun local(): Local? = store.getString(ETAT)
        ?.let { runCatching { json.decodeFromString(Local.serializer(), it) }.getOrNull() }
        ?.takeIf { it.uid == uid() }

    private fun noter(l: Local) = store.putString(ETAT, json.encodeToString(Local.serializer(), l))

    private fun decoder(saisie: String): CleRecuperation = when (val r = CleRecuperation.lire(saisie)) {
        is CleRecuperation.Lecture.Valide -> r.cle
        is CleRecuperation.Lecture.Longueur -> refus(Raison.CLE_LONGUEUR)
        is CleRecuperation.Lecture.Caractere -> refus(Raison.CLE_CARACTERE)
        CleRecuperation.Lecture.Somme -> refus(Raison.CLE_SOMME)
    }

    private suspend fun controler() { reseau { source.interdit() }?.let { refus(it) } }

    private suspend fun distante(): SauvegardeDistante? = reseau { transport.lire() }

    private suspend fun ouvrir(saisie: String): Triple<EnveloppeSauvegarde.Cles, SauvegardeDistante, ContenuSauvegarde> {
        val cle = decoder(saisie)
        val d = distante()
        val env = d?.enveloppe ?: refus(Raison.ABSENTE)
        val cles = EnveloppeSauvegarde.deriver(cle, uid())
        val clair = EnveloppeSauvegarde.ouvrir(cles, uid(), d.version, local()?.v ?: 0L, env)
        try {
            return Triple(cles, d, ContenuSauvegarde.lire(clair))
        } finally {
            clair.fill(0)
        }
    }

    /** Contenu actuel, plus les Cercles restaurés que l'on n'a pas encore rejoints. */
    private fun composer(l: Local): ContenuSauvegarde {
        val c = source.lire()
        return c.copy(cercles = (c.cercles + l.cercles).distinctBy { it.id }.sortedBy { it.id })
    }

    private fun empreinte(c: ContenuSauvegarde) = EnveloppeSauvegarde.empreinte(c.copy(creeLe = 0L).octets())

    private suspend fun ecrire(base: Local, version: Long, attente: Boolean) {
        val contenu = composer(base).copy(creeLe = horloge())
        val clair = contenu.octets()
        val cles = Base64.getDecoder().let { EnveloppeSauvegarde.Cles(it.decode(base.contenu), it.decode(base.temoin)) }
        val env = try {
            EnveloppeSauvegarde.sceller(cles, base.uid, version, clair)
        } finally {
            clair.fill(0)
        }
        if (attente) noter(base.copy(attenteV = version, attenteH = EnveloppeSauvegarde.empreinte(env)))
        try {
            reseau { transport.ecrire(version, env) }
        } catch (e: SauvegardeException) {
            // Réponse perdue ? Le serveur a peut-être bien enregistré cette enveloppe.
            val d = runCatching { distante() }.getOrNull()
            if (d?.version != version || d.enveloppe?.contentEquals(env) != true) throw e
        }
        val rejoints = source.lire().cercles.map { it.id }.toSet()
        noter(
            base.copy(
                v = version, date = contenu.creeLe, empreinte = empreinte(contenu), attenteV = 0L, attenteH = null,
                cercles = base.cercles.filterNot { it.id in rejoints },
            ),
        )
    }

    private suspend fun <T> reseau(bloc: suspend () -> T): T = try {
        withTimeout(DELAI_MS) { bloc() }
    } catch (e: SauvegardeException) {
        throw e
    } catch (e: Exception) {
        if (e is CancellationException && e !is TimeoutCancellationException) throw e
        throw SauvegardeException(
            when (SetupFailure.classify(e)) {
                SetupFailure.Kind.TIMEOUT, SetupFailure.Kind.NETWORK -> Raison.RESEAU
                SetupFailure.Kind.QUOTA -> Raison.QUOTA
                SetupFailure.Kind.CONFIG -> Raison.REFUS
                else -> Raison.INCONNUE
            },
            e,
        )
    }

    /** Une opération à la fois, menée à son terme même si l'écran se ferme (chaque étape réseau est bornée). */
    private suspend fun <T> operation(controle: Boolean = true, bloc: suspend () -> T): Result<T> = withContext(NonCancellable) {
        verrou.withLock {
            runCatching {
                if (controle) controler()
                bloc()
            }.recoverCatching { throw it as? SauvegardeException ?: SauvegardeException(Raison.INCONNUE, it) }
        }
    }

    private companion object {
        const val ETAT = "etat"
        const val DELAI_MS = 30_000L
    }
}
