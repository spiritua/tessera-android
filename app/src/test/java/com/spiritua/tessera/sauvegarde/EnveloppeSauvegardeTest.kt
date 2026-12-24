package com.spiritua.tessera.sauvegarde

import com.spiritua.tessera.sauvegarde.SauvegardeException.Raison
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.fail
import org.junit.Test

class EnveloppeSauvegardeTest {
    private val cle = CleRecuperation(ByteArray(16) { it.toByte() })
    private val uid = "alice000001"
    private val cles = EnveloppeSauvegarde.deriver(cle, uid)
    private val clair = "contacts".toByteArray()

    private fun refuse(attendue: Raison, bloc: () -> Unit) {
        try {
            bloc()
        } catch (e: SauvegardeException) {
            assertEquals(attendue, e.raison)
            return
        }
        fail("attendu : $attendue")
    }

    @Test fun allerRetourATousLesPaliers() {
        val max = EnveloppeSauvegarde.TAILLES.map { it - EnveloppeSauvegarde.SURCOUT - 1 }
        for ((n, taille) in listOf(0 to 16_384, 1 to 16_384, max[0] to 16_384, max[0] + 1 to 65_536, max[1] + 1 to 262_144, max[2] to 262_144)) {
            val c = ByteArray(n) { (it % 251).toByte() }
            val e = EnveloppeSauvegarde.sceller(cles, uid, 3, c)
            assertEquals(taille, e.size)
            assertArrayEquals(c, EnveloppeSauvegarde.ouvrir(cles, uid, 3, 0, e))
        }
        refuse(Raison.TROP_GROSSE) { EnveloppeSauvegarde.sceller(cles, uid, 1, ByteArray(max[2] + 1)) }
    }

    @Test fun cleFausse() {
        val e = EnveloppeSauvegarde.sceller(cles, uid, 1, clair)
        refuse(Raison.CLE_FAUSSE) { EnveloppeSauvegarde.ouvrir(EnveloppeSauvegarde.deriver(CleRecuperation.nouvelle(), uid), uid, 1, 0, e) }
        // Témoin recopié mais autre clé de contenu : GCM refuse quand même.
        val truquee = EnveloppeSauvegarde.Cles(ByteArray(32), cles.temoin)
        refuse(Raison.ALTEREE) { EnveloppeSauvegarde.ouvrir(truquee, uid, 1, 0, e) }
    }

    @Test fun toutOctetModifieEstRefuse() {
        val e = EnveloppeSauvegarde.sceller(cles, uid, 1, clair)
        for (i in (0 until 80) + listOf(e.size / 2, e.size - 17, e.size - 16, e.size - 1)) {
            val m = e.copyOf().also { it[i] = (it[i].toInt() xor 1).toByte() }
            try {
                EnveloppeSauvegarde.ouvrir(cles, uid, 1, 0, m)
                fail("octet $i modifié et accepté")
            } catch (_: SauvegardeException) {
            }
        }
        refuse(Raison.ALTEREE) { EnveloppeSauvegarde.ouvrir(cles, uid, 1, 0, e.copyOf(e.size - 1)) }
        refuse(Raison.ALTEREE) { EnveloppeSauvegarde.ouvrir(cles, uid, 1, 0, ByteArray(0)) }
        refuse(Raison.ALTEREE) { EnveloppeSauvegarde.ouvrir(cles, uid, 1, 0, ByteArray(16_384)) }
        refuse(Raison.FORMAT) { EnveloppeSauvegarde.ouvrir(cles, uid, 1, 0, e.copyOf().also { it[3] = '2'.code.toByte() }) }
    }

    @Test fun autreCompte() {
        val e = EnveloppeSauvegarde.sceller(cles, uid, 1, clair)
        val bob = EnveloppeSauvegarde.deriver(cle, "bob0000001")
        assertFalse(bob.contenu.contentEquals(cles.contenu))
        refuse(Raison.AUTRE_COMPTE) { EnveloppeSauvegarde.ouvrir(bob, "bob0000001", 1, 0, e) }
        // Étiquette de compte réécrite par le serveur, clés d'Alice : l'uid lié en données associées refuse.
        val marque = EnveloppeSauvegarde.sceller(bob, "bob0000001", 1, clair).copyOfRange(4, 12)
        refuse(Raison.ALTEREE) { EnveloppeSauvegarde.ouvrir(cles, "bob0000001", 1, 0, e.copyOf().also { marque.copyInto(it, 4) }) }
    }

    @Test fun versionAncienne() {
        val v4 = EnveloppeSauvegarde.sceller(cles, uid, 4, clair)
        assertArrayEquals(clair, EnveloppeSauvegarde.ouvrir(cles, uid, 4, 4, v4))
        refuse(Raison.ANCIENNE) { EnveloppeSauvegarde.ouvrir(cles, uid, 4, 5, v4) }
        // Même sur un téléphone neuf (aucune version connue) : v4 présentée sous le numéro 9.
        refuse(Raison.ANCIENNE) { EnveloppeSauvegarde.ouvrir(cles, uid, 9, 0, v4) }
        refuse(Raison.ALTEREE) { EnveloppeSauvegarde.ouvrir(cles, uid, 3, 0, v4) }
        // Numéro réécrit dans l'en-tête : authentification fausse.
        refuse(Raison.ALTEREE) { EnveloppeSauvegarde.ouvrir(cles, uid, 9, 0, v4.copyOf().also { it[19] = 9 }) }
    }

    @Test fun clesSepareesEtNonceNeuf() {
        assertFalse(cles.contenu.copyOf(16).contentEquals(cles.temoin))
        val a = EnveloppeSauvegarde.sceller(cles, uid, 1, clair)
        val b = EnveloppeSauvegarde.sceller(cles, uid, 1, clair)
        assertFalse(a.contentEquals(b))
        // Ni la clé de récupération ni la clé de contenu n'apparaissent dans ce qui part au serveur.
        val vu = String(a, Charsets.ISO_8859_1)
        assertFalse(vu.contains(String(cle.octets(), Charsets.ISO_8859_1)))
        assertFalse(vu.contains(String(cles.contenu, Charsets.ISO_8859_1)))
    }
}
