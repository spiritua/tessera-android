package com.spiritua.tessera.fleurs

import android.app.Application
import com.spiritua.tessera.data.Contact
import com.spiritua.tessera.fleurs.ReglesFleurs.ANNEAU_MS
import com.spiritua.tessera.messaging.SealedContent
import com.spiritua.tessera.transport.Ids
import com.spiritua.tessera.transport.InboxItem
import com.spiritua.tessera.transport.LocalDemoTransport
import com.spiritua.tessera.transport.Schema
import com.spiritua.tessera.transport.Transport
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

/** Plusieurs téléphones reliés par un faux serveur : horloge avancée à la main, réseau coupé à volonté. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class FleursMoteurTest {
    private var now = 1_800_000_000_000L
    private val dir = Files.createTempDirectory("fleurs").toFile()
    private val blobs = HashMap<String, Pair<ByteArray, List<String>>>()
    private val tel = LinkedHashMap<String, Tel>()

    private inner class Tel(val uid: String, val decalage: Long = 0L) {
        val amis = LinkedHashMap<String, Contact>()
        val boite = ArrayList<Triple<String, SealedContent, Long>>()
        var reseau = true
        var envoyes = 0
        var disque: String? = null
        var verrouille = false
        val dossier = File(dir, uid)
        val canal = object : CanalFleurs {
            override fun moi() = uid
            override fun monNom() = uid.lowercase()
            override fun monAnimal() = "tigre-sport"
            override fun contact(uid: String) = amis[uid]
            override fun contacts() = amis.values.toList()
            override suspend fun envoyer(uid: String, content: SealedContent) = runCatching {
                check(reseau) { "hors ligne" }
                envoyes++
                tel.getValue(uid).boite += Triple(this@Tel.uid, content, now); Unit
            }
        }
        val transport = object : Transport by LocalDemoTransport() {
            override suspend fun uploadBlob(ciphertext: ByteArray, onProgress: (Int, Int) -> Unit, readers: List<String>): Result<String> = runCatching {
                check(reseau) { "hors ligne" }
                check(readers.size in 1..Schema.MAX_BLOB_READERS)
                Ids.random().also { blobs[it] = ciphertext to readers }
            }
            override suspend fun downloadBlob(blobId: String): Result<ByteArray> = runCatching {
                check(reseau) { "hors ligne" }
                val (ct, lecteurs) = blobs.getValue(blobId)
                check(uid in lecteurs) { "refusé" }
                ct
            }
        }
        var m = neuf()
        fun neuf() = FleursMoteur(canal, transport, { check(!verrouille) { "verrouillé" }; disque }, { disque = it }, FichiersFleurs(dossier), { now + decalage })
        fun relire() { boite.toList().also { boite.clear() }.forEach { (de, c, at) -> m.recevoir(InboxItem(Ids.random(), ByteArray(0), at, Schema.State.SEALED), de, c) } }
    }

    private fun tel(vararg uids: String): List<Tel> = uids.map { u -> Tel(u).also { tel[u] = it } }
    private fun amis(a: Tel, b: Tel) {
        a.amis[b.uid] = Contact(b.uid, b.uid.lowercase(), "ik", "ak")
        b.amis[a.uid] = Contact(a.uid, a.uid.lowercase(), "ik", "ak")
    }

    /** Laisse passer le délai d'annulation, puis fait circuler tout ce qui doit l'être. */
    private fun circuler(avance: Long = 6_000L) = runBlocking {
        repeat(4) { now += avance / 4; tel.values.forEach { it.m.travailler() }; tel.values.forEach { it.relire() } }
        tel.values.forEach { it.m.travailler() }
    }
    private fun photo(n: Int) = FleursMoteur.Brut.Photo(ByteArray(3_000) { (it + n).toByte() }, 10, 10)
    private fun poser(t: Tel, vararg a: Tel, texte: String = "", n: Int = 1) = runBlocking {
        repeat(n) { i -> t.m.poser(a.map { it.uid }, photo(i), texte).getOrThrow(); circuler() }
    }
    private fun Tel.anneau(o: Tel) = m.anneau(o.uid)
    private fun Tel.fleurs() = m.champ()

    @Test fun petalArrivesSealedAndOnlyForItsRing() = runBlocking {
        val (a, b, c) = tel("ALICE", "BOB", "CAROL"); amis(a, b); amis(a, c); amis(b, c)
        val clair = photo(7)
        a.m.poser(listOf("BOB", "CAROL"), clair, "  Le premier\ncafé ").getOrThrow()
        assertTrue("visible tout de suite, en attente", a.anneau(b).petales.single().enAttente)
        circuler()
        for (t in listOf(b, c)) {
            val p = t.anneau(a).petales.single()
            assertEquals("Le premier café", p.petale.texte)
            assertFalse(p.deMoi)
            assertArrayEquals(clair.jpeg, t.m.photo(p.petale))
        }
        assertTrue(b.anneau(c).petales.isEmpty())
        assertEquals("un seul dépôt chiffré", 1, blobs.size)
        assertFalse(blobs.values.single().first.toList().windowed(32).contains(clair.jpeg.take(32)))
        assertTrue("identifiants sans lien entre les deux Anneaux", b.anneau(a).petales[0].petale.id != c.anneau(a).petales[0].petale.id)
        assertEquals(1, a.anneau(b).petales.size)
    }

    @Test fun petalCanBeWithdrawnBeforeItLeaves() = runBlocking {
        val (a, b) = tel("ALICE", "BOB"); amis(a, b)
        val id = a.m.poser(listOf("BOB"), photo(1), "").getOrThrow()
        now += 3_000; a.m.travailler()
        assertTrue(a.m.annuler(id))
        circuler()
        assertTrue(a.anneau(b).petales.isEmpty() && b.anneau(a).petales.isEmpty() && blobs.isEmpty())
        assertEquals("aucun fichier ne reste", 0, a.dossier.listFiles().orEmpty().size)
        val autre = a.m.poser(listOf("BOB"), photo(1), "").getOrThrow()
        circuler()
        assertFalse("trop tard", a.m.annuler(autre))
    }

    @Test fun fullRingBloomsAtOnceAndNextOneOpens() {
        val (a, b) = tel("ALICE", "BOB"); amis(a, b)
        poser(a, b, n = 5); poser(b, a, n = 3)
        for ((t, o) in listOf(a to b, b to a)) {
            assertEquals(1, t.fleurs().size)
            assertEquals(8, t.fleurs()[0].petales.size)
            assertEquals(2, t.anneau(o).numero)
            assertTrue(t.anneau(o).petales.isEmpty())
        }
        assertEquals("même fleur des deux côtés", a.fleurs()[0].id, b.fleurs()[0].id)
        assertEquals(a.fleurs()[0].petales.map { it.petale.id }, b.fleurs()[0].petales.map { it.petale.id })
        poser(a, b)
        assertEquals(1, b.anneau(a).petales.size)
        assertEquals(2, b.anneau(a).numero)
    }

    @Test fun onePersonCanFillItAlone() {
        val (a, b) = tel("ALICE", "BOB"); amis(a, b)
        poser(a, b, n = 8)
        val f = a.fleurs().single()
        assertTrue(f.seule && f.decide)
        assertFalse(b.fleurs().single().decide)
        b.m.montrer(f.id); circuler()
        assertEquals("Bob n'a pas d'image : il ne décide pas", Accord.AUCUN, a.fleurs().single().accord)
        a.m.montrer(f.id); circuler()
        assertEquals(Accord.PUBLIQUE, a.fleurs().single().accord)
        assertEquals(Accord.PUBLIQUE, b.fleurs().single().accord)
    }

    @Test fun fourPetalsMakeAFlowerThreeDoNot() {
        val (a, b, c) = tel("ALICE", "BOB", "CAROL"); amis(a, b); amis(a, c)
        poser(a, b, n = 4); poser(a, c, n = 3)
        assertTrue(a.fleurs().isEmpty())
        circuler(ANNEAU_MS)
        assertEquals("BOB", a.fleurs().single().contact)
        assertEquals(4, b.fleurs().single().petales.size)
        assertTrue(c.fleurs().isEmpty())
        assertEquals(3, a.anneau(c).efface)
        assertEquals("un Anneau perdu ne compte pas", 1, a.anneau(c).numero)
        assertEquals(2, a.anneau(b).numero)
        circuler(ANNEAU_MS + 60_000)
        assertTrue(a.fleurs().isEmpty() && b.fleurs().isEmpty())
        tel.values.forEach { assertEquals("tout est effacé du téléphone", 0, it.dossier.listFiles().orEmpty().size) }
        assertEquals(2, a.anneau(b).numero)
    }

    @Test fun simultaneousPetalsEndInTheSameOrder() = runBlocking {
        val (a, b) = tel("ALICE", "BOB"); amis(a, b)
        poser(a, b, n = 7)
        // Les deux posent le 8e au même moment, sans se voir.
        a.m.poser(listOf("BOB"), photo(20), "a").getOrThrow(); b.m.poser(listOf("ALICE"), photo(21), "b").getOrThrow()
        now += 5_000; a.m.travailler(); now += 10; b.m.travailler()
        circuler()
        assertEquals(a.fleurs().map { it.id }, b.fleurs().map { it.id })
        assertEquals("a", b.fleurs().single().petales.last().petale.texte)
        assertEquals("b", a.anneau(b).petales.single().petale.texte)
        assertEquals("b", b.anneau(a).petales.single().petale.texte)
        assertEquals(2, a.anneau(b).numero); assertEquals(2, b.anneau(a).numero)
    }

    @Test fun wrongClockOnOnePhoneStillAgrees() {
        val a = Tel("ALICE").also { tel["ALICE"] = it }; val b = Tel("BOB", decalage = 45 * 60_000L).also { tel["BOB"] = it }; amis(a, b)
        poser(a, b, n = 3); poser(b, a, n = 3); poser(a, b, n = 2)
        assertEquals(1, a.fleurs().size); assertEquals(1, b.fleurs().size)
        assertEquals(a.fleurs()[0].id, b.fleurs()[0].id)
    }

    @Test fun publicNeedsBothAndReachesBothSetsOfContacts() {
        val (a, b, c, d) = tel("ALICE", "BOB", "CAROL", "DAN"); amis(a, b); amis(a, c); amis(b, d)
        poser(a, b, n = 4, texte = "coucou"); poser(b, a, n = 4)
        val id = a.fleurs().single().id
        a.m.montrer(id); circuler()
        assertEquals(Accord.ATTENTE_LUI, a.m.fleur(id)!!.accord)
        assertEquals(Accord.ATTENTE_MOI, b.m.fleur(id)!!.accord)
        assertTrue(c.fleurs().isEmpty())
        b.m.montrer(id); circuler()
        for (t in listOf(c, d)) {
            val f = t.fleurs().single()
            assertEquals(id, f.id)
            assertEquals(8, f.petales.size)
            assertEquals(listOf("@alice", "@bob"), f.gens.map { it.nom })
            assertFalse(f.decide)
            t.m.demander(listOf(id))
        }
        circuler()
        runBlocking { assertNotNull(c.m.photo(c.fleurs()[0].petales[0].petale)) }
        // Images rechiffrées : rien ne relie la fleur à l'Anneau, ni les comptes aux noms de code.
        assertFalse(c.disque!!.contains("ALICE\"") && c.disque!!.contains("\"de\":\"ALICE"))
        assertFalse(c.disque!!.contains("BOB"))
        assertEquals("ALICE", c.fleurs()[0].contact)
        // Remise en privé par l'un : elle disparaît chez tous les contacts.
        b.m.remettrePrivee(id); circuler()
        assertTrue(c.fleurs().isEmpty() && d.fleurs().isEmpty())
        assertEquals(Accord.AUCUN, a.m.fleur(id)!!.accord); assertEquals(Accord.AUCUN, b.m.fleur(id)!!.accord)
    }

    @Test fun refusalKeepsItPrivateUntilTheOtherChangesHisMind() {
        val (a, b, c) = tel("ALICE", "BOB", "CAROL"); amis(a, b); amis(a, c)
        poser(a, b, n = 4); poser(b, a, n = 4)
        val id = a.fleurs().single().id
        a.m.montrer(id); circuler(); b.m.refuser(id); circuler()
        assertEquals(Accord.REFUS, a.m.fleur(id)!!.accord)
        assertEquals(Accord.AUCUN, b.m.fleur(id)!!.accord)
        b.m.montrer(id); circuler()
        assertEquals(Accord.ATTENTE_MOI, a.m.fleur(id)!!.accord)
        assertTrue(c.fleurs().isEmpty())
    }

    private fun publique(): Pair<List<Tel>, String> {
        val l = tel("ALICE", "BOB", "CAROL", "DAN"); val (a, b, c, d) = l; amis(a, b); amis(a, c); amis(b, d)
        poser(a, b, n = 4); poser(b, a, n = 4)
        val id = a.fleurs().single().id
        a.m.commenter(id, "entre nous", null); circuler()
        a.m.montrer(id); circuler(); b.m.montrer(id); circuler()
        return l to id
    }
    private fun Tel.textes(id: String) = m.fleur(id)!!.commentaires.flatMap { f -> listOf(f.tete) + f.reponses }.map { it.c.texte }

    @Test fun firefliesAndCommentsTravelToEveryoneWhoSeesTheFlower() {
        val (l, id) = publique(); val (a, b, c, d) = l
        c.m.luciole(id); d.m.luciole(id); a.m.luciole(id); c.m.commenter(id, "Le pont !", null)
        circuler(40_000); circuler(40_000)
        for (t in l) assertEquals("lucioles chez ${t.uid}", 3, t.m.fleur(id)!!.lucioles)
        assertTrue(c.m.fleur(id)!!.maLuciole && !b.m.fleur(id)!!.maLuciole)
        assertEquals("ce qui a été écrit en privé y reste", listOf("Le pont !"), d.textes(id))
        assertEquals(listOf("entre nous", "Le pont !"), b.textes(id))
        assertTrue(b.m.fleur(id)!!.commentaires[0].tete.c.prive)
        d.m.commenter(id, "Moi aussi", d.m.fleur(id)!!.commentaires[0].tete.c.id)
        circuler(60_000); circuler(60_000)
        assertEquals("@DAN répond à Carol, qu'il ne connaît pas", "dan", c.m.fleur(id)!!.commentaires.single().reponses.single().c.nom)
        c.m.luciole(id); circuler(60_000); circuler(60_000)
        for (t in l) assertEquals(2, t.m.fleur(id)!!.lucioles)
        assertFalse("aucun identifiant de compte d'un inconnu", d.disque!!.contains("CAROL"))
    }

    @Test fun onlyAuthorsAndOwnersErase() {
        val (l, id) = publique(); val (a, b, c, d) = l
        c.m.commenter(id, "un", null); circuler(60_000); circuler(60_000)
        val com = d.m.fleur(id)!!.commentaires.single().tete.c.id
        assertNull(d.m.effacer(id, com))
        d.m.commenter(id, "deux", com); circuler(60_000); circuler(60_000)
        // Un client modifié qui tente d'effacer quand même.
        val faux = SealedContent(Ids.random(), FleursMoteur.KIND, sentAt = now, ext = """{"op":"effacer","fleur":"$id","com":"$com"}""")
        b.m.recevoir(InboxItem(Ids.random(), ByteArray(0), now, Schema.State.SEALED), "DAN", faux)
        circuler(60_000)
        assertTrue("un" in b.textes(id))
        val jeton = b.m.effacer(id, com)!!
        assertFalse("un" in b.textes(id))
        assertTrue(b.m.annuler(jeton)); circuler(60_000)
        assertTrue("un" in b.textes(id) && "un" in a.textes(id))
        b.m.effacer(id, com); circuler(60_000); circuler(60_000)
        for (t in l) { assertFalse(t.uid, "un" in t.textes(id)); assertTrue("la réponse garde sa place", "deux" in t.textes(id)) }
        assertTrue(c.m.fleur(id)!!.commentaires.single().tete.c.efface)
    }

    @Test fun reportHidesAndWarnsOwners() {
        val (l, id) = publique(); val (a, b, c, d) = l
        c.m.commenter(id, "méchant", null); circuler(60_000); circuler(60_000)
        val com = d.m.fleur(id)!!.commentaires.single().tete.c.id
        assertNull("Carol n'est pas un contact de Dan", d.m.signaler(id, com)); circuler(60_000)
        assertTrue(d.m.fleur(id)!!.commentaires.isEmpty())
        for (t in listOf(a, b)) assertTrue(t.m.fleur(id)!!.commentaires.first { it.tete.c.id == com }.tete.signale)
        assertFalse("l'auteur n'en sait rien", c.m.fleur(id)!!.commentaires.single().tete.signale)
        assertEquals("CAROL", a.m.signaler(id, com))
    }

    @Test fun strangersAndBlockedContactsAreIgnored() {
        val (a, b, c) = tel("ALICE", "BOB", "CAROL"); amis(a, b)
        c.amis["ALICE"] = Contact("ALICE", "alice", "ik", "ak")
        poser(c, a)
        assertTrue(a.m.etat.value.liens.isEmpty())
        a.amis["BOB"] = a.amis["BOB"]!!.copy(blocked = true)
        poser(b, a)
        assertTrue(a.m.etat.value.liens.isEmpty())
        assertTrue(runBlocking { a.m.poser(listOf("BOB"), photo(1), "") }.isFailure)
    }

    @Test fun malformedContentNeverBreaksAnything() {
        val (a, b) = tel("ALICE", "BOB"); amis(a, b)
        fun recu(ext: String) = a.m.recevoir(InboxItem(Ids.random(), ByteArray(0), now, Schema.State.SEALED), "BOB", SealedContent(Ids.random(), FleursMoteur.KIND, sentAt = now, ext = ext))
        val id = "A".repeat(22)
        for (e in listOf(
            "", "{", """{"op":"petale"}""", """{"op":"fleur","fleur":"$id","gens":[],"petales":[]}""", """{"op":"etat","fleur":"$id"}""",
            """{"op":"petale","petale":{"id":"../../x","de":"","at":0,"blob":"$id","cle":"AA==","nonce":"AA==","aad":"$id","taille":10}}""",
            """{"op":"petale","petale":{"id":"$id","de":"","at":0,"blob":"$id","cle":"!!","nonce":"AA==","aad":"$id","taille":999999999999}}""",
            """{"op":"inconnu","fleur":"$id"}""",
        )) assertFalse(recu(e))
        assertEquals(EtatFleurs(), a.m.etat.value.copy(jetons = ReglesFleurs.JETONS, jetonsLe = 0))
    }

    @Test fun offlineSendsLaterOnceAndRestartForgetsNothing() {
        val (a, b) = tel("ALICE", "BOB"); amis(a, b)
        a.reseau = false
        runBlocking { a.m.poser(listOf("BOB"), photo(1), "plus tard").getOrThrow() }
        circuler()
        assertTrue(a.anneau(b).petales.single().enAttente && b.anneau(a).petales.isEmpty())
        // Appli relancée, coffre encore fermé : rien n'est lu ni écrasé.
        val avant = a.disque
        a.verrouille = true; a.m = a.neuf(); circuler()
        assertEquals(avant, a.disque)
        a.verrouille = false; a.reseau = true; circuler(60_000); circuler(60_000)
        assertEquals("plus tard", b.anneau(a).petales.single().petale.texte)
        assertFalse(a.anneau(b).petales.single().enAttente)
    }

    @Test fun newsOfABusyFlowerStayWithinBudget() {
        val (a, b) = tel("ALICE", "BOB"); amis(a, b)
        val public = (1..30).map { Tel("AMI$it").also { t -> tel[t.uid] = t; amis(a, t) } }
        poser(a, b, n = 8)
        val id = a.fleurs().single().id
        a.m.montrer(id); circuler(60_000); circuler(60_000)
        assertTrue(public.all { it.fleurs().size == 1 })
        val avant = a.envoyes
        repeat(120) { i -> public[i % 30].m.luciole(id); circuler(60_000) }
        assertTrue("${a.envoyes - avant} envois en 2 h", a.envoyes - avant < 60 + 30 + 120 + 40)
        circuler(6 * 3_600_000L); circuler(60_000)
        assertEquals(public.map { it.m.fleur(id)!!.lucioles }.toSet(), setOf(a.m.fleur(id)!!.lucioles))
    }

    @Test fun newsAlwaysFitInOneEnvelope() {
        val (a, _) = tel("ALICE", "BOB")
        val c = (1..200).map { Commentaire(Ids.random(), null, Ids.random(), "n\"$it", "", "\"\\".repeat(150), it.toLong()) }
        val w = a.m.nouvelles(Fleur("F".repeat(22), lien = "BOB", commentaires = c), "BOB")
        val gardes = w.commentaires!!
        assertTrue(gardes.isNotEmpty() && gardes.size < 200)
        assertEquals("les plus récents", c.last().id, gardes.last().id)
    }
}
