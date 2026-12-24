package com.spiritua.tessera.sauvegarde

import com.spiritua.tessera.sauvegarde.SaisieCle.Faute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SaisieCleTest {
    private val cle = CleRecuperation(ByteArray(16) { (it * 17 + 3).toByte() })
    private val groupes = cle.texte().split('-')

    /** Autre symbole valable que [c]. */
    private fun autre(c: Char) = if (c == '7') '8' else '7'

    private fun avecFaute(n: Int) = groupes.mapIndexed { i, g -> if (i == n - 1) autre(g[0]) + g.drop(1) else g }.joinToString("-")

    @Test fun saisieToleranteAccepteeEtMontreeParGroupes() {
        val libre = "  " + cle.texte().lowercase().replace("-", " ").replace('0', 'o').replace('1', 'l')
        assertNull(SaisieCle.faute(libre, cle))
        assertEquals(groupes, SaisieCle.groupes(libre))
        assertEquals(30, SaisieCle.compte(libre))
    }

    @Test fun groupesPendantLaFrappe() {
        assertEquals(listOf("ABCDE", "FG", "", "", "", ""), SaisieCle.groupes("abc-de fg"))
        assertEquals(6, SaisieCle.groupes("A".repeat(50)).size)
    }

    @Test fun designeLeGroupeFautif() {
        for (n in 1..6) assertEquals(Faute.Different(n), SaisieCle.faute(avecFaute(n), cle))
    }

    @Test fun designeLEndroitDUnOubli() {
        val sans = groupes.mapIndexed { i, g -> if (i == 3) g.dropLast(1) else g }.joinToString("")
        val f = SaisieCle.faute(sans, cle) as Faute.Longueur
        assertEquals(29, f.saisis)
        assertTrue("groupe ${f.groupe}", f.groupe == 4)
        assertEquals(Faute.Longueur(0, 1), SaisieCle.faute("", cle))
    }

    @Test fun signeInterdit() {
        val s = groupes.mapIndexed { i, g -> if (i == 2) "u" + g.drop(1) else g }.joinToString("-")
        assertEquals(Faute.Signe("U", 3), SaisieCle.faute(s, cle))
        assertEquals(Faute.Signe("U", 3), SaisieCle.faute(s))
    }

    @Test fun sansCleAfficheeLaSommeSeuleParle() {
        assertNull(SaisieCle.faute(cle.texte()))
        assertEquals(Faute.Copie, SaisieCle.faute(avecFaute(2)))
        assertEquals(Faute.Longueur(5, null), SaisieCle.faute("ABCDE"))
    }

    @Test fun autreCleValableRefusee() {
        val autre = CleRecuperation(ByteArray(16) { 9 })
        assertTrue(SaisieCle.faute(autre.texte(), cle) is Faute.Different)
    }
}
