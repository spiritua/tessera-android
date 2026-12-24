@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.spiritua.tessera.sauvegarde

import com.spiritua.tessera.sauvegarde.SauvegardeException.Raison
import com.spiritua.tessera.security.EncryptedFileStore
import com.spiritua.tessera.security.HardwareCipher
import com.spiritua.tessera.security.VaultKeys
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

/** Mises à jour automatiques, proposition et renvoi par tranches, en temps virtuel. */
class SuiviSauvegardeTest {
    private class Puce : HardwareCipher {
        private val k = ByteArray(32) { 9 }
        override fun encrypt(plain: ByteArray, aad: ByteArray) = VaultKeys.seal(k, plain, aad)
        override fun decrypt(blob: ByteArray, aad: ByteArray) = VaultKeys.open(k, blob, aad)
    }

    private class Serveur : SauvegardeTransport {
        var doc: SauvegardeDistante? = null
        var ecritures = 0
        var lectures = 0
        var panne = false
        override suspend fun lire(): SauvegardeDistante? { lectures++; if (panne) throw IOException("réseau"); return doc }
        override suspend fun ecrire(version: Long, enveloppe: ByteArray) {
            if (panne) throw IOException("réseau")
            check(version == (doc?.version ?: 0L) + 1)
            ecritures++
            doc = SauvegardeDistante(version, enveloppe, 1_000L * version)
        }
        override suspend fun effacer(version: Long) { doc = SauvegardeDistante(version, null, 0L) }
    }

    private class Source : SauvegardeSource {
        val animal = MutableStateFlow("lion-hiver")
        /** Demandes à renvoyer, 20 par passage au plus ; [bloque] : quota épuisé. */
        var restants = 0
        var bloque = false
        val passages = ArrayList<Int>()
        override suspend fun interdit(): Raison? = null
        override fun lire() = ContenuSauvegarde(pseudo = "alice", animal = animal.value)
        override suspend fun appliquer(c: ContenuSauvegarde) = BilanRestauration(0, 0)
        override suspend fun renouer(): BilanLiens {
            val n = if (bloque) 0 else minOf(20, restants)
            restants -= n
            passages += n
            return BilanLiens(n, 0, restants)
        }
    }

    private class Banc(scope: TestScope) {
        val serveur = Serveur()
        val source = Source()
        val alertes = ArrayList<Raison>()
        private val store = EncryptedFileStore(File(Files.createTempDirectory("suivi").toFile(), "s.bin"), "tessera/sauvegarde", hw = Puce())
        private val debut = 1_000_000_000L
        val service = SauvegardeService(store, serveur, source, { "alice000001" }, { debut + scope.currentTime })
        val suivi = SuiviSauvegarde(service, store, { "alice000001" }, { alertes += it }, { debut + scope.currentTime })
        suspend fun creer() = service.nouvelleCle().let { service.creer(it, it.texte()).getOrThrow() }
    }

    @Test fun changementsRegroupesEtEspaces() = runTest {
        val b = Banc(this)
        b.creer()
        val suivi = launch { b.suivi.suivre(b.source.animal) }
        advanceTimeBy(60_000)
        val lectures = b.serveur.lectures
        assertEquals("rien n'a changé : aucun envoi", 1, b.serveur.ecritures)
        for (a in listOf("lion-paris", "panda-paris", "ours-fete")) { b.source.animal.value = a; advanceTimeBy(5_000) }
        advanceTimeBy(60_000)
        assertEquals("pas avant l'espacement", 1, b.serveur.ecritures)
        assertEquals(lectures, b.serveur.lectures)
        advanceTimeBy(SuiviSauvegarde.ESPACEMENT_MS)
        assertEquals("un seul envoi pour trois changements", 2, b.serveur.ecritures)
        assertNull(b.suivi.etat.value.probleme)
        assertEquals(2L, b.suivi.etat.value.sauvegarde.version)
        suivi.cancel()
    }

    @Test fun reseauCoupeNouvelEssaiSansAlerte() = runTest {
        val b = Banc(this)
        b.creer()
        val suivi = launch { b.suivi.suivre(b.source.animal) }
        advanceTimeBy(60_000)
        b.serveur.panne = true
        b.source.animal.value = "panda-paris"
        advanceTimeBy(SuiviSauvegarde.ESPACEMENT_MS + 31_000)
        assertTrue(b.suivi.etat.value.enAttente)
        assertFalse(b.suivi.etat.value.aVerifier)
        b.serveur.panne = false
        advanceTimeBy(6 * 60_000L)
        assertEquals(2, b.serveur.ecritures)
        assertNull(b.suivi.etat.value.probleme)
        assertTrue(b.alertes.isEmpty())
        suivi.cancel()
    }

    @Test fun conflitSignaleUneSeuleFois() = runTest {
        val b = Banc(this)
        b.creer()
        b.suivi.relire()
        // Un autre téléphone a écrit la version 2.
        b.serveur.doc = SauvegardeDistante(2, b.serveur.doc!!.enveloppe, 0L)
        b.source.animal.value = "panda-paris"
        repeat(2) { assertTrue(b.suivi.mettreAJour().isFailure) }
        assertEquals(Raison.CONFLIT, b.suivi.etat.value.probleme)
        assertTrue(b.suivi.etat.value.aVerifier)
        assertEquals(listOf(Raison.CONFLIT), b.alertes)
        assertEquals(1, b.serveur.ecritures)
    }

    @Test fun inactiveAucunAcces() = runTest {
        val b = Banc(this)
        val suivi = launch { b.suivi.suivre(b.source.animal) }
        advanceTimeBy(60_000)
        b.source.animal.value = "panda-paris"
        advanceTimeBy(60 * 60_000L)
        assertEquals(0, b.serveur.lectures)
        suivi.cancel()
    }

    @Test fun propositionUneSeuleFois() = runTest {
        val b = Banc(this)
        b.serveur.doc = SauvegardeDistante(3, ByteArray(10), 77L)
        assertEquals(77L, b.suivi.aProposer())
        assertEquals("sans réponse, on repropose", 77L, b.suivi.aProposer())
        b.suivi.proposee()
        assertNull(b.suivi.aProposer())
    }

    @Test fun compteSansSauvegardeRienAProposer() = runTest {
        val b = Banc(this)
        assertNull(b.suivi.aProposer())
        val lectures = b.serveur.lectures
        assertNull(b.suivi.aProposer())
        assertEquals("une seule vérification", lectures, b.serveur.lectures)
    }

    /** Téléphone vidé puis reconnecté au même compte : la sauvegarde du serveur ne doit pas devenir vide. */
    @Test fun telephoneVideNEcritPlus() = runTest {
        val b = Banc(this)
        b.creer()
        b.service.oublier()
        b.suivi.relire(null)
        b.source.animal.value = ""
        assertEquals(Raison.INACTIVE, (b.suivi.mettreAJour().exceptionOrNull() as SauvegardeException).raison)
        assertEquals(1, b.serveur.ecritures)
        assertFalse(b.suivi.etat.value.sauvegarde.active)
    }

    @Test fun demandesParTranchesPuisReprise() = runTest {
        val b = Banc(this)
        b.source.restants = 45
        val premier = launch { b.suivi.renouerTout() }
        advanceTimeBy(60_000)
        assertEquals(listOf(20), b.source.passages)
        premier.cancel() // appli fermée
        val suite = launch { b.suivi.renouerTout() }
        advanceTimeBy(SuiviSauvegarde.TRANCHE_MS + 1_000)
        assertEquals(listOf(20, 20, 5), b.source.passages)
        assertTrue("terminé", suite.isCompleted)
    }

    @Test fun quotaEpuiseSArreteSansBoucler() = runTest {
        val b = Banc(this)
        b.source.restants = 5
        b.source.bloque = true
        b.suivi.renouerTout()
        assertEquals(3, b.source.passages.size)
    }
}
