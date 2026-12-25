package com.spiritua.tessera.messaging

import android.app.Application
import com.spiritua.tessera.domain.ReadMode
import com.spiritua.tessera.messaging.Banc.Companion.ALICE
import com.spiritua.tessera.messaging.Banc.Companion.BOB
import com.spiritua.tessera.transport.EnvelopeCodec
import com.spiritua.tessera.transport.Ids
import com.spiritua.tessera.transport.InboxItem
import com.spiritua.tessera.transport.Schema
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class FonctionsTest {
    private val b = Banc()

    /** Ce que l'ancienne version sait lire et écrire. */
    @Serializable private data class AncienContenu(val id: String, val kind: String, val text: String? = null, val sentAt: Long)

    /** Message déposé chez Alice par un téléphone de Bob resté à l'ancienne version. */
    private fun ancienMessage() {
        val clair = Json.encodeToString(AncienContenu.serializer(), AncienContenu(Ids.random(), "text", "salut", System.currentTimeMillis()))
        val interne = EnvelopeCodec.encode(EnvelopeCodec.Inner(BOB, 1, 2, clair.toByteArray()))
        val env = b.ik(ALICE) + EnvelopeCodec.padExact(interne, 1024 - 33)
        b.boite(ALICE) += InboxItem(Ids.random(), env, System.currentTimeMillis(), Schema.State.SEALED)
    }

    @Test fun `ancienne version signalee, puis plus rien des qu elle se met a jour`() = runBlocking {
        val alice = b.alice.messenger
        assertTrue(alice.pasAJour(BOB, Fonctions.MODIFICATION))
        ancienMessage()
        b.alice.relever()
        assertEquals("message de l'ancienne version bien reçu", 1, b.alice.vault.messages.value.size)
        assertTrue(alice.pasAJour(BOB, Fonctions.MODIFICATION))
        b.bob.messenger.sendText(ALICE, "à jour", ReadMode.MURMURE).getOrThrow()
        b.alice.relever()
        assertFalse(alice.pasAJour(BOB, Fonctions.MODIFICATION))
        // Un ancien message arrivé en retard ne fait pas réapparaître l'avertissement.
        ancienMessage()
        b.alice.relever()
        assertFalse(alice.pasAJour(BOB, Fonctions.MODIFICATION))
    }

    @Test fun `averti, jamais bloque`() = runBlocking {
        b.alice.messenger.sendText(BOB, "un", ReadMode.MURMURE).getOrThrow()
        val id = b.alice.vault.messages.value.single().id
        assertTrue(b.alice.messenger.pasAJour(BOB, Fonctions.MODIFICATION))
        b.alice.messenger.modifier(id, "deux").getOrThrow()
        assertEquals("deux", b.alice.texte(id))
    }

    @Test fun `nouvelle cle acceptee, la version est a redemontrer`() = runBlocking {
        b.bob.messenger.sendText(ALICE, "salut", ReadMode.MURMURE).getOrThrow()
        b.alice.relever()
        assertFalse(b.alice.messenger.pasAJour(BOB, Fonctions.MODIFICATION))
        b.alice.messenger.acceptNewIdentity(BOB).getOrThrow()
        assertTrue(b.alice.messenger.pasAJour(BOB, Fonctions.MODIFICATION))
    }

    @Test fun `champ ignore par l ancienne version, absent quand il vaut zero, borne a la reception`() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
        val c = SealedContent("i", SealedContent.TEXT, "salut", sentAt = 1)
        assertFalse("ver" in json.encodeToString(SealedContent.serializer(), c))
        val nouveau = json.encodeToString(SealedContent.serializer(), c.copy(ver = Fonctions.VERSION))
        assertEquals("salut", json.decodeFromString(AncienContenu.serializer(), nouveau).text)
        assertEquals(0, Fonctions.lue(c.copy(ver = -5)))
        assertEquals(1_000, Fonctions.lue(c.copy(ver = Int.MAX_VALUE)))
    }
}
