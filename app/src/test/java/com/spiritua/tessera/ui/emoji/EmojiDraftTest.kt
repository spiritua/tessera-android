package com.spiritua.tessera.ui.emoji

import android.app.Application
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.spiritua.tessera.data.SealedMedia
import com.spiritua.tessera.domain.ReadMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.random.Random

/** Brouillon à un caractère par emoji, messages faits uniquement d'emojis, règle d'affichage. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class EmojiDraftTest {
    @Before fun load() { EmojiCatalog.init(RuntimeEnvironment.getApplication()) }

    private fun e(code: String) = EmojiCatalog.byCode(code)!!
    private fun field(text: String, at: Int = text.length) = TextFieldValue(text, TextRange(at))

    @Test fun unCaractereParEmoji() {
        for (x in EmojiCatalog.all) {
            val f = EmojiDraft.decode(x.token)
            assertEquals(x.code, 1, f.length)
            assertEquals(x.token, EmojiDraft.encode(f))
        }
    }

    @Test fun insertionAuCurseurEtSurSelection() {
        val a = EmojiDraft.insert(field("Bonjour toi", 7), e("sourire"), 4000)
        assertEquals("Bonjour:sourire: toi", EmojiDraft.encode(a.text))
        assertEquals(TextRange(8), a.selection)
        val b = EmojiDraft.insert(TextFieldValue("Bonjour toi", TextRange(11, 8)), e("coucou"), 4000)
        assertEquals("Bonjour :coucou:", EmojiDraft.encode(b.text))
        assertEquals(TextRange(9), b.selection)
    }

    @Test fun collageConvertitLesJetonsEtGardeLeCurseur() {
        val pasted = "Oui :sourire::coucou: ok"
        val v = EmojiDraft.clean(field(pasted, "Oui :sourire::coucou:".length), 4000, true)
        assertFalse(v.text.contains(':'))
        assertEquals(TextRange(6), v.selection)
        assertEquals(pasted, EmojiDraft.encode(v.text))
        // Rien à changer : même objet, la composition du clavier est gardée.
        val same = field("abc"); assertTrue(same === EmojiDraft.clean(same, 4000, true))
    }

    @Test fun emojiColleAUneHeure() {
        val sent = EmojiDraft.encode(EmojiDraft.insert(field("RDV 19:30"), e("sourire"), 4000).text)
        assertEquals("RDV 19:30 :sourire:", sent)
        // Message reçu d'une version sans cette espace : l'emoji est reconnu quand même.
        assertEquals(listOf("sourire"), EmojiTokens.parse("RDV 19:30:sourire:").filterIsInstance<EmojiTokens.Segment.Emoji>().map { it.emoji.code })
        // Mot entre deux emojis : aucune espace ajoutée.
        val mot = EmojiDraft.decode(":sourire:de:coucou:")
        assertEquals(4, mot.length)
        assertEquals(":sourire:de:coucou:", EmojiDraft.encode(mot))
    }

    @Test fun allerRetourAuHasard() {
        val r = Random(5)
        val alphabet = "ab de:3~0 \n"
        repeat(3000) {
            val raw = buildString { repeat(r.nextInt(12)) { append(if (r.nextInt(3) == 0) EmojiDraft.charOf(EmojiCatalog.all[r.nextInt(1004)]) else alphabet[r.nextInt(alphabet.length)]) } }
            val typed = EmojiDraft.decode(raw)
            val back = EmojiDraft.decode(EmojiDraft.encode(typed))
            // Seule différence permise : l'espace ajoutée devant un emoji.
            assertEquals(typed.replace(" ", ""), back.replace(" ", ""))
        }
    }

    @Test fun longueurBorneeSansCouperUnEmoji() {
        val f = EmojiDraft.cap(EmojiDraft.decode(":sourire:".repeat(10)), 50)
        assertEquals(5, f.length)
        val full = field(f)
        assertTrue(full === EmojiDraft.insert(full, e("sourire"), 50))
    }

    @Test fun messageUniquementEmojis() {
        fun of(t: String) = EmojiOnly.of(SealedMedia.seal(t.toByteArray(), "id"))
        assertEquals(listOf("sourire", "pouceleve~3"), of(" :sourire: \n:pouceleve~3: ")?.map { it.code })
        assertNotNull(of(" :36: ")) // ancien sélecteur
        for (t in listOf("", "   ", "ok", ":sourire: ok", "ok :sourire:", ":inconnu:", ":sourire: :inconnu:", ":", "::", ":sourire", "é", "12:30")) assertNull(t, of(t))
        val gone = SealedMedia.seal(":sourire:".toByteArray(), "id").also { it.destroy() }
        assertNull(EmojiOnly.of(gone)) // clé détruite (retrait, Éclair) : plus rien à montrer
        assertNull(EmojiOnly.of(null as SealedMedia?))
    }

    @Test fun regleDAffichage() {
        for (m in listOf(ReadMode.MURMURE, ReadMode.SOUFFLE)) for (o in listOf(true, false)) assertTrue(EmojiOnly.visible(false, m, o, false))
        assertTrue(EmojiOnly.visible(false, ReadMode.ECLAIR, opened = false, flashing = false))
        assertTrue(EmojiOnly.visible(false, ReadMode.ECLAIR, opened = true, flashing = true))
        assertFalse(EmojiOnly.visible(false, ReadMode.ECLAIR, opened = true, flashing = false))
        assertTrue(EmojiOnly.visible(true, ReadMode.ECLAIR, opened = true, flashing = false))
    }
}
