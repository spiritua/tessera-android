package com.spiritua.tessera.messaging

import android.app.Application
import com.spiritua.tessera.crypto.MediaCipher
import com.spiritua.tessera.data.ChatMessage
import com.spiritua.tessera.data.Kind
import com.spiritua.tessera.domain.ReadMode
import com.spiritua.tessera.messaging.Banc.Companion.ALICE
import com.spiritua.tessera.messaging.Banc.Companion.BOB
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class FrappeTest {
    private val b = Banc()
    private var heure = 1_000_000_000L

    private inner class FauxSignaux : SignauxFrappe {
        val poses = mutableListOf<Pair<String, ByteArray>>()
        val flux = mutableMapOf<String, MutableSharedFlow<ByteArray>>()
        var panne = false
        var refus = false
        override suspend fun disponible(): Result<Unit> = if (refus) Result.failure(IllegalStateException("règles absentes")) else Result.success(Unit)
        fun canal(e: String) = flux.getOrPut(e) { MutableSharedFlow(replay = 1, extraBufferCapacity = 8) }
        override suspend fun poser(emplacement: String, signal: ByteArray): Result<Unit> {
            if (panne) return Result.failure(IllegalStateException("plafond"))
            poses += emplacement to signal
            canal(emplacement).emit(signal)
            return Result.success(Unit)
        }
        override fun suivre(emplacement: String): Flow<ByteArray> = canal(emplacement)
    }

    private val serveur = FauxSignaux()
    private val fa = Frappe(b.alice.vault, b.alice.account, serveur, horloge = { heure }).also { b.alice.messenger.frappe = it }
    private val fb = Frappe(b.bob.vault, b.bob.account, serveur, horloge = { heure }).also { b.bob.messenger.frappe = it }

    private suspend fun saluer() {
        b.alice.messenger.sendText(BOB, "salut", ReadMode.MURMURE).getOrThrow()
        b.bob.messenger.sendText(ALICE, "salut", ReadMode.MURMURE).getOrThrow()
        b.alice.relever(); b.bob.relever()
    }

    private fun TestScope.ecran(f: Flow<Boolean>): MutableList<Boolean> {
        val vus = mutableListOf<Boolean>()
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { f.collect { vus += it } }
        runCurrent()
        return vus
    }

    @Test fun `eteint au depart, rien ne part et rien n est joint`() = runBlocking {
        assertFalse(b.alice.account.state.value.frappe)
        saluer()
        assertNull(b.alice.vault.contact(BOB)!!.frappeMoi)
        fa.jeTape(BOB)
        assertTrue(serveur.poses.isEmpty())
    }

    @Test fun `regles pas encore publiees, le reglage reste eteint et le dit`() = runBlocking {
        serveur.refus = true
        assertEquals("règles absentes", fa.allumer().exceptionOrNull()?.message)
        assertFalse(fa.actif)
        assertFalse(b.alice.account.state.value.frappe)
        serveur.refus = false
        fa.allumer().getOrThrow()
        assertTrue(fa.actif)
    }

    @Test fun `reciproque, un seul des deux ne suffit pas`() = runBlocking {
        fa.regler(true)
        saluer()
        fa.jeTape(BOB); fb.jeTape(ALICE)
        assertTrue("Alice n'a pas la clé de Bob ; Bob a éteint", serveur.poses.isEmpty())
    }

    @Test fun `visible, puis disparait seul, sans aucun message ni unite de quota`() = runTest {
        fa.regler(true); fb.regler(true)
        saluer()
        val envois = b.envois
        val vus = ecran(fb.ecrit(ALICE))
        fa.jeTape(BOB); runCurrent()
        assertEquals(listOf(false, true), vus)
        advanceTimeBy(Frappe.VISIBLE_MS + 1); runCurrent()
        assertEquals(listOf(false, true, false), vus)
        assertEquals("rien dans la boîte aux lettres : ni réveil, ni quota", envois, b.envois)
    }

    @Test fun `efface des que le message arrive`() = runTest {
        fa.regler(true); fb.regler(true)
        saluer()
        val vus = ecran(fb.ecrit(ALICE))
        fa.jeTape(BOB); runCurrent()
        val t = System.currentTimeMillis()
        b.bob.vault.addMessage(ChatMessage("n".repeat(22), ALICE, false, Kind.TEXT, ReadMode.MURMURE, t, b.bob.vault.newExpiry(t)))
        runCurrent() // sans avancer l'horloge : c'est le message, pas le délai, qui efface le signe
        assertEquals(listOf(false, true, false), vus)
    }

    @Test fun `envoi rare, et silence apres un echec`() = runBlocking {
        fa.regler(true); fb.regler(true)
        saluer()
        repeat(200) { fa.jeTape(BOB); heure += 100 } // 20 s de frappe
        assertEquals(2, serveur.poses.size)
        serveur.panne = true
        heure += Frappe.INTERVALLE_MS
        fa.jeTape(BOB)
        serveur.panne = false
        heure += Frappe.INTERVALLE_MS
        fa.jeTape(BOB)
        assertEquals(2, serveur.poses.size)
        heure += Frappe.PAUSE_MS
        fa.jeTape(BOB)
        assertEquals(3, serveur.poses.size)
    }

    @Test fun `eteindre arrete tout, et le message suivant retire l autorisation`() = runTest {
        fa.regler(true); fb.regler(true)
        saluer()
        val vus = ecran(fb.ecrit(ALICE))
        fb.regler(false); runCurrent()
        fa.jeTape(BOB); runCurrent()
        assertEquals("Bob n'écoute plus", listOf(false), vus)
        b.bob.messenger.sendText(ALICE, "je coupe", ReadMode.MURMURE).getOrThrow()
        b.alice.relever()
        assertNull(b.alice.vault.contact(BOB)!!.frappeLui)
    }

    @Test fun `rejeu, ancien signal et fausse cle ignores`() = runTest {
        fa.regler(true); fb.regler(true)
        saluer()
        fa.jeTape(BOB)
        val (place, signal) = serveur.poses.single()
        val vus = ecran(fb.ecrit(ALICE))
        advanceTimeBy(Frappe.VISIBLE_MS + 1); runCurrent()
        assertEquals(listOf(false, true, false), vus)
        serveur.canal(place).emit(signal); runCurrent()
        val cle = java.util.Base64.getDecoder().decode(b.bob.vault.contact(ALICE)!!.frappeMoi)
        serveur.canal(place).emit(SignalFrappe.sceller(cle, heure - Frappe.FRAIS_MS - 1)); runCurrent()
        serveur.canal(place).emit(SignalFrappe.sceller(cle, heure + Frappe.FRAIS_MS + 1)); runCurrent()
        serveur.canal(place).emit(SignalFrappe.sceller(MediaCipher.newKey(), heure + 1)); runCurrent()
        serveur.canal(place).emit(ByteArray(10)); runCurrent()
        assertEquals(listOf(false, true, false), vus)
    }

    @Test fun `le serveur ne voit ni nom, ni heure, ni taille variable`() {
        val k = MediaCipher.newKey()
        val e = SignalFrappe.emplacement(k)
        assertTrue(Regex("^[A-Za-z0-9_-]{22}$").matches(e))
        assertNotEquals(e, SignalFrappe.emplacement(MediaCipher.newKey()))
        val s = SignalFrappe.sceller(k, 42L)
        assertEquals(SignalFrappe.TAILLE, s.size)
        assertFalse(s.contentEquals(SignalFrappe.sceller(k, 42L)))
        assertEquals(42L, SignalFrappe.ouvrir(k, s))
    }

    @Test fun `la cle n est jamais gardee avec une piece jointe`() = runBlocking {
        fa.regler(true)
        b.alice.messenger.sendMedia(BOB, Kind.FILE, ByteArray(10), null, "x.txt", ReadMode.MURMURE).getOrThrow()
        assertNotNull(b.alice.vault.contact(BOB)!!.frappeMoi)
        b.bob.relever()
        for (t in listOf(b.alice, b.bob)) {
            assertNull(t.service.decodeContent(t.vault.messages.value.single().media!!.open()).fr)
        }
        assertNotNull(b.bob.vault.contact(ALICE)!!.frappeLui)
    }

    @Test fun `bloquer oublie les cles`() = runBlocking {
        fa.regler(true); fb.regler(true)
        saluer()
        b.alice.messenger.block(BOB).getOrThrow()
        assertNull(b.alice.vault.contact(BOB)!!.frappeMoi)
        assertNull(b.alice.vault.contact(BOB)!!.frappeLui)
        fa.jeTape(BOB)
        assertTrue(serveur.poses.isEmpty())
    }

    @Test fun `appareil lie, non pris en charge`() = runBlocking {
        val lie = Frappe(b.alice.vault, b.alice.account, serveur, lie = { true })
        lie.regler(true)
        assertFalse(lie.actif)
    }
}
