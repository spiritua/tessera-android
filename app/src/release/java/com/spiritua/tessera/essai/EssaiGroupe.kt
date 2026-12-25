package com.spiritua.tessera.essai

import android.app.Activity
import android.os.Bundle
import android.os.Process
import android.util.Log
import com.spiritua.tessera.calls.AppelsGroupe.Erreur
import com.spiritua.tessera.calls.AppelsGroupe.Phase
import com.spiritua.tessera.calls.AppelsGroupe.PhaseParticipant
import com.spiritua.tessera.calls.CallEngine
import com.spiritua.tessera.calls.CanalAppel
import com.spiritua.tessera.calls.CanalGroupe
import com.spiritua.tessera.calls.GroupeWire
import com.spiritua.tessera.calls.LienWire
import com.spiritua.tessera.calls.MoteurAppelGroupe
import com.spiritua.tessera.calls.WebRtcCallEngine
import com.spiritua.tessera.messaging.SealedContent
import com.spiritua.tessera.transport.Ids
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.webrtc.VideoSink
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** Plusieurs moteurs de groupe de l'appli dans l'APK réduit par R8, reliés par un faux serveur : de vraies connexions WebRTC. */
class EssaiGroupe : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val cid = "C".repeat(22)
    private val membres = MutableStateFlow(emptySet<String>())
    private val tels = ConcurrentHashMap<String, MoteurAppelGroupe>()
    private val heures = ConcurrentHashMap<String, Long>()
    private val verrou = Mutex()
    private val depots = AtomicInteger()
    private val inconnus = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var plusGros = 0
    @Volatile private var dernierAt = 0L

    private fun canal(moi: String) = object : CanalGroupe {
        override val enLigne = true
        override suspend fun envoyer(cid: String, signal: GroupeWire, liens: Map<String, LienWire>): Result<String> = verrou.withLock {
            delay(80)
            if (moi !in membres.value) return Result.failure(IllegalStateException("exclu"))
            val mid = Ids.random()
            val at = maxOf(System.currentTimeMillis(), dernierAt + 1).also { dernierAt = it }
            heures[mid] = at
            depots.incrementAndGet()
            liens.values.forEach { plusGros = maxOf(plusGros, it.z.length) }
            scope.launch {
                delay(120)
                for (u in membres.value) if (u != moi) tels[u]?.recevoir(cid, moi, signal.copy(l = liens[u]), at)
            }
            Result.success(mid)
        }
        override fun heureServeur(cid: String, mid: String) = heures[mid]
        override fun autorises(cid: String) = membres.value.let { if (moi in it) it - moi else null }
        override val compositions: Flow<Any> = membres
        override fun nom(cid: String, uid: String) = "@$uid"
        override fun nomCercle(cid: String) = "Essai"
        override fun animal(cid: String, uid: String): String? = null
        override fun contact(uid: String) = uid !in inconnus && moi !in inconnus
        override fun bloque(uid: String) = false
        override suspend fun ecouter(cid: String) = awaitCancellation()
    }

    private companion object { @Volatile var dejaLance = false }
    private fun dire(s: String) { Log.i("APPELS", s) }
    private var tout = true
    private fun noter(quoi: String, ok: Boolean) { dire("resultat $quoi ok=$ok"); tout = tout && ok }

    private suspend fun jusque(quoi: String, ms: Long = 40_000, f: () -> Boolean): Boolean {
        val ok = withTimeoutOrNull(ms) { while (!f()) delay(50); true } == true
        if (!ok) {
            dire("ECHEC $quoi")
            for ((th, pile) in Thread.getAllStackTraces()) if (th.name == "luzelle-appel-groupe" && pile.isNotEmpty() && pile.none { it.methodName == "take" })
                dire("  FIL " + pile.take(14).joinToString(" < ") { it.className.substringAfterLast('.') + "." + it.methodName + ":" + it.lineNumber })
            for ((u, t) in tels.toSortedMap()) t.etat.value.let { e -> dire("  $u ${e.phase} ${e.message} ${e.participants.map { it.uid + ":" + it.phase + ":" + it.erreur }}") }
        }
        return ok
    }
    private fun complet(vararg q: String) = q.all { u ->
        val e = tels.getValue(u).etat.value
        e.phase == Phase.ACTIF && e.participants.filter { it.phase == PhaseParticipant.CONNECTE }.map { it.uid }.toSet() == q.toSet() - u
    }
    private suspend fun repos() { tels.values.forEach { it.raccrocher() }; jusque("retour au repos") { tels.values.all { it.etat.value.phase == Phase.REPOS } }; delay(700) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (dejaLance) return
        dejaLance = true
        scope.launch {
            delay(1500)
            val u = (1..8).map { "u$it" }
            for (x in u) tels[x] = MoteurAppelGroupe(this@EssaiGroupe, canal(x), { x }).also { it.ecransPrets = true }
            fun t(i: Int) = tels.getValue("u$i")
            val cinq = arrayOf("u1", "u2", "u3", "u4")
            membres.value = cinq.toSet()

            // Deux téléphones, image filmée par le premier
            membres.value = setOf("u1", "u2")
            t(1).lancer(cid, true); jusque("s2") { t(2).etat.value.phase == Phase.SONNE }; t(2).accepter(false); jusque("a 2") { complet("u1", "u2") }
            val i2 = AtomicInteger(); val l2 = AtomicInteger(); var t2 = ""
            t(1).imageLocale(VideoSink { l2.incrementAndGet() }); t(2).imageDistante("u1", VideoSink { f -> i2.incrementAndGet(); t2 = "${f.rotatedWidth}x${f.rotatedHeight}" })
            repeat(4) { delay(4000); dire("a deux : filmees=${l2.get()} recues=${i2.get()} $t2"); t(1).diag(::dire); t(2).diag(::dire) }
            noter("video a deux", i2.get() > 0); t(1).imageLocale(null); t(2).imageDistante("u1", null)
            repos(); membres.value = cinq.toSet()

            for (x in cinq) launch { val z = System.currentTimeMillis(); var avant = ""; while (System.currentTimeMillis() - z < 40_000) { val e = tels.getValue(x).etat.value; val m = "${e.phase} " + e.participants.joinToString { it.uid + ":" + it.phase }; if (m != avant) { avant = m; dire("  +${System.currentTimeMillis() - z} $x $m") }; delay(50) } }
            // Quatre personnes, vidéo
            val debut = System.currentTimeMillis()
            t(1).lancer(cid, true)
            var ok = jusque("sonnerie") { (2..4).all { t(it).etat.value.phase == Phase.SONNE } }
            (2..4).forEach { t(it).accepter(false) }
            ok = jusque("maillage a 4") { complet(*cinq) } && ok
            dire("4 relies en ${System.currentTimeMillis() - debut} ms, depots=${depots.get()}, plus gros SDP compresse=$plusGros caracteres")
            noter("maillage4", ok)
            var emojis = true
            for (a in cinq) for (b in cinq) if (a != b) {
                val x = tels.getValue(a).etat.value.participants.first { it.uid == b }.verification
                val y = tels.getValue(b).etat.value.participants.first { it.uid == a }.verification
                emojis = emojis && x.size == 4 && x == y
            }
            noter("empreintes identiques des deux cotes", emojis)
            val images = AtomicInteger(); val locales = AtomicInteger(); var taille = ""
            t(1).imageLocale(VideoSink { locales.incrementAndGet() })
            t(2).imageDistante("u1", VideoSink { f -> images.incrementAndGet(); taille = "${f.rotatedWidth}x${f.rotatedHeight}" })
            repeat(4) { delay(4000); dire("a quatre : filmees=${locales.get()} recues=${images.get()}"); for (x in 1..4) t(x).diag(::dire) }
            t(1).imageLocale(null); dire("images filmees=${locales.get()} recues=${images.get()} taille=$taille camera=${t(1).etat.value.cameraAllumee}")
            noter("video recue", images.get() > 0 && images.get() >= locales.get() / 2 && t(2).etat.value.participants.first { it.uid == "u1" }.cameraAllumee)
            t(2).imageDistante("u1", null)
            dire("relaye=${t(2).etat.value.participants.map { it.relaye }} niveaux u2=${t(2).etat.value.participants.map { it.niveau }} moi u1=${t(1).etat.value.monNiveau}")
            t(3).basculerMicro(); t(3).basculerCamera(); t(1).retournerCamera(); t(1).basculerHautParleur()
            noter("micro et camera vus", jusque("micro") { t(1).etat.value.participants.first { it.uid == "u3" }.let { it.microCoupe && it.cameraAllumee } })

            // Exclusion pendant l'appel
            membres.value = setOf("u1", "u2", "u3")
            noter("exclusion", jusque("exclusion", 3_000) { t(4).etat.value.phase == Phase.TERMINE && complet("u1", "u2", "u3") })
            // Départs
            t(1).raccrocher()
            noter("depart", jusque("depart", 5_000) { complet("u2", "u3") })
            t(2).raccrocher()
            noter("fin seul", jusque("fin seul", 5_000) { t(3).etat.value.phase == Phase.TERMINE })
            repos()

            // Deux appels en même temps
            membres.value = cinq.toSet()
            t(2).lancer(cid, false); t(3).lancer(cid, false)
            ok = jusque("fusion") { complet("u2", "u3") }
            delay(1000); t(1).accepter(false)
            noter("appels croises", ok && jusque("fusion + 1") { complet("u1", "u2", "u3") })
            // Rejoindre en cours de route
            t(4).raccrocher(); jusque("refus") { t(4).etat.value.phase == Phase.REPOS }
            t(4).rejoindre(cid, false)
            noter("rejoindre", jusque("rejoindre") { complet(*cinq) })
            repos()

            // Hors contacts, sans relais : accord demandé
            inconnus += "u4"; membres.value = setOf("u1", "u4")
            t(1).lancer(cid, false); jusque("sonnerie") { t(4).etat.value.phase == Phase.SONNE }; t(4).accepter(false)
            ok = jusque("accord requis") { t(4).etat.value.participants.any { it.erreur == Erreur.ACCORD_REQUIS } }
            t(1).accepterConnexionDirecte("u4"); t(4).accepterConnexionDirecte("u1")
            noter("accord direct", ok && jusque("apres accord") { complet("u1", "u4") })
            repos(); inconnus.clear()

            // Toujours relayer, sans relais : refus, rien n'est parti
            val avant = depots.get()
            t(1).relayOnly = { true }; t(1).lancer(cid, false)
            noter("toujours relayer", jusque("refus relais") { t(1).etat.value.phase == Phase.TERMINE } && depots.get() == avant)
            t(1).relayOnly = { false }; repos()

            // Raccrochages à tous les moments
            membres.value = setOf("u1", "u2", "u3")
            for (ms in listOf(0L, 20L, 90L, 250L, 700L, 1500L, 2500L)) {
                t(1).lancer(cid, ms % 20 == 0L); launch { delay(ms / 2 + 300); t(2).accepter(true); t(3).accepter(false) }
                delay(ms); t(1).raccrocher(); delay(600); repos()
            }
            t(1).lancer(cid, false); jusque("s") { t(2).etat.value.phase == Phase.SONNE }
            for (ms in listOf(100L, 1300L, 1800L)) { t(2).accepter(true); delay(ms); t(2).raccrocher(); jusque("r") { t(2).etat.value.phase == Phase.REPOS }; if (t(1).etat.value.occupe) t(2).rejoindre(cid, true); delay(900); t(2).raccrocher(); jusque("r") { t(2).etat.value.phase == Phase.REPOS } }
            repos()
            noter("raccrochages", true)

            // Huit personnes
            membres.value = u.toSet()
            val cpu = Process.getElapsedCpuTime(); val h = System.currentTimeMillis(); val d0 = depots.get()
            t(1).lancer(cid, false); jusque("sonnerie a 8") { (2..8).all { t(it).etat.value.phase == Phase.SONNE } }
            (2..8).forEach { t(it).accepter(false) }
            ok = jusque("maillage a 8", 120_000) { complet(*u.toTypedArray()) }
            dire("8 relies en ${System.currentTimeMillis() - h} ms, depots=${depots.get() - d0}, cpu=${Process.getElapsedCpuTime() - cpu} ms (8 telephones dans un seul)")
            delay(8000)
            dire("tenue 8 s sans coupure=${complet(*u.toTypedArray())}"); noter("huit", ok && jusque("tenue a 8", 60_000) { complet(*u.toTypedArray()) })
            repos()

            // Appel à deux ensuite : inchangé
            var a: WebRtcCallEngine? = null; var b: WebRtcCallEngine? = null
            fun c2(moi: String, autre: () -> CallEngine?) = object : CanalAppel {
                override val enLigne = true
                override suspend fun envoyer(uid: String, signal: SealedContent): Result<Unit> { scope.launch { delay(150); autre()?.onSignal(moi, signal, System.currentTimeMillis()) }; return Result.success(Unit) }
                override fun nom(uid: String) = "@$uid"
                override suspend fun ecouter() = awaitCancellation()
            }
            a = WebRtcCallEngine(this@EssaiGroupe, c2("alice") { b }, { "alice" }); b = WebRtcCallEngine(this@EssaiGroupe, c2("bob") { a }, { "bob" })
            suspend fun CallEngine.att(p: CallEngine.Phase) = withTimeoutOrNull(25_000) { state.first { it.phase == p } } != null
            a!!.startCall("bob", "@bob", false)
            ok = b!!.att(CallEngine.Phase.RINGING); b!!.accept(false)
            ok = a!!.att(CallEngine.Phase.ACTIVE) && b!!.att(CallEngine.Phase.ACTIVE) && ok
            a!!.hangUp(); noter("appel a deux", ok && b!!.att(CallEngine.Phase.IDLE))
            b!!.occupeAilleurs = { true }
            a!!.startCall("bob", "@bob", false)
            noter("occupe par un groupe", a!!.att(CallEngine.Phase.ENDED) && b!!.state.value.phase == CallEngine.Phase.IDLE && b!!.missed.value.size == 1)
            delay(12_000)
            dire("FIN tout=$tout")
        }
    }
}
