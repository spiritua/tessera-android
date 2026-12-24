package com.spiritua.tessera.essai

import android.app.Activity
import android.os.Bundle
import android.util.Log
import com.spiritua.tessera.calls.CallEngine
import com.spiritua.tessera.calls.CallEngine.Phase
import com.spiritua.tessera.calls.CanalAppel
import com.spiritua.tessera.calls.WebRtcCallEngine
import com.spiritua.tessera.messaging.SealedContent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Deux moteurs d'appel de l'appli, reliés l'un à l'autre : de vrais appels, dans l'APK réduit par R8. */
class EssaiAppels : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var a: WebRtcCallEngine? = null
    private var b: WebRtcCallEngine? = null
    @Volatile private var panne = false

    private fun canal(moi: String, autre: () -> CallEngine?) = object : CanalAppel {
        override val enLigne = true
        override suspend fun envoyer(uid: String, signal: SealedContent): Result<Unit> {
            if (panne) return Result.failure(java.io.IOException("panne simulée"))
            scope.launch { delay(150); autre()?.onSignal(moi, signal, System.currentTimeMillis()) }
            return Result.success(Unit)
        }
        override fun nom(uid: String) = "@$uid"
        override suspend fun ecouter() = awaitCancellation()
    }
    private fun dire(s: String) { Log.i("APPELS", s) }
    private suspend fun CallEngine.attendre(p: Phase, ms: Long = 25_000): Boolean {
        val ok = withTimeoutOrNull(ms) { state.first { it.phase == p } } != null
        if (!ok) dire("ECHEC attendu $p, vu ${state.value.phase} ${state.value.message}")
        return ok
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        scope.launch {
            delay(1500)
            val x = WebRtcCallEngine(this@EssaiAppels, canal("alice") { b }, { "alice" }); a = x
            val y = WebRtcCallEngine(this@EssaiAppels, canal("bob") { a }, { "bob" }); b = y
            var tout = true
            for (video in listOf(false, true, true)) {
                dire("appel video=$video")
                x.startCall("bob", "@bob", video)
                dire("offre partie : ${x.state.value.phase} ${x.state.value.message}")
                var ok = y.attendre(Phase.RINGING)
                if (ok) { dire("ca sonne"); delay(1500); y.accept(false); ok = x.attendre(Phase.ACTIVE) && y.attendre(Phase.ACTIVE) }
                if (ok) {
                    delay(5000)
                    val sx = x.state.value; val sy = y.state.value
                    ok = sx.phase == Phase.ACTIVE && sy.phase == Phase.ACTIVE && sx.verification.size == 4 && sx.verification == sy.verification
                    if (video) ok = ok && sx.cameraOn && sy.remoteCameraOn
                    dire("en cours ${sx.phase}/${sy.phase} mots=${sx.verification == sy.verification} camera=${sx.cameraOn}/${sy.remoteCameraOn}")
                    x.toggleMute(); x.toggleSpeaker(); if (video) x.switchCamera() else x.toggleCamera(); delay(1500)
                    y.hangUp()
                    ok = ok && x.attendre(Phase.ENDED, 5000)
                }
                x.attendre(Phase.IDLE); y.attendre(Phase.IDLE)
                dire("resultat video=$video ok=$ok"); tout = tout && ok
            }
            // Appel refusé
            x.startCall("bob", "@bob", false); var r = y.attendre(Phase.RINGING); y.reject(); r = r && x.attendre(Phase.ENDED); x.attendre(Phase.IDLE)
            dire("refus ok=$r"); tout = tout && r
            // Échec immédiat, puis raccrochage aussitôt : l'appli doit rester ouverte
            panne = true
            repeat(3) { x.startCall("bob", "@bob", true); x.attendre(Phase.ENDED); x.dismiss(); delay(200) }
            panne = false
            for (ms in listOf(5L, 30L, 80L, 200L, 600L, 1500L, 2900L)) {
                val j = launch { x.startCall("bob", "@bob", ms % 20 == 0L) }; delay(ms); x.hangUp(); j.join(); dire("raccroche apres $ms ms : ${x.state.value.phase}")
                delay(300); x.dismiss(); if (y.state.value.phase != Phase.IDLE) y.attendre(Phase.IDLE, 60_000)
            }
            // Raccrocher pendant que l'autre décroche
            for (ms in listOf(20L, 300L, 1500L)) {
                x.startCall("bob", "@bob", true); if (y.attendre(Phase.RINGING)) { y.accept(false); delay(ms); y.hangUp() }
                x.attendre(Phase.IDLE); y.attendre(Phase.IDLE); dire("decroche puis raccroche $ms ms")
            }
            // Après tout cela, un appel normal passe encore
            x.startCall("bob", "@bob", false); r = y.attendre(Phase.RINGING); y.accept(false); r = r && x.attendre(Phase.ACTIVE); x.hangUp(); x.attendre(Phase.IDLE)
            dire("appel final ok=$r"); tout = tout && r
            delay(12_000) // Android ferme l'appli jusqu'à 10 s après un service mal démarré
            dire("FIN tout=$tout")
        }
    }
}
