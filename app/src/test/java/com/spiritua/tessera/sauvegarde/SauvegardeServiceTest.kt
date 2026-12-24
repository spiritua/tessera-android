package com.spiritua.tessera.sauvegarde

import com.spiritua.tessera.data.Contact
import com.spiritua.tessera.sauvegarde.SauvegardeException.Raison
import com.spiritua.tessera.security.EncryptedFileStore
import com.spiritua.tessera.security.HardwareCipher
import com.spiritua.tessera.security.VaultKeys
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.Base64

class SauvegardeServiceTest {
    private val alice = "alice000001"
    private val ikBob = ik(1)
    private val ikCarol = ik(2)
    private fun ik(n: Int) = Base64.getEncoder().encodeToString(ByteArray(33) { n.toByte() })

    private val bob = Contact("bob0000001", "bob", ikBob, ak = "SECRETBOITE", verified = true, animal = "panda-paris", addedAt = 5)
    private val carol = Contact("carol00001", "carol", ikCarol, blocked = true)
    private val cercle = CercleSauve("c".repeat(22), "Famille", "bob0000001", "bob", 4)

    private class Puce : HardwareCipher {
        private val k = ByteArray(32) { 9 }
        override fun encrypt(plain: ByteArray, aad: ByteArray) = VaultKeys.seal(k, plain, aad)
        override fun decrypt(blob: ByteArray, aad: ByteArray) = VaultKeys.open(k, blob, aad)
    }

    /** Serveur simulé, avec la règle « version + 1 ». */
    private class Serveur : SauvegardeTransport {
        var doc: SauvegardeDistante? = null
        val historique = ArrayList<SauvegardeDistante>()
        var ecritures = 0
        var lectures = 0
        var panne = false
        var reponsePerdue = false
        var lectureEnPanne = false
        override suspend fun lire(): SauvegardeDistante? {
            lectures++
            if (panne || lectureEnPanne) throw IOException("réseau")
            return doc
        }
        override suspend fun ecrire(version: Long, enveloppe: ByteArray) = poser(version, enveloppe)
        override suspend fun effacer(version: Long) = poser(version, null)
        private fun poser(version: Long, env: ByteArray?) {
            if (panne) throw IOException("réseau")
            check(version == (doc?.version ?: 0L) + 1) { "refus des règles" }
            ecritures++
            doc = SauvegardeDistante(version, env, 1_000L * version).also { historique += it }
            if (reponsePerdue) throw IOException("réponse perdue")
        }
    }

    /** Appli simulée : contacts et Cercles en mémoire, vraie fusion. */
    private inner class Appli(var contacts: List<Contact> = emptyList(), var cercles: List<CercleSauve> = emptyList(), var animal: String = "") : SauvegardeSource {
        var raison: Raison? = null
        override suspend fun interdit() = raison
        override fun lire() = ContenuSauvegarde(pseudo = "alice", animal = animal, contacts = FusionSauvegarde.aSauver(contacts), cercles = cercles)
        override suspend fun appliquer(c: ContenuSauvegarde): BilanRestauration {
            val r = FusionSauvegarde.fusionner(contacts, c.contacts)
            val ecrits = r.aEcrire.map { it.uid }.toSet()
            contacts = contacts.filterNot { it.uid in ecrits } + r.aEcrire
            animal = c.animal
            return BilanRestauration(r.nouveaux.size, r.nouveaux.count { it.blocked }, r.clesDifferentes)
        }
        override suspend fun renouer() = BilanLiens(0, 0, 0)
    }

    private inner class Telephone(val serveur: Serveur, val appli: Appli, var uid: String = alice) {
        val fichier: File = File(Files.createTempDirectory("sauv").toFile(), "s.bin")
        fun magasin() = EncryptedFileStore(fichier, "tessera/sauvegarde", hw = Puce())
        var service = service()
        fun service() = SauvegardeService(magasin(), serveur, appli, { uid }, { 42L })
        fun relancer() { service = service() }
        fun creer(): CleRecuperation = runBlocking {
            service.nouvelleCle().also { service.creer(it, it.texte()).getOrThrow() }
        }
    }

    private fun raison(r: Result<*>) = (r.exceptionOrNull() as? SauvegardeException)?.raison

    @Test fun allerRetourVersUnTelephoneNeuf() = runBlocking {
        val s = Serveur()
        val cle = Telephone(s, Appli(listOf(bob, carol), listOf(cercle), "lion-hiver")).creer()
        val neuf = Telephone(s, Appli())
        val vu = neuf.service.verifierCle(cle.texte().lowercase()).getOrThrow()
        assertEquals(ApercuSauvegarde(1, 42, "alice", 2, 1), vu)
        assertTrue("vérifier ne restaure rien", neuf.appli.contacts.isEmpty())
        assertFalse(neuf.service.etat().active)

        val bilan = neuf.service.restaurer(cle.texte()).getOrThrow()
        assertEquals(2, bilan.contacts)
        assertEquals(1, bilan.bloques)
        assertEquals(listOf(cercle), bilan.cerclesARejoindre)
        assertEquals("lion-hiver", neuf.appli.animal)
        val b = neuf.appli.contacts.first { it.uid == bob.uid }
        assertEquals(ikBob, b.ik)
        assertTrue(b.verified)
        assertEquals("panda-paris", b.animal)
        assertNull("clé d'accès jamais sauvegardée", b.ak)
        assertEquals(Contact.SENT, b.status)
        assertEquals(Contact.A_RENOUER, b.restauration)
        assertTrue(neuf.appli.contacts.first { it.uid == carol.uid }.blocked)
        // Relançable sans dommage ; le téléphone reprend ensuite les mises à jour, Cercles à rejoindre compris.
        assertEquals(0, neuf.service.restaurer(cle.texte()).getOrThrow().contacts)
        assertTrue(neuf.service.mettreAJour().getOrThrow())
        assertEquals(1, neuf.service.verifierCle(cle.texte()).getOrThrow().cercles)
        neuf.service.oublierCercle(cercle.id).getOrThrow()
        assertTrue(neuf.service.etat().cerclesARejoindre.isEmpty())
    }

    @Test fun rienDeSensibleDansLeContenu() {
        val texte = String(Appli(listOf(bob)).lire().octets())
        assertFalse(texte.contains("SECRETBOITE"))
        val champs = ContactSauve.serializer().descriptor.let { d -> (0 until d.elementsCount).map { d.getElementName(it) } }
        assertEquals(listOf("uid", "pseudo", "ik", "verifie", "cleChangee", "bloque", "sourdine", "ajoute", "animal"), champs)
    }

    @Test fun cleJamaisEnregistreeNiEnvoyee() {
        val s = Serveur()
        val t = Telephone(s, Appli(listOf(bob)))
        val cle = t.creer()
        val etat = t.magasin().getString("etat")!!
        assertFalse(etat.contains(cle.texte()))
        assertFalse(etat.contains(Base64.getEncoder().encodeToString(cle.octets())))
        assertFalse(String(s.doc!!.enveloppe!!, Charsets.ISO_8859_1).contains(String(cle.octets(), Charsets.ISO_8859_1)))
    }

    @Test fun creationExigeLaBonneConfirmation() = runBlocking {
        val s = Serveur()
        val t = Telephone(s, Appli(listOf(bob)))
        val cle = t.service.nouvelleCle()
        assertEquals(Raison.CONFIRMATION, raison(t.service.creer(cle, CleRecuperation.nouvelle().texte())))
        assertEquals(Raison.CLE_LONGUEUR, raison(t.service.creer(cle, "")))
        assertEquals(Raison.CLE_CARACTERE, raison(t.service.creer(cle, "!" + cle.texte().drop(1))))
        assertEquals(0, s.ecritures)
        assertFalse(t.service.etat().active)
    }

    @Test fun cleFausseEtSauvegardeAbsente() = runBlocking {
        val s = Serveur()
        val t = Telephone(s, Appli(listOf(bob)))
        assertEquals(Raison.ABSENTE, raison(t.service.restaurer(CleRecuperation.nouvelle().texte())))
        t.creer()
        val neuf = Telephone(s, Appli())
        assertEquals(Raison.CLE_FAUSSE, raison(neuf.service.restaurer(CleRecuperation.nouvelle().texte())))
        assertTrue(neuf.appli.contacts.isEmpty())
    }

    @Test fun alterationEtAutreCompte() = runBlocking {
        val s = Serveur()
        val cle = Telephone(s, Appli(listOf(bob))).creer()
        val bonne = s.doc!!
        val neuf = Telephone(s, Appli())
        s.doc = SauvegardeDistante(1, bonne.enveloppe!!.copyOf().also { it[5000] = (it[5000].toInt() xor 1).toByte() }, 0)
        assertEquals(Raison.ALTEREE, raison(neuf.service.restaurer(cle.texte())))
        s.doc = bonne
        neuf.uid = "mallory0001"
        assertEquals(Raison.AUTRE_COMPTE, raison(neuf.service.restaurer(cle.texte())))
        assertTrue(neuf.appli.contacts.isEmpty())
    }

    @Test fun versionAncienneRefusee() = runBlocking {
        val s = Serveur()
        val t = Telephone(s, Appli(listOf(bob)))
        val cle = t.creer()
        t.appli.contacts = listOf(bob, carol)
        assertTrue(t.service.mettreAJour().getOrThrow())
        val (v1, v2) = s.historique
        // Le serveur ressort la version 1 : refus par le téléphone qui connaît la 2, même après relance.
        s.doc = v1
        t.relancer()
        assertEquals(Raison.ANCIENNE, raison(t.service.restaurer(cle.texte())))
        assertEquals(Raison.ANCIENNE, raison(t.service.verifierCle(cle.texte())))
        t.appli.contacts = listOf(bob)
        assertEquals(Raison.ANCIENNE, raison(t.service.mettreAJour()))
        // Ancien contenu sous un numéro neuf : refus même sur un téléphone qui n'a rien connu.
        s.doc = SauvegardeDistante(v2.version + 1, v1.enveloppe, 0)
        assertEquals(Raison.ANCIENNE, raison(Telephone(s, Appli()).service.restaurer(cle.texte())))
    }

    @Test fun miseAJourSeulementSiChangement() = runBlocking {
        val s = Serveur()
        val t = Telephone(s, Appli(listOf(bob)))
        assertEquals(Raison.INACTIVE, raison(t.service.mettreAJour()))
        t.creer()
        val lectures = s.lectures
        assertFalse(t.service.mettreAJour().getOrThrow())
        assertEquals("aucun accès réseau", lectures, s.lectures)
        t.appli.contacts = listOf(bob.copy(animal = "ours-plage"))
        assertTrue(t.service.mettreAJour().getOrThrow())
        assertEquals(2, t.service.etat().version)
        // Ce qui n'est pas sauvegardé (clé d'accès) ne déclenche rien.
        t.appli.contacts = listOf(bob.copy(animal = "ours-plage", ak = "autre"))
        assertFalse(t.service.mettreAJour().getOrThrow())
    }

    @Test fun reponsePerduePuisReprise() = runBlocking {
        val s = Serveur()
        val t = Telephone(s, Appli(listOf(bob)))
        val cle = t.creer()
        // Écriture aboutie, réponse perdue : la relecture suffit.
        s.reponsePerdue = true
        t.appli.contacts = listOf(bob, carol)
        assertTrue(t.service.mettreAJour().getOrThrow())
        assertEquals(2, t.service.etat().version)
        // Relecture impossible aussi : échec annoncé, puis reprise après relance de l'appli, sans faux conflit.
        t.appli.contacts = listOf(carol)
        val coupe = object : SauvegardeTransport by s {
            override suspend fun ecrire(version: Long, enveloppe: ByteArray) { s.lectureEnPanne = true; s.ecrire(version, enveloppe) }
        }
        val service = SauvegardeService(t.magasin(), coupe, t.appli, { alice }, { 42L })
        assertEquals(Raison.RESEAU, raison(service.mettreAJour()))
        assertEquals(3L, s.doc!!.version)
        s.reponsePerdue = false
        s.lectureEnPanne = false
        t.relancer()
        assertEquals(2, t.service.etat().version)
        assertTrue(t.service.mettreAJour().getOrThrow())
        assertEquals(4, t.service.etat().version)
        assertEquals(1, t.service.verifierCle(cle.texte()).getOrThrow().contacts)
    }

    @Test fun remplacementEtConflit() = runBlocking {
        val s = Serveur()
        val ancien = Telephone(s, Appli(listOf(bob)))
        val cle1 = ancien.creer()
        val neuf = Telephone(s, Appli(listOf(carol)))
        val cle2 = neuf.service.nouvelleCle()
        assertEquals(Raison.DEJA_PRESENTE, raison(neuf.service.creer(cle2, cle2.texte())))
        assertNotNull(neuf.service.presente().getOrThrow())
        neuf.service.creer(cle2, cle2.texte(), remplacer = true).getOrThrow()
        assertEquals(2, neuf.service.etat().version)
        assertEquals(Raison.CLE_FAUSSE, raison(neuf.service.verifierCle(cle1.texte())))
        // L'ancien téléphone ne peut pas écraser la sauvegarde du nouveau.
        ancien.appli.contacts = emptyList()
        assertEquals(Raison.CONFLIT, raison(ancien.service.mettreAJour()))
        assertEquals(2L, s.doc!!.version)
    }

    @Test fun suppression() = runBlocking {
        val s = Serveur()
        val t = Telephone(s, Appli(listOf(bob)))
        val cle = t.creer()
        t.service.supprimer().getOrThrow()
        assertNull(s.doc!!.enveloppe)
        assertEquals(2L, s.doc!!.version)
        assertFalse(t.service.etat().active)
        assertNull(t.service.presente().getOrThrow())
        assertEquals(Raison.ABSENTE, raison(t.service.restaurer(cle.texte())))
        t.service.supprimer().getOrThrow() // sans effet
        assertEquals(2L, s.doc!!.version)
        t.creer()
        assertEquals(3, t.service.etat().version)
    }

    @Test fun telephoneNonAutoriseEtPanne() = runBlocking {
        val s = Serveur()
        val t = Telephone(s, Appli(listOf(bob)))
        val cle = t.creer()
        t.appli.raison = Raison.REMPLACE
        t.appli.contacts = emptyList()
        assertEquals(Raison.REMPLACE, raison(t.service.mettreAJour()))
        assertEquals(Raison.REMPLACE, raison(t.service.restaurer(cle.texte())))
        assertEquals(Raison.REMPLACE, raison(t.service.supprimer()))
        assertEquals(1, s.ecritures)
        t.appli.raison = null
        s.panne = true
        assertEquals(Raison.RESEAU, raison(t.service.mettreAJour()))
        assertEquals(Raison.RESEAU, raison(t.service.supprimer()))
        assertTrue("toujours active", t.service.etat().active)
        s.panne = false
        assertTrue(t.service.mettreAJour().getOrThrow())
    }

    @Test fun fusionAvecDesContactsDejaPresents() {
        val sauves = FusionSauvegarde.aSauver(listOf(bob, carol))
        // Bob déjà revenu avec une autre clé : celle d'ici est gardée, sans sceau, et signalée.
        val bobNeuf = Contact(bob.uid, "bob", ik(7), ak = "x")
        // Carol, bloquée, a redemandé avant la restauration : elle le redevient.
        val carolDemande = Contact(carol.uid, "carol", ikCarol, status = Contact.RECEIVED)
        val r = FusionSauvegarde.fusionner(listOf(bobNeuf, carolDemande), sauves)
        assertEquals(listOf(bob.uid), r.clesDifferentes)
        assertTrue(r.nouveaux.isEmpty())
        val b = r.aEcrire.first { it.uid == bob.uid }
        assertEquals(ik(7), b.ik)
        assertFalse(b.verified)
        assertEquals("x", b.ak)
        assertEquals("panda-paris", b.animal)
        assertTrue(r.aEcrire.first { it.uid == carol.uid }.blocked)
        // Une demande reçue, jamais acceptée, n'est pas un contact à sauver.
        assertTrue(FusionSauvegarde.aSauver(listOf(carolDemande)).isEmpty())
        // Alerte « clé changée » en cours : elle survit, sans sceau.
        val alerte = FusionSauvegarde.fusionner(emptyList(), FusionSauvegarde.aSauver(listOf(bob.copy(keyChanged = true)))).nouveaux.single()
        assertTrue(alerte.keyChanged)
        assertFalse(alerte.verified)
    }

    @Test fun contenuMalFormeEcarteOuRefuse() {
        val c = ContenuSauvegarde(
            animal = "../x", cercles = listOf(cercle, cercle, cercle.copy(id = "a/b")),
            contacts = FusionSauvegarde.aSauver(listOf(bob, bob.copy(uid = "a/b"), bob.copy(uid = "dave000001", ik = "AAAA"), carol.copy(animal = "../x"))),
        )
        val lu = ContenuSauvegarde.lire(c.octets())
        assertEquals("", lu.animal)
        assertEquals(setOf(bob.uid, carol.uid), lu.contacts.map { it.uid }.toSet())
        assertNull(lu.contacts.first { it.uid == carol.uid }.animal)
        assertEquals(listOf(cercle), lu.cercles)
        assertEquals(Raison.FORMAT, raison(runCatching { ContenuSauvegarde.lire(c.copy(f = 2).octets()) }))
        assertEquals(Raison.ALTEREE, raison(runCatching { ContenuSauvegarde.lire("{".toByteArray()) }))
    }
}
