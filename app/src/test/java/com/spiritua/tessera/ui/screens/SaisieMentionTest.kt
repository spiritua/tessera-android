package com.spiritua.tessera.ui.screens

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Mention en cours de frappe dans la conversation d'un Cercle. */
class SaisieMentionTest {
    private fun t(s: String, i: Int = s.length) = TextFieldValue(s, TextRange(i))
    private val handles = mapOf("u1" to "maman", "u2" to "Marc", "u3" to "hugo")

    @Test fun trouveLaMentionAuCurseur() {
        assertEquals("", SaisieMention.cherche(t("@")))
        assertEquals("ma", SaisieMention.cherche(t("Salut @ma")))
        assertEquals("h", SaisieMention.cherche(t("@h demain", 2)))
        assertNull("adresse", SaisieMention.cherche(t("mail@ma")))
        assertNull("mention finie", SaisieMention.cherche(t("@maman ")))
        assertNull(SaisieMention.cherche(TextFieldValue("@maman", TextRange(0, 6))))
    }

    @Test fun proposeSansTenirCompteDeLaCasse() {
        assertEquals(listOf("u1", "u2"), SaisieMention.choix("MA", handles).map { it.first })
        assertEquals(3, SaisieMention.choix("", handles).size)
        assertEquals(emptyList<Pair<String, String>>(), SaisieMention.choix("z", handles))
    }

    @Test fun insereLePseudoEtGardeLaSuite() {
        val r = SaisieMention.inserer(t("Dis @ma tu viens ?", 7), "maman")
        assertEquals("Dis @maman tu viens ?", r.text)
        assertEquals(11, r.selection.start)
    }

    @Test fun boutonMentionDetacheLeArobase() {
        assertEquals("@", SaisieMention.ouvrir(t("")).text)
        assertEquals("Salut @", SaisieMention.ouvrir(t("Salut")).text)
        assertEquals("Salut @", SaisieMention.ouvrir(t("Salut ")).text)
        assertEquals("déjà commencée", "Salut @m", SaisieMention.ouvrir(t("Salut @m")).text)
    }
}
