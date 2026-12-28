package com.spiritua.tessera.intrusion

import android.app.Application
import com.spiritua.tessera.crypto.CryptoEngine
import com.spiritua.tessera.data.Contact
import com.spiritua.tessera.devices.DeviceList
import com.spiritua.tessera.devices.DeviceManager
import com.spiritua.tessera.devices.DeviceRole
import com.spiritua.tessera.devices.DeviceStore
import com.spiritua.tessera.devices.DeviceTransport
import com.spiritua.tessera.devices.NoDeviceTransport
import com.spiritua.tessera.devices.RemoteList
import com.spiritua.tessera.devices.SyncContact
import com.spiritua.tessera.devices.SyncPayload
import com.spiritua.tessera.domain.ReadMode
import com.spiritua.tessera.messaging.ContactQr
import com.spiritua.tessera.messaging.MessageService
import com.spiritua.tessera.messaging.SealedContent
import com.spiritua.tessera.puzzle.BitmapLoader
import com.spiritua.tessera.transport.Ids
import com.spiritua.tessera.transport.InboxItem
import com.spiritua.tessera.transport.Schema
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Attaques qui réussissaient avant la version 0.3.2 (docs/ATTAQUES.md, « Intrusion du 28 décembre 2026 »). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class ContactMalveillantTest {
    private val s = Serveur()
    private val bob = Tel(s, "bob0000001", "bob")
    private val lea = Tel(s, "lea0000001", "lea")
    private val eve = Tel(s, "eve0000001", "eve")

    private class Listes(val s: Serveur) : DeviceTransport by NoDeviceTransport() {
        override val available = true
        override suspend fun fetchList(uid: String) = Result.success(s.listes[uid])
    }

    private fun tablette(): Tel {
        val t = Tel(s, bob.uid, "bob", publier = false, dev = 2)
        t.ami(lea, true)
        val ds = DeviceStore(t.f("d")).also { it.accountIdentity = b64.encodeToString(bob.c.mine); it.setRole(DeviceRole.LINKED, 2) }
        val l = DeviceList.encode(bob.uid, 1, 1, mapOf(2 to t.c.mine))
        s.listes[bob.uid] = RemoteList(l, bob.c.sign(DeviceList.signedMessage(l)), 1)
        t.svc.devices = DeviceManager(t.c, t.net, Listes(s), ds, t.vault, t.compte, t.bk) {}
        return t
    }

    /** Une synchronisation signée par [moteur], qui se dit le téléphone principal de Bob. */
    private suspend fun synchro(moteur: Moteur, t: Tel, contact: SyncContact) {
        moteur.startSession(bob.uid, CryptoEngine.PublicBundle(1, 1, t.c.mine, 1, ByteArray(33), ByteArray(64), 1, ByteArray(1568), ByteArray(64)))
        val texte = Json.encodeToString(SyncPayload.serializer(), SyncPayload("bob", b64.encodeToString(ByteArray(32)), listOf(contact)))
        val id = Ids.random()
        val env = MessageService(moteur, t.net, { bob.uid }, { 1 }).seal(bob.uid, sc(SealedContent.SYNC, texte), t.c.mine)
        s.boite("${bob.uid}/d2")[id] = InboxItem(id, env, System.currentTimeMillis(), "s")
        t.relever()
    }

    @Test fun fauxTelephonePrincipalRefuseParLaTablette() = runBlocking {
        val t = tablette()
        val voleur = Moteur()
        s.cles[bob.uid] = voleur.mine // mot de passe volé : il publie SA clé
        synchro(voleur, t, SyncContact(eve.uid, "lea", b64.encodeToString(eve.c.mine), b64.encodeToString(ByteArray(32)), verified = true))
        assertEquals(listOf(lea.uid), t.vault.contacts.value.map { it.uid })
    }

    @Test fun vraiTelephonePrincipalAccepteParLaTablette() = runBlocking {
        val t = tablette()
        synchro(bob.c, t, SyncContact(eve.uid, "eve", b64.encodeToString(eve.c.mine)))
        assertNotNull(t.vault.contact(eve.uid))
    }

    @Test fun demandesPiegeesNeBouchentPlusLaListe() = runBlocking {
        val faux = MessageService(eve.c, eve.net, { "compteInexistant" }, { 1 })
        eve.c.startSession(bob.uid, bob.c.publicBundle())
        repeat(50) {
            val id = "-".repeat(20) + "%02d".format(it)
            s.dem(bob.uid)[id] = InboxItem(id, faux.seal(bob.uid, sc("req"), bob.c.mine, Schema.REQUEST_SIZES), System.currentTimeMillis(), "s")
        }
        bob.demandes()
        assertEquals(0, s.dem(bob.uid).size)
        lea.m.requestByHandle("bob").getOrThrow()
        bob.demandes()
        assertNotNull(bob.vault.contact(lea.uid))
    }

    @Test fun pseudoMensongerDansUnQrRefuse() = runBlocking {
        assertTrue(bob.m.addFromQr(ContactQr.format(eve.uid, "lea", eve.c.mine, 0, ContactQr.newToken())).isFailure)
        assertNull(bob.vault.contact(eve.uid))
    }

    @Test fun cleRemplaceeApresUnQrDonneLAlerte() = runBlocking {
        bob.m.addFromQr(ContactQr.format(lea.uid, "lea", lea.c.mine, 0, ContactQr.newToken())).getOrThrow()
        val milieu = Tel(s, lea.uid, "lea") // remplace la clé publiée de Léa
        milieu.m.requestByHandle("bob").getOrThrow()
        bob.demandes()
        val c = bob.vault.contact(lea.uid)!!
        assertEquals(b64.encodeToString(lea.c.mine), c.ik)
        assertTrue(c.keyChanged)
        assertFalse(bob.m.sendText(lea.uid, "secret", ReadMode.MURMURE).isSuccess)
    }

    @Test fun reponsesAutomatiquesPlafonnees() = runBlocking {
        bob.ami(eve); eve.ami(bob)
        repeat(20) {
            if (!eve.c.hasSession(bob.uid)) eve.c.startSession(bob.uid, bob.c.publicBundle())
            val demande = sc("req").copy(handle = "eve", accessKey = b64.encodeToString(ByteArray(32)))
            eve.net.sendContactRequest(bob.uid, eve.svc.seal(bob.uid, demande, bob.c.mine, Schema.REQUEST_SIZES))
            bob.demandes()
        }
        assertEquals(Contact.ACTIVE, bob.vault.contact(eve.uid)!!.status)
        assertEquals(1, s.envois[bob.uid] ?: 0)
    }

    @Test fun texteDemesureCoupe() = runBlocking {
        bob.ami(eve)
        eve.brut(bob, sc("text", "a".repeat(60_000)))
        bob.relever()
        assertEquals(com.spiritua.tessera.security.InputRules.MESSAGE_MAX, bob.texte(eve).single().length)
    }

    @Test fun imageRecueJpegSeulementEtRaisonnable() {
        fun jpeg(l: Int, h: Int) = byteArrayOf(-1, 0xD8.toByte(), -1, 0xE0.toByte(), 0, 4, 0, 0, -1, 0xC0.toByte(), 0, 17, 8, (h shr 8).toByte(), h.toByte(), (l shr 8).toByte(), l.toByte(), 3, 0, 0)
        assertEquals(1280 to 720, BitmapLoader.dimensionsJpeg(jpeg(1280, 720)))
        assertTrue(BitmapLoader.recevable(jpeg(1280, 720)))
        assertFalse(BitmapLoader.recevable(jpeg(65_000, 65_000)))
        assertFalse(BitmapLoader.recevable("RIFF....WEBPVP8L".toByteArray()))
        assertFalse(BitmapLoader.recevable(ByteArray(0)))
        assertFalse(BitmapLoader.recevable(byteArrayOf(-1, 0xD8.toByte(), -1, 0xE0.toByte(), 0, 0, 0, 0, 0, 0, 0, 0)))
    }
}
