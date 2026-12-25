package com.spiritua.tessera.sauvegarde

import android.app.Application
import com.spiritua.tessera.circles.CircleStore
import com.spiritua.tessera.data.Contact
import com.spiritua.tessera.data.VaultRepository
import com.spiritua.tessera.devices.DeviceManager
import com.spiritua.tessera.devices.DeviceStore
import com.spiritua.tessera.devices.NoDeviceTransport
import com.spiritua.tessera.messaging.Banc
import com.spiritua.tessera.messaging.MessageService
import com.spiritua.tessera.messaging.Messenger
import com.spiritua.tessera.messaging.Quarantine
import com.spiritua.tessera.security.AccountState
import com.spiritua.tessera.security.AccountStore
import com.spiritua.tessera.transport.LocalDemoTransport
import com.spiritua.tessera.transport.Transport
import com.spiritua.tessera.transport.UnitesUtilisees
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Base64

/** Restauration sur les vrais magasins : réglages de confidentialité, et quota laissé aux messages. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class SourceLuzelleTest {
    private val b = Banc()

    /** Serveur qui compte comme les règles : trois unités par demande, 60 par fenêtre. */
    private inner class Serveur : Transport by LocalDemoTransport() {
        var depensees = 0L
        var jour = 0L
        var horsLigne = false
        val demandes = mutableListOf<String>()
        val luPublie = mutableListOf<Boolean>()
        override suspend fun fetchIdentityKey(uid: String): ByteArray? = b.ik(uid)
        override suspend fun unitesUtilisees(): UnitesUtilisees? = if (horsLigne) null else UnitesUtilisees(depensees, jour)
        override suspend fun sendContactRequest(toUid: String, envelope: ByteArray): Result<Unit> = runCatching {
            check(depensees + 3 <= 60) { "quota" }
            depensees += 3; jour += 3
            demandes += toUid
        }
        override suspend fun configureMailbox(accessKeyHash: ByteArray, readVisible: Boolean): Result<Unit> {
            luPublie += readVisible
            return Result.success(Unit)
        }
    }

    private val serveur = Serveur()
    private val compte = AccountStore(b.file("compte")).also { a -> a.update { it.copy(uid = MOI, handle = "alice") } }
    private val coffre = VaultRepository(b.file("coffre"))
    private val boite = b.file("boite").also { it.put(Messenger.ACCESS_KEY, ByteArray(32)) }
    private val crypto = b.Crypto(MOI)
    private val messenger = Messenger(crypto, serveur, MessageService(crypto, serveur, { MOI }), coffre, compte, boite, Quarantine({ null }, {})) { Result.success(Unit) }
    private val source = SourceLuzelle(
        coffre, compte, { CircleStore(b.file("cercles")) }, crypto, serveur,
        DeviceManager(crypto, serveur, NoDeviceTransport(), DeviceStore(b.file("appareils")), coffre, compte, boite) {}, { messenger }, boite,
    )

    private fun regler(lu: Boolean, cercle: Boolean, relais: Boolean) = compte.update { it.copy(readStatusVisible = lu, peekReveal = cercle, relayOnly = relais) }
    private fun etat(): AccountState = compte.state.value
    private suspend fun restaurer(r: ReglagesSauves) = source.appliquer(ContenuSauvegarde(reglages = r))

    @Test fun `une ancienne sauvegarde n eteint aucune protection`() = runBlocking {
        regler(lu = false, cercle = true, relais = true)
        restaurer(ReglagesSauves(abrege = false, lu = true, cercle = false, relais = false))
        assertTrue("adresse IP toujours cachée", etat().relayOnly)
        assertTrue("photo toujours cachée hors du doigt", etat().peekReveal)
        assertFalse("« lu » toujours caché", etat().readStatusVisible)
        assertTrue("rien publié", serveur.luPublie.isEmpty())
        assertFalse("réglage sans enjeu : restauré", etat().shorthandEnabled)
    }

    @Test fun `les protections de la sauvegarde sont remises`() = runBlocking {
        regler(lu = true, cercle = false, relais = false)
        restaurer(ReglagesSauves(lu = false, cercle = true, relais = true))
        assertTrue(etat().relayOnly && etat().peekReveal)
        assertFalse(etat().readStatusVisible)
        assertEquals(listOf(false), serveur.luPublie)
    }

    private fun contacts(n: Int) = (1..n).forEach {
        val uid = "ami%07d".format(it)
        coffre.upsertContact(Contact(uid, "ami$it", Base64.getEncoder().encodeToString(b.ik(uid)), status = Contact.SENT, restauration = Contact.A_RENOUER))
    }

    @Test fun `la moitie du quota reste aux messages`() = runBlocking {
        contacts(25)
        val premier = source.renouer()
        assertEquals(10, premier.demandes)
        assertEquals(15, premier.restants)
        assertEquals("30 unités libres pour écrire", 30L, serveur.depensees)
        // Appli relancée dans la même fenêtre : rien de plus ne part.
        assertEquals(0, source.renouer().demandes)
        serveur.depensees = 0
        assertEquals(10, source.renouer().demandes)
        serveur.depensees = 0
        assertEquals(BilanLiens(5, 0, 0), source.renouer())
        assertEquals("une seule demande chacun", 25, serveur.demandes.toSet().size)
    }

    @Test fun `messages deja envoyes, jour entame, hors ligne`() = runBlocking {
        contacts(5)
        serveur.depensees = 25
        assertEquals("25 + 3, pas 31", 1, source.renouer().demandes)
        serveur.depensees = 0; serveur.jour = 299
        assertEquals(0, source.renouer().demandes)
        serveur.jour = 0; serveur.horsLigne = true
        assertEquals(BilanLiens(0, 0, 4), source.renouer())
    }

    private companion object { const val MOI = "alice00001" }
}
