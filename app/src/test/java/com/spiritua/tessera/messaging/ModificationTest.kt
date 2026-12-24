package com.spiritua.tessera.messaging

import android.app.Application
import com.spiritua.tessera.data.ChatMessage
import com.spiritua.tessera.data.ModifEnAttente
import com.spiritua.tessera.data.VaultRepository
import com.spiritua.tessera.domain.Expiry
import com.spiritua.tessera.domain.LocalExpiry
import com.spiritua.tessera.domain.ModificationRule
import com.spiritua.tessera.domain.ReadMode
import com.spiritua.tessera.messaging.Banc.Companion.ALICE
import com.spiritua.tessera.messaging.Banc.Companion.BOB
import com.spiritua.tessera.moderation.Franking
import com.spiritua.tessera.moderation.ReportService
import com.spiritua.tessera.transport.Ids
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
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class ModificationTest {
    private val b = Banc()
    private val alice = b.alice
    private val bob = b.bob

    private suspend fun envoyer(texte: String = "bonjuor", mode: ReadMode = ReadMode.MURMURE): ChatMessage {
        alice.messenger.sendText(BOB, texte, mode).getOrThrow()
        return alice.vault.messages.value.last()
    }
    private fun chezBob(m: ChatMessage) = bob.vault.message(m.serverId!!)
    private fun edit(m: ChatMessage, texte: String, rev: Int) =
        SealedContent(Ids.random(), SealedContent.EDIT, text = texte, sentAt = 0L, re = m.serverId, rev = rev)

    @Test fun `remplace chez les deux, avec la mention, et efface l original`() = runBlocking {
        val m = envoyer()
        bob.relever()
        val ancien = chezBob(m)!!.media!!
        alice.messenger.modifier(m.id, "bonjour").getOrThrow()
        bob.relever()
        for ((t, id) in listOf(alice to m.id, bob to m.serverId!!)) {
            assertEquals("bonjour", t.texte(id))
            assertEquals(1, t.vault.message(id)!!.revision)
            assertFalse(t.vault.message(id)!!.modifieApresLecture)
        }
        assertTrue("clé de l'original détruite", runCatching { ancien.open() }.isFailure)
        assertTrue("document effacé du serveur", b.boite(BOB).none { it.id != m.serverId })
        assertEquals("aucun message en plus", 1, bob.vault.messages.value.size)
        assertEquals("relu du disque", 1, VaultRepository(b.file("coffre-$BOB")).message(m.serverId!!)!!.revision)
    }

    @Test fun `deja lu, le texte change et c est dit, sans redevenir non lu`() = runBlocking {
        val m = envoyer()
        bob.relever()
        bob.messenger.markOpened(chezBob(m)!!)
        alice.messenger.modifier(m.id, "autre").getOrThrow()
        bob.relever()
        assertTrue(chezBob(m)!!.modifieApresLecture)
        assertTrue(chezBob(m)!!.opened)
        assertEquals("autre", bob.texte(m.serverId!!))
    }

    private suspend fun lire(m: ChatMessage) = bob.messenger.markOpened(chezBob(m)!!)
    private val signalement get() = ReportService(bob.reseau, bob.vault, bob.messenger, bob.account)

    @Test fun `lu avant modification, l ancienne version reste scellee, avec sa preuve, pour un signalement seulement`() = runBlocking {
        val m = envoyer("insulte")
        bob.relever()
        lire(m)
        val ancien = chezBob(m)!!.media!!
        alice.messenger.modifier(m.id, "bonjour").getOrThrow()
        bob.relever()
        // Affichage : seulement la version actuelle, même pour un écran qui tenait l'ancien message.
        assertEquals("bonjour", bob.texte(m.serverId!!))
        assertEquals("bonjour", bob.messenger.openPayload(chezBob(m)!!.copy(media = ancien)).getOrThrow().toString(Charsets.UTF_8))
        assertTrue(bob.vault.messages.value.single().versionsLues.single().revision == 0)
        // Signalement : deux preuves, chacune vérifiable avec son propre engagement.
        val preuves = signalement.preuves(ALICE)
        assertEquals(listOf(m.serverId, m.serverId + "#0"), preuves.map { it.id })
        val jointe = signalement.versionJointe(ALICE, preuves[1].message, preuves[1].version!!)
        assertEquals("insulte", jointe.text)
        assertTrue("engagement de l'ancienne version vérifié", jointe.frankingChecked)
        assertTrue(jointe.note!!.contains("avant sa modification"))
        // Chez l'auteur, rien n'est gardé.
        assertTrue(alice.vault.message(m.id)!!.versionsLues.isEmpty())
    }

    @Test fun `ancienne version relue du disque, puis effacee avec le message`() = runBlocking {
        val m = envoyer("insulte")
        bob.relever()
        lire(m)
        alice.messenger.modifier(m.id, "bonjour").getOrThrow()
        bob.relever()
        val relu = VaultRepository(b.file("coffre-$BOB"))
        val v = relu.message(m.serverId!!)!!.versionsLues.single()
        assertEquals("insulte", v.media.open().toString(Charsets.UTF_8))
        assertNotNull(v.franking)
        // 24 h plus tard : le message et sa version gardée partent ensemble, clé détruite.
        relu.updateMessage(m.serverId!!) { it.copy(expiry = LocalExpiry(it.sentAt - Expiry.LIFETIME_MS, it.expiry.receivedWall, it.expiry.receivedElapsed)) }
        relu.purgeExpired()
        assertNull(relu.message(m.serverId!!))
        assertTrue(runCatching { v.media.open() }.isFailure)
        assertNull(VaultRepository(b.file("coffre-$BOB")).message(m.serverId!!))
    }

    @Test fun `seules les versions vraiment lues sont gardees`() = runBlocking {
        val m = envoyer("zero")
        bob.relever()
        alice.messenger.modifier(m.id, "un").getOrThrow() // zero : jamais lue
        bob.relever()
        lire(m)
        alice.messenger.modifier(m.id, "deux").getOrThrow() // un : lue
        bob.relever()
        alice.messenger.modifier(m.id, "trois").getOrThrow() // deux : jamais rouverte
        bob.relever()
        lire(m)
        alice.messenger.modifier(m.id, "quatre").getOrThrow() // trois : lue
        bob.relever()
        assertEquals(listOf("un", "trois"), chezBob(m)!!.versionsLues.map { it.media.open().toString(Charsets.UTF_8) })
        assertEquals("quatre", bob.texte(m.serverId!!))
        assertTrue(chezBob(m)!!.modifieApresLecture)
    }

    @Test fun `eclair modifie pendant sa vue, aucune version gardee`() = runBlocking {
        val m = envoyer(mode = ReadMode.ECLAIR)
        bob.relever()
        bob.vault.markOpened(m.serverId!!)
        alice.messenger.modifier(m.id, "autre").getOrThrow()
        bob.relever()
        assertTrue(chezBob(m)!!.versionsLues.isEmpty())
    }

    @Test fun `eclair deja vu, jamais une seconde vue`() = runBlocking {
        val m = envoyer(mode = ReadMode.ECLAIR)
        bob.relever()
        bob.vault.consumeSingleView(m.serverId!!)
        alice.messenger.modifier(m.id, "encore").getOrThrow()
        bob.relever()
        assertNull(chezBob(m)!!.media)
        assertEquals(0, chezBob(m)!!.revision)
    }

    @Test fun `ouvert pendant la modification, la lecture donne la version actuelle`() = runBlocking {
        val m = envoyer()
        bob.relever()
        val tenuParLEcran = chezBob(m)!!
        alice.messenger.modifier(m.id, "bonjour").getOrThrow()
        bob.relever()
        assertEquals("bonjour", bob.messenger.openPayload(tenuParLEcran).getOrThrow().toString(Charsets.UTF_8))
    }

    @Test fun `modification arrivee avant l original`() = runBlocking {
        val m = envoyer()
        alice.messenger.modifier(m.id, "bonjour").getOrThrow()
        val (original, modif) = b.boite(BOB).toList()
        bob.relever(listOf(modif))
        assertTrue("rien à afficher", bob.vault.messages.value.isEmpty())
        bob.relever(listOf(original))
        assertEquals("bonjour", bob.texte(m.serverId!!))
        assertEquals(1, chezBob(m)!!.revision)
        assertNotNull("engagement de la version affichée", chezBob(m)!!.franking)
        assertNull(bob.vault.prendreModif(m.serverId!!, ALICE, deMoi = false))
    }

    @Test fun `versions dans le desordre et rejeu`() = runBlocking {
        val m = envoyer()
        bob.relever()
        alice.messenger.modifier(m.id, "un").getOrThrow()
        alice.messenger.modifier(m.id, "deux").getOrThrow()
        val (un, deux) = b.boite(BOB).filter { it.id != m.serverId }
        bob.relever(listOf(deux, un))
        assertEquals("deux", bob.texte(m.serverId!!))
        // Le serveur redépose l'ancienne version sous un nouvel identifiant.
        bob.relever(listOf(un.copy(id = Ids.random()), deux.copy(id = Ids.random())))
        assertEquals("deux", bob.texte(m.serverId!!))
        assertEquals(2, chezBob(m)!!.revision)
    }

    @Test fun `retire, ni l auteur ni un rejeu ne le ressuscite`() = runBlocking {
        val m = envoyer()
        alice.messenger.modifier(m.id, "bonjour").getOrThrow()
        alice.messenger.retract(m.id).getOrThrow()
        assertTrue("retrait demandé : plus modifiable", alice.messenger.modifier(m.id, "x").isFailure)
        bob.relever()
        assertTrue(bob.vault.messages.value.isEmpty())
        assertNull(bob.vault.prendreModif(m.serverId!!, ALICE, deMoi = false))
        assertTrue("texte modifié effacé du serveur", b.boite(BOB).none { it.envelope.isNotEmpty() })
    }

    @Test fun `retrait apres une modification gardee en attente`() = runBlocking {
        val m = envoyer()
        alice.messenger.modifier(m.id, "bonjour").getOrThrow()
        bob.relever(listOf(b.boite(BOB)[1]))
        alice.messenger.retract(m.id).getOrThrow()
        bob.relever()
        assertNull(bob.vault.prendreModif(m.serverId!!, ALICE, deMoi = false))
    }

    @Test fun `seul l auteur, seulement un texte`() = runBlocking {
        val m = envoyer()
        bob.relever()
        assertTrue(bob.messenger.modifier(m.serverId!!, "x").isFailure)
        // Client modifié : Bob désigne le message d'Alice.
        bob.deposer(ALICE, edit(m, "piraté", 1))
        alice.relever()
        assertEquals("bonjuor", alice.texte(m.id))
        assertEquals(0, alice.vault.message(m.id)!!.revision)
    }

    @Test fun `modification en attente d un autre expediteur ignoree`() = runBlocking {
        val m = envoyer()
        bob.vault.garderModif(ModifEnAttente(m.serverId!!, "mallory001", false, 5, "piraté", System.currentTimeMillis()))
        bob.relever()
        assertEquals("bonjuor", bob.texte(m.serverId!!))
    }

    @Test fun `delai, verifie par celui qui recoit`() = runBlocking {
        val m = envoyer()
        bob.relever()
        b.decalage = ModificationRule.WINDOW_MS + ModificationRule.TRANSIT_MS + 5_000
        alice.deposer(BOB, edit(m, "trop tard", 1))
        bob.relever()
        assertEquals("bonjuor", bob.texte(m.serverId!!))
    }

    @Test fun `contenus invalides`() = runBlocking {
        val m = envoyer()
        bob.relever()
        for (c in listOf(edit(m, " ", 1), edit(m, "x".repeat(4001), 1), edit(m, "x", 0), edit(m, "x", 6), edit(m, "x", 1).copy(re = "../x"), edit(m, "x", 1).copy(re = null), edit(m, "x", 1).copy(text = null))) {
            alice.deposer(BOB, c)
        }
        bob.relever()
        assertEquals("bonjuor", bob.texte(m.serverId!!))
        assertTrue(alice.messenger.modifier(m.id, " ").isFailure)
        val avant = b.envois
        alice.messenger.modifier(m.id, "bonjuor").getOrThrow()
        assertEquals("texte identique : rien n'est envoyé", avant, b.envois)
    }

    @Test fun `ancienne version, type inconnu ignore, original garde`() = runBlocking {
        val m = envoyer()
        bob.relever()
        // Un ancien client traite « edit » comme ce type inconnu : relais, puis suppression du document.
        alice.deposer(BOB, edit(m, "x", 1).copy(kind = "type_futur"))
        bob.relever()
        assertEquals("bonjuor", bob.texte(m.serverId!!))
        assertEquals(1, b.boite(BOB).size)
    }

    @Test fun `un signalement porte sur la version affichee`() = runBlocking {
        val m = envoyer()
        bob.relever()
        alice.messenger.modifier(m.id, "insulte").getOrThrow()
        bob.relever()
        val tag = Json.decodeFromString(Franking.Tag.serializer(), chezBob(m)!!.franking!!)
        fun prouve(t: String) = Franking.verify(
            ALICE, BOB, tag.cid, tag.at, Franking.digest("text", t, null),
            Base64.getDecoder().decode(tag.fk), Base64.getDecoder().decode(tag.sig), b.ik(ALICE), bob.crypto::verify,
        )
        assertTrue(prouve("insulte"))
        assertFalse(prouve("bonjuor"))
    }

    @Test fun `pas de notification pour une modification`() = runBlocking {
        val m = envoyer()
        bob.relever()
        alice.messenger.modifier(m.id, "bonjour").getOrThrow()
        val id = b.boite(BOB).last().id
        bob.relever()
        assertTrue(id in bob.messenger.signauxAppel)
    }

    @Test fun `regle de delai et de nombre`() {
        val s = 1_000_000L
        assertEquals(ModificationRule.Verdict.ALLOWED, ModificationRule.senderCheck(s, s + 300_000, 4))
        assertEquals(ModificationRule.Verdict.TOO_LATE, ModificationRule.senderCheck(s, s + 300_001, 0))
        assertEquals(ModificationRule.Verdict.TOO_LATE, ModificationRule.senderCheck(s, s - 1, 0))
        assertEquals(ModificationRule.Verdict.TOO_MANY, ModificationRule.senderCheck(s, s, 5))
        assertTrue(ModificationRule.recipientAccepts(s, s + 360_000, 1, 2))
        assertFalse(ModificationRule.recipientAccepts(s, s + 360_001, 1, 2))
        assertFalse(ModificationRule.recipientAccepts(s, s - 1, 0, 1))
        assertFalse(ModificationRule.recipientAccepts(s, s, 2, 2))
        assertFalse(ModificationRule.recipientAccepts(s, s, 0, 6))
    }
}
