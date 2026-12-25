package com.spiritua.tessera.essai

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.spiritua.tessera.calls.AppelsGroupe.Erreur
import com.spiritua.tessera.calls.AppelsGroupe.Phase
import com.spiritua.tessera.calls.AppelsGroupe.PhaseParticipant
import com.spiritua.tessera.calls.CanalGroupe
import com.spiritua.tessera.calls.GroupeWire
import com.spiritua.tessera.calls.LienWire
import com.spiritua.tessera.calls.MoteurAppelGroupe
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.transport.Ids
import com.spiritua.tessera.ui.screens.AppelGroupeHote
import com.spiritua.tessera.ui.screens.MoiAppel
import com.spiritua.tessera.ui.theme.TesseraTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/** Le vrai écran d'appel de groupe, avec de vrais moteurs WebRTC : celui de u1 est affiché, les autres répondent. */
class EssaiEcran : ComponentActivity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val cid = "C".repeat(22)
    private val noms = mapOf("u1" to "Vous", "u2" to "Hugo", "u3" to "Léa", "u4" to "Théo", "u5" to "Nadia")
    private val animaux = mapOf("u2" to "tigre-sport", "u3" to "chat-paris", "u4" to "ours-soiree", "u5" to "panda-dodo")
    private val membres = MutableStateFlow(noms.keys)
    private val tels = ConcurrentHashMap<String, MoteurAppelGroupe>()
    private val heures = ConcurrentHashMap<String, Long>()
    private val verrou = Mutex()
    @Volatile private var inconnus = emptySet<String>()
    @Volatile private var dernierAt = 0L
    private var demande by mutableStateOf<String?>(null)

    private fun canal(moi: String) = object : CanalGroupe {
        override val enLigne = true
        override suspend fun envoyer(cid: String, signal: GroupeWire, liens: Map<String, LienWire>): Result<String> = verrou.withLock {
            delay(80)
            val mid = Ids.random()
            val at = maxOf(System.currentTimeMillis(), dernierAt + 1).also { dernierAt = it }
            heures[mid] = at
            scope.launch { delay(120); for (u in membres.value) if (u != moi) tels[u]?.recevoir(cid, moi, signal.copy(l = liens[u]), at) }
            Result.success(mid)
        }
        override fun heureServeur(cid: String, mid: String) = heures[mid]
        override fun autorises(cid: String): Set<String>? = membres.value - moi
        override val compositions: Flow<Any> = membres
        override fun nom(cid: String, uid: String) = "@" + noms[uid]
        override fun nomCercle(cid: String) = "Les Batignolles"
        override fun animal(cid: String, uid: String) = animaux[uid]
        override fun contact(uid: String) = uid !in inconnus && moi !in inconnus
        override fun bloque(uid: String) = false
        override suspend fun ecouter(cid: String) = awaitCancellation()
    }

    private fun dire(s: String) { Log.i("APPELS", s) }
    private var tout = true
    private fun noter(quoi: String, ok: Boolean) { dire("resultat $quoi ok=$ok"); if (!ok) dire("  etat " + t(1).etat.value.let { "${it.phase} ${it.message} ${it.participants.map { p -> p.uid + ":" + p.phase + ":" + p.erreur }}" }); tout = tout && ok }
    private suspend fun jusque(ms: Long = 100_000, f: () -> Boolean) = withTimeoutOrNull(ms) { while (!f()) delay(50); true } == true
    private suspend fun photo(nom: String) { delay(1_500); dire("PHOTO $nom"); delay(2_500) }
    private fun t(i: Int) = tels.getValue("u$i")
    private fun relies(n: Int) = t(1).etat.value.participants.count { it.phase == PhaseParticipant.CONNECTE } >= n
    private suspend fun repos() { tels.values.forEach { it.raccrocher() }; jusque { tels.values.all { it.etat.value.phase == Phase.REPOS } }; delay(500) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Tr.init(this)
        for (u in noms.keys) tels[u] = MoteurAppelGroupe(this, canal(u), { u }).also { it.ecransPrets = true }
        setContent {
            TesseraTheme {
                AppelGroupeHote(
                    t(1), MoiAppel("u1", "renard-naturel"), demande, { demande = it }, { "Les Batignolles" to noms.size }, { _, u -> "@" + noms[u] }, { _, u -> animaux[u] },
                    relaisSeulement = false,
                )
            }
        }
        val anime = intent.getStringExtra("mode") == "anime"
        scope.launch {
            delay(12_000)
            if (anime) {
                t(1).lancer(cid, false); jusque { t(2).etat.value.phase == Phase.SONNE }; (2..4).forEach { t(it).accepter(false) }
                noter("audio", jusque { relies(3) })
                photo("audio-a"); photo("audio-b"); photo("audio-c")
                repos(); dire("FIN tout=$tout"); return@launch
            }
            // Hors contacts, sans relais : la question d'abord
            inconnus = setOf("u5")
            t(2).lancer(cid, false); jusque { t(1).etat.value.phase == Phase.SONNE }; photo("sonnerie"); dire("TOUCHER Répondre")
            jusque { t(5).etat.value.phase == Phase.SONNE }; t(5).accepter(false)
            // Les autres donnent leur accord dès qu'on le leur demande ; u1, lui, attend le toucher.
            for (i in listOf(2, 5)) launch { while (true) { t(i).etat.value.participants.filter { it.erreur == Erreur.ACCORD_REQUIS }.forEach { t(i).accepterConnexionDirecte(it.uid) }; delay(500) } }
            noter("accord demande", jusque { t(1).etat.value.participants.any { it.uid == "u5" && it.erreur == Erreur.ACCORD_REQUIS } }); photo("accord")
            delay(8_000); noter("rien sans mon accord", t(1).etat.value.participants.none { it.uid == "u5" && it.phase == PhaseParticipant.CONNECTE })
            dire("TOUCHER Accepter pour cet appel")
            noter("apres accord", jusque(70_000) { t(1).etat.value.participants.any { it.uid == "u5" && it.phase == PhaseParticipant.CONNECTE } }); photo("apres-accord")
            tels.values.forEach { it.raccrocher() }; delay(1_000)
            dire("FIN tout=$tout")
        }
    }
}
