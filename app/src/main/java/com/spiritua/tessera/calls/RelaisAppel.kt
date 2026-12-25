package com.spiritua.tessera.calls

import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Serveur ICE indépendant de WebRTC (testable sur la JVM). [toString] ne montre jamais les identifiants. */
class ServeurIce(val urls: List<String>, val username: String = "", val credential: String = "") {
    override fun toString() = "ServeurIce($urls)"
}

/** Serveurs d'un appel. [relaisSeulement] : aucun candidat direct, l'adresse IP n'est pas transmise au correspondant. */
class PlanIce(val serveurs: List<ServeurIce>, val relaisSeulement: Boolean, val avecRelais: Boolean)

/**
 * Relais TURN des appels : identifiants temporaires délivrés par la fonction serveur relaisAppel (functions/src/relais.js),
 * gardés en mémoire seulement, jusqu'à [MARGE_MS] avant leur expiration : un appel qui commence a donc au moins cette
 * durée devant lui. À l'expiration, le relais ferme aussi les connexions établies (docs/SECURITE.md § 12.4).
 * Rien ici ne dépend du fournisseur : il se change, s'allume ou s'éteint côté serveur.
 *
 * [obtenir] n'échoue jamais et n'attend jamais plus que demandé : sans réponse, liste vide et l'appel se fait avec STUN.
 * La demande continue alors en arrière-plan, l'appel suivant en profite.
 */
class RelaisAppel(
    /** Réponse brute de la fonction : { iceServers: [{ urls, username, credential }], ttl }. */
    private val demander: suspend () -> Any?,
    /** Relais fixé à la compilation (secrets TS_TURN_*), utilisé à défaut. */
    private val fixe: List<ServeurIce> = emptyList(),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val horloge: () -> Long = { SystemClock.elapsedRealtime() },
) {
    internal class Reponse(val serveurs: List<ServeurIce>, val ttlMs: Long)

    private val verrou = Any()
    private var serveurs: List<ServeurIce> = emptyList()
    private var valablesJusqua = 0L
    private var pasAvant: Long? = null
    private var enCours: Job? = null

    private val _disponible = MutableStateFlow(fixe.isNotEmpty())
    /** Un relais est-il utilisable, au dernier état connu ? */
    val disponible: StateFlow<Boolean> = _disponible.asStateFlow()

    /** Serveurs TURN utilisables maintenant, en attendant au plus [attenteMs] ; vide si le relais manque. */
    suspend fun obtenir(attenteMs: Long = ATTENTE_MS): List<ServeurIce> {
        enMemoire()?.let { return it }
        lancer()?.let { demande -> withTimeoutOrNull(attenteMs) { demande.join() } }
        return enMemoire() ?: fixe
    }

    /** Compte effacé : plus aucun identifiant en mémoire. */
    fun oublier() = synchronized(verrou) {
        enCours?.cancel()
        enCours = null
        serveurs = emptyList()
        pasAvant = null
        _disponible.value = fixe.isNotEmpty()
    }

    private fun enMemoire(): List<ServeurIce>? = synchronized(verrou) {
        if (serveurs.isNotEmpty() && horloge() >= valablesJusqua) serveurs = emptyList()
        _disponible.value = serveurs.isNotEmpty() || fixe.isNotEmpty()
        serveurs.ifEmpty { null }
    }

    /** Une seule demande à la fois ; après un échec, courte pause (réseau coupé, quota atteint, fonction absente). */
    private fun lancer(): Job? = synchronized(verrou) {
        enCours?.takeIf { it.isActive }?.let { return it }
        pasAvant?.let { if (horloge() < it) return null }
        scope.launch {
            val debut = horloge()
            val r = try {
                withTimeoutOrNull(DEMANDE_MS) { lire(demander()) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            synchronized(verrou) {
                if (!isActive) return@synchronized
                if (r == null) {
                    pasAvant = horloge() + PAUSE_ECHEC_MS
                } else {
                    pasAvant = null
                    serveurs = r.serveurs
                    valablesJusqua = debut + r.ttlMs - minOf(MARGE_MS, r.ttlMs / 4 * 3)
                    _disponible.value = true
                }
            }
        }.also { enCours = it }
    }

    companion object {
        /** Attente avant un appel ordinaire (démarrage à froid de la fonction compris, en général). */
        const val ATTENTE_MS = 4_000L
        /** « Toujours relayer » : sans relais l'appel est refusé, on laisse donc plus de temps. */
        const val ATTENTE_RELAIS_SEUL_MS = 10_000L
        /** Le serveur donne au moins 1 h 35 : tout appel commence avec 1 h 30 au moins. */
        const val MARGE_MS = 90 * 60_000L
        const val PAUSE_ECHEC_MS = 10_000L
        private const val DEMANDE_MS = 15_000L
        private val PORT_53 = Regex(":53(\\?|$)")

        /** URL de relais utile : TURN seulement, jamais le port 53 (souvent bloqué, il ne fait que retarder l'appel). */
        fun urlUtile(url: String): Boolean =
            (url.startsWith("turn:") || url.startsWith("turns:")) && !PORT_53.containsMatchIn(url)

        /** Lit la réponse de la fonction ; null si elle est inutilisable. */
        internal fun lire(data: Any?): Reponse? {
            val m = data as? Map<*, *> ?: return null
            val ttl = (m["ttl"] as? Number)?.toLong()?.takeIf { it in 60..172_800 } ?: return null
            val serveurs = (m["iceServers"] as? List<*>).orEmpty().mapNotNull { s ->
                val o = s as? Map<*, *> ?: return@mapNotNull null
                val urls = (o["urls"] as? List<*>).orEmpty().filterIsInstance<String>().filter(::urlUtile)
                val nom = o["username"] as? String
                val passe = o["credential"] as? String
                if (urls.isEmpty() || nom.isNullOrEmpty() || passe.isNullOrEmpty()) null else ServeurIce(urls, nom, passe)
            }
            return if (serveurs.isEmpty()) null else Reponse(serveurs, ttl * 1000)
        }

        /**
         * Serveurs à utiliser pour un appel. null : l'utilisateur veut « toujours relayer » et le relais manque ;
         * l'appel doit être refusé avec un message, jamais fait en direct. Avec « toujours relayer », les STUN sont
         * retirés aussi : ils ne serviraient qu'à découvrir l'adresse qu'on veut cacher.
         */
        fun plan(relais: List<ServeurIce>, relaisSeulement: Boolean): PlanIce? = when {
            relaisSeulement && relais.isEmpty() -> null
            relaisSeulement -> PlanIce(relais, relaisSeulement = true, avecRelais = true)
            else -> PlanIce(listOf(ServeurIce(CallConfig.STUN_URLS)) + relais, relaisSeulement = false, avecRelais = relais.isNotEmpty())
        }

        /** Dernier contrôle avant envoi : le SDP propose au moins un candidat, et tous passent par le relais. */
        fun relayeSeulement(sdp: String): Boolean {
            val candidats = sdp.lineSequence().filter { it.startsWith("a=candidate:") }.toList()
            return candidats.isNotEmpty() && candidats.all { " typ relay" in it }
        }
    }
}
