package com.spiritua.tessera.ui.emoji

import android.app.Application
import org.robolectric.RuntimeEnvironment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Catalogue converti depuis pe/emoji : contenu, codes, anciens identifiants, jetons, recherche fr/en. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class EmojiCatalogTest {
    @Before fun load() { EmojiCatalog.init(RuntimeEnvironment.getApplication()) }

    @Test fun contenuDeLaDemo() {
        assertEquals(1004, EmojiCatalog.all.size)
        val n = EmojiCatalog.all.groupingBy { it.category }.eachCount()
        assertEquals(12, n["speciaux"])
        assertEquals(18 * 12, n["Joie"]); assertEquals(10 * 12, n["Amour"]); assertEquals(20 * 12, n["Émotions"])
        assertEquals(12 * 12, n["Humeur"]); assertEquals(14 * 12, n["Style"]); assertEquals(11 * 6, n["gestes"])
        assertEquals(10, n["Nourriture"]); assertEquals(10, n["Bar & cocktails"]); assertEquals(8, n["Sport & loisirs"]); assertEquals(10, n["Fête & nature"])
        assertEquals(EmojiCatalog.all.size, EmojiCatalog.all.map { it.code }.toSet().size)
        assertEquals(21, EmojiCatalog.quick.size)
        assertEquals("pouceleve", EmojiCatalog.quick[6].code)
    }

    @Test fun anciensIdentifiants() {
        for (i in 0 until 1004) assertNotNull(EmojiCatalog.legacy(i))
        assertNull(EmojiCatalog.legacy(1004))
        assertNull(EmojiCatalog.legacy(-1))
    }

    @Test fun jetons() {
        val s = EmojiTokens.parse("Salut :sourire: et :pouceleve~3: puis :36: fin")
        val emojis = s.filterIsInstance<EmojiTokens.Segment.Emoji>().map { it.emoji }
        assertEquals(3, emojis.size)
        assertEquals("sourire", emojis[0].code)
        assertEquals("pouceleve~3", emojis[1].code)
        assertEquals(-1, emojis[2].index) // ancien : redessiné avec l'atelier
        // Pas d'emoji : heure, code inconnu, ancien collé à du texte, nombre hors catalogue.
        for (t in listOf("RDV 12:30:45", ":inconnu:", "a:36:b", " :9999: ", "")) {
            assertTrue(t, EmojiTokens.parse(t).none { it is EmojiTokens.Segment.Emoji })
        }
        assertEquals("Salut :sourire: et :pouceleve~3: puis :36: fin", s.joinToString("") { when (it) { is EmojiTokens.Segment.Text -> it.text; is EmojiTokens.Segment.Emoji -> it.raw } })
    }

    @Test fun rechercheFrEtEn() {
        assertTrue(EmojiCatalog.search("pouce").any { it.code == "pouceleve" })
        assertTrue(EmojiCatalog.search("thumbs up").any { it.code == "pouceleve" })
        assertTrue(EmojiCatalog.search("coeur").any { it.code == "curemboite" })
        assertTrue(EmojiCatalog.search("Fêtard").any { it.code == "fetard" })
        assertTrue(EmojiCatalog.search("smile coral").any { it.code.startsWith("sourire~") })
    }

    @Test fun courbesCss() {
        val ease = Timing(0, false, 0.42f, 0f, 0.58f, 1f)
        assertEquals(0f, ease.ease(0f), 1e-3f); assertEquals(1f, ease.ease(1f), 1e-3f); assertEquals(0.5f, ease.ease(0.5f), 1e-3f)
        val steps = Timing(8, false, 0f, 0f, 1f, 1f)
        assertEquals(0f, steps.ease(0.1f), 1e-6f); assertEquals(0.125f, steps.ease(0.13f), 1e-6f)
        val overshoot = Timing(0, false, 0.3f, 1.5f, 0.5f, 1f)
        assertTrue(overshoot.ease(0.5f) > 1f)
    }
}
