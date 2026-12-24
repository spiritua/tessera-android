package com.spiritua.tessera.messaging

import android.app.Application
import com.spiritua.tessera.data.Forme
import com.spiritua.tessera.domain.ReadMode
import com.spiritua.tessera.messaging.Banc.Companion.BOB
import com.spiritua.tessera.position.Position
import com.spiritua.tessera.ui.components.Portraits
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import com.spiritua.tessera.i18n.Tr

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class TexteFormeTest {
    private val b = Banc()

    @Before fun catalogue() {
        val app = RuntimeEnvironment.getApplication()
        Tr.init(app)
        Autocollants.catalogue = { Portraits.catalogue(app).mapTo(HashSet()) { it.code } }
    }

    private suspend fun recu(): ContenuTexte {
        b.bob.relever()
        return b.bob.messenger.lire(b.bob.vault.messages.value.last().id).getOrThrow()
    }

    @Test fun `tout le catalogue est bien forme`() {
        val codes = Autocollants.catalogue()
        assertTrue("${codes.size} codes", codes.size >= 80)
        assertTrue(codes.all { Autocollants.bienForme(it) })
    }

    @Test fun `un autocollant voyage comme un code dans un texte lisible`() = runBlocking {
        b.alice.messenger.envoyerAutocollant(BOB, "renard-paris").getOrThrow()
        val fil = b.bob.service.open(b.boite(BOB).single()).getOrThrow().content
        assertEquals("ancienne version : message texte", "text", fil.kind)
        assertTrue(fil.text!!.endsWith("\nrenard-paris"))
        assertEquals(null, fil.blobId)
        assertEquals(ContenuTexte.Autocollant("renard-paris", connu = true), recu())
        assertEquals(Forme.AUTOCOLLANT, b.alice.vault.messages.value.single().forme)
        assertTrue("un autocollant ne se modifie pas", b.alice.messenger.modifier(b.alice.vault.messages.value.single().id, "x").isFailure)
    }

    @Test fun `code inconnu a l envoi refuse, a la reception repli`() = runBlocking {
        assertTrue(b.alice.messenger.envoyerAutocollant(BOB, "licorne-espace").isFailure)
        b.alice.deposer(BOB, SealedContent("i".repeat(22), "text", text = "Autocollant\nlicorne-espace", stk = "licorne-espace", sentAt = 0))
        assertEquals(ContenuTexte.Autocollant("licorne-espace", connu = false), recu())
        assertTrue(TexteForme.repli().isNotBlank())
    }

    @Test fun `code ou position incoherents, simple texte`() {
        assertEquals(Forme.TEXTE, TexteForme.de("Autocollant\n../x", "../x", null))
        assertEquals(Forme.TEXTE, TexteForme.de("Autocollant\nchat-paris", "renard-paris", null))
        assertEquals(Forme.TEXTE, TexteForme.de("chat-paris", null, null))
        assertEquals(Forme.TEXTE, TexteForme.de("Position\ngeo:99.00000,2.00000", null, "geo:99.00000,2.00000"))
        assertEquals(Forme.TEXTE, TexteForme.de("Position\ngeo:1.00000,2.00000", null, "geo:1.00000,3.00000"))
    }

    @Test fun `une position est scellee, envoyee une fois et validee`() = runBlocking {
        val p = Position.creer(48.85661, 2.35222, 12)!!
        b.alice.messenger.envoyerPosition(BOB, p, ReadMode.MURMURE).getOrThrow()
        assertEquals(1, b.envois)
        assertEquals(ContenuTexte.Lieu(p), recu())
        val bob = b.bob.vault.messages.value.single()
        assertEquals(Forme.POSITION, bob.forme)
        assertTrue("coordonnées absentes de ce qui s'affiche avant l'ouverture", !bob.toString().contains("48.85"))
    }
}
