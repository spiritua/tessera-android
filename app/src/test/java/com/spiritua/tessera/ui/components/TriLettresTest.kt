package com.spiritua.tessera.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** « Le tri » : le message scellé ne montre que des lettres tirées du chiffré, en nombre fixe par palier. */
class TriLettresTest {
    private fun lettres(s: String) = s.count { !it.isWhitespace() }

    @Test fun longueurParPalier() {
        for (n in listOf(0, 1, 60, 199, 200)) assertEquals(72, lettres(TriLettres.scelle(Random(n).nextBytes(n))))
        assertEquals(110, lettres(TriLettres.scelle(Random(1).nextBytes(400))))
        assertEquals(150, lettres(TriLettres.scelle(Random(1).nextBytes(9000))))
    }

    @Test fun dependDuChiffreSeulement() {
        val c = Random(4).nextBytes(180)
        assertEquals(TriLettres.scelle(c), TriLettres.scelle(c.copyOf()))
        assertNotEquals(TriLettres.scelle(c), TriLettres.scelle(Random(5).nextBytes(180)))
    }

    @Test fun departsValidesEtLettresEnTrop() {
        for (v in listOf(0, 1, 40, 72, 500)) {
            val d = TriLettres.departs(v, 72, 9)
            assertEquals(v, d.size)
            assertTrue(d.all { it in 0 until 72 })
            assertTrue("il reste des lettres en trop", d.toSet().size <= 48)
        }
        assertEquals(48, TriLettres.departs(48, 72, 9).toSet().size)
    }

    @Test fun bornesSansEspaces() {
        val t = "Ok, à  20 h\ne\u0301té"
        assertEquals("Ok,à20he\u0301té", TriLettres.bornes(t).joinToString("") { t.substring(it.first, it.last + 1) })
    }
}
