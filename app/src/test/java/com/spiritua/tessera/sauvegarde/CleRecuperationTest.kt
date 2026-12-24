package com.spiritua.tessera.sauvegarde

import com.spiritua.tessera.sauvegarde.CleRecuperation.Lecture
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CleRecuperationTest {
    private fun relire(s: String) = (CleRecuperation.lire(s) as Lecture.Valide).cle

    @Test fun ecritePuisRelueALIdentique() {
        repeat(500) {
            val k = CleRecuperation.nouvelle()
            assertTrue(k.memeQue(relire(k.texte())))
        }
        // Zéros en tête et bits tous à 1 : aucun octet perdu à la conversion.
        for (o in listOf(ByteArray(16), ByteArray(16) { -1 }, ByteArray(16) { if (it == 15) 1 else 0 }, ByteArray(16) { if (it == 0) -128 else 0 })) {
            assertArrayEquals(o, relire(CleRecuperation(o).texte()).octets())
        }
    }

    @Test fun formeFacileARecopier() {
        val t = CleRecuperation.nouvelle().texte()
        assertTrue(t, Regex("([0-9A-HJKMNP-TV-Z]{5}-){5}[0-9A-HJKMNP-TV-Z]{5}").matches(t))
        assertEquals(16, CleRecuperation.TAILLE) // 128 bits
        assertNotEquals(t, CleRecuperation.nouvelle().texte())
    }

    @Test fun saisieTolerante() {
        val k = CleRecuperation(ByteArray(16) { (it * 7).toByte() })
        val t = k.texte()
        assertTrue(k.memeQue(relire(t.lowercase().replace("-", " "))))
        assertTrue(k.memeQue(relire(t.replace("-", ""))))
        assertTrue(k.memeQue(relire(" " + t.replace("-", "\u00A0—\n") + " ")))
        assertTrue(k.memeQue(relire(t.replace('0', 'O').replace('1', 'l'))))
    }

    @Test fun touteFauteDUnSymboleEstDetectee() {
        val alphabet = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
        val t = CleRecuperation(ByteArray(16) { (it * 31 + 5).toByte() }).texte().replace("-", "")
        for (i in t.indices) for (c in alphabet) if (c != t[i]) {
            assertEquals("rang $i, $c", Lecture.Somme, CleRecuperation.lire(t.replaceRange(i, i + 1, c.toString())))
        }
        for (i in 0 until t.length - 1) if (t[i] != t[i + 1]) {
            val inverse = t.substring(0, i) + t[i + 1] + t[i] + t.substring(i + 2)
            assertEquals("inversion $i", Lecture.Somme, CleRecuperation.lire(inverse))
        }
    }

    @Test fun saisiesInvalides() {
        val t = CleRecuperation.nouvelle().texte()
        assertEquals(Lecture.Longueur(0), CleRecuperation.lire(""))
        assertEquals(Lecture.Longueur(29), CleRecuperation.lire(t.dropLast(1)))
        assertEquals(Lecture.Longueur(31), CleRecuperation.lire(t + "0"))
        assertEquals(Lecture.Caractere(3), CleRecuperation.lire(t.replaceRange(2, 3, "U")))
        assertEquals(Lecture.Caractere(1), CleRecuperation.lire("é" + t.drop(1)))
    }

    @Test fun jamaisDansUnJournal() {
        val k = CleRecuperation.nouvelle()
        assertFalse("$k".contains(k.texte().take(5)))
    }
}
