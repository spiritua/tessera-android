package com.spiritua.tessera.circles

import com.spiritua.tessera.circles.LectureMessages.Companion.LIMITE
import com.spiritua.tessera.circles.LectureMessages.Page
import com.spiritua.tessera.circles.LectureMessages.Repere
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Un faux Firestore : même tri (heure puis identifiant), même borne de 200, mêmes documents facturés. */
class LectureMessagesTest {
    private class Doc(val at: Repere)

    private inner class Serveur(var now: Long = 100 * H) {
        val docs = MutableStateFlow<List<Doc>>(emptyList())
        /** Documents facturés : chaque écoute paie ceux qu'elle montre pour la première fois. */
        var lus = 0
        var ecoutes = 0
        var plusGrande = 0
        val coupures = MutableStateFlow(0)
        val pauses = mutableListOf<Long>()
        private var n = 0

        fun deposer(ms: Long, nanos: Int = 0, id: String = "m%06d".format(n++)): String {
            docs.value = (docs.value + Doc(Repere(ms / 1000, (ms % 1000).toInt() * 1_000_000 + nanos, id))).sortedWith(ORDRE)
            return id
        }

        fun ecouter(depuis: Long, apres: Repere?): Flow<Page> = flow {
            ecoutes++
            // Règle : une liste plus large que 24 h est refusée.
            if (depuis < now - 24 * H) throw IllegalStateException("PERMISSION_DENIED")
            val coupure = coupures.value
            val payes = HashSet<String>()
            val signal = kotlinx.coroutines.flow.combine(docs, coupures) { d, c -> d to c }
            signal.collect { (tous, c) ->
                if (c != coupure) throw IllegalStateException("UNAVAILABLE")
                val vus = tous.filter { it.at.ms > depuis && (apres == null || ORDRE.compare(it, Doc(apres)) > 0) }.take(LIMITE)
                vus.forEach { if (payes.add(it.at.id)) lus++ }
                plusGrande = maxOf(plusGrande, vus.size)
                emit(Page(vus.map { ServerCircleMsg(it.at.id, ByteArray(0), emptyList(), 0, it.at.ms) }, vus.lastOrNull()?.at, vus.size >= LIMITE))
            }
        }.conflate()
    }

    /** Un téléphone : ce qu'il a reçu, dans l'ordre de la première apparition. */
    private class Tel(val recus: LinkedHashSet<String> = LinkedHashSet(), var curseur: Long = 0)

    private fun CoroutineScope.brancher(s: Serveur, t: Tel): Job = launch {
        LectureMessages(s::ecouter, { s.now }, { s.pauses += it; yield() }).suivre(t.curseur, FENETRE).collect { l ->
            l.sortedBy { it.at }.forEach { t.recus += it.id }
            l.maxOfOrNull { it.at }?.let { if (it > t.curseur) t.curseur = it }
        }
    }

    private suspend fun calme() = repeat(400) { yield() }

    @Test fun plusDe200EnAttente() = runBlocking {
        val s = Serveur()
        val attendus = (0 until 950).map { s.deposer(s.now - 5 * H + it * 10_000L) }
        val t = Tel()
        val j = brancher(s, t)
        calme()
        assertEquals("tous, dans l'ordre", attendus, t.recus.toList())
        assertEquals("chacun lu une fois", 950, s.lus)
        val dernier = s.deposer(s.now)
        calme()
        assertTrue("le plus récent arrive aussitôt", dernier in t.recus)
        assertEquals(951, s.lus)
        assertTrue("lecture bornée", s.plusGrande <= LIMITE)
        j.cancelAndJoin()
    }

    /** Attaque : un membre noie le Cercle, dans son quota (60 par 10 min, 600 par jour). Les autres doivent rester lisibles. */
    private fun inondation(depots: Int, enLigne: Boolean) = runBlocking {
        val s = Serveur()
        val t = Tel()
        var j = if (enLigne) brancher(s, t) else null
        val honnetes = mutableListOf<String>()
        repeat(depots) { i ->
            if (i % 60 == 0) s.now += 600_000
            s.now += 50
            s.deposer(s.now, id = "attaque%04d".format(i))
            // Un message honnête au milieu, à la même heure exacte que l'un des siens.
            if (i % 50 == 25) honnetes += s.deposer(s.now)
            if (enLigne) repeat(12) { yield() }
        }
        s.now += 1_000
        honnetes += s.deposer(s.now)
        if (j == null) j = brancher(s, t)
        calme()
        assertTrue("honnêtes reçus", t.recus.containsAll(honnetes))
        assertEquals(depots + honnetes.size, t.recus.size)
        val total = depots + honnetes.size
        // En direct, chaque renouvellement (tous les 200) relit au plus les 30 dernières secondes : une rafale de 60 et les honnêtes.
        assertTrue("lus ${s.lus} pour $total", s.lus <= total + (total / LIMITE + 1) * 63)
        assertTrue(s.plusGrande <= LIMITE)
        // Puis en direct : le suivant arrive, pour une seule lecture.
        val lus = s.lus
        s.now += 60_000
        val apres = s.deposer(s.now)
        calme()
        assertTrue(apres in t.recus)
        assertTrue(s.lus - lus <= 1 + 63)
        j.cancelAndJoin()
        // Rouvrir ne refait pas payer l'inondation.
        val avant = s.lus
        s.now += 60_000
        brancher(s, t).let { calme(); it.cancelAndJoin() }
        assertTrue("relus ${s.lus - avant}", s.lus - avant <= 1)
    }

    @Test fun inondationDe200ParUnSeulMembre() { inondation(200, enLigne = false); inondation(200, enLigne = true) }

    @Test fun inondationDe600ParUnSeulMembre() { inondation(600, enLigne = false); inondation(600, enLigne = true) }

    @Test fun enDirectSansToutRelire() = runBlocking {
        val s = Serveur()
        val t = Tel()
        val j = brancher(s, t)
        val attendus = (0 until 1_000).map { s.now += 5_000; s.deposer(s.now).also { repeat(12) { yield() } } }
        calme()
        assertEquals(attendus, t.recus.toList())
        assertTrue("5 renouvellements, 6 messages de recul au plus chacun : ${s.lus}", s.lus <= 1_000 + 6 * 7)
        j.cancelAndJoin()
    }

    @Test fun rouvrirApresUneLongueAbsence() = runBlocking {
        val s = Serveur()
        val t = Tel()
        val avant = (0 until 300).map { s.deposer(s.now - 2 * H + it * 1_000L) }
        brancher(s, t).let { calme(); it.cancelAndJoin() }
        assertEquals(avant, t.recus.toList())
        val lus = s.lus
        val apres = (0 until 700).map { s.now += 60_000; s.deposer(s.now) }
        val j = brancher(s, t)
        calme()
        assertEquals(avant + apres, t.recus.toList())
        assertTrue("les anciens ne sont pas relus, sauf 30 s de recul", s.lus - lus <= 700 + 30)
        j.cancelAndJoin()
        // Trois jours plus tard : le repère est plus vieux que ce que les règles laissent lire.
        s.now += 72 * H
        val neufs = (0 until 450).map { s.deposer(s.now - 20 * H + it * 100_000L) }
        val k = brancher(s, t)
        calme()
        assertEquals(avant + apres + neufs, t.recus.toList())
        assertTrue("aucun refus", s.pauses.isEmpty())
        k.cancelAndJoin()
    }

    @Test fun memeHeureServeur() = runBlocking {
        for (recent in listOf(false, true)) {
            val s = Serveur()
            val heure = if (recent) s.now else s.now - H
            val attendus = (0 until 650).map { s.deposer(heure) }.toSet()
            val t = Tel()
            val j = brancher(s, t)
            calme()
            assertEquals(attendus, t.recus.toSet())
            // Un message de plus à la même heure exacte, au milieu de l'ordre des identifiants déjà lus ou à la fin.
            val fin = s.deposer(heure)
            calme()
            assertTrue(fin in t.recus)
            assertTrue("pas de boucle : ${s.ecoutes}", s.ecoutes <= 8)
            j.cancelAndJoin()
        }
    }

    @Test fun depotSimultaneVisibleUnPeuPlusTard() = runBlocking {
        val s = Serveur()
        val t = Tel()
        val j = brancher(s, t)
        repeat(LIMITE) { s.now += 1_000; s.deposer(s.now); repeat(12) { yield() } }
        calme()
        assertEquals("l'écoute vient d'être renouvelée", 2, s.ecoutes)
        val tardif = s.deposer(s.now - 2_500)
        calme()
        assertTrue(tardif in t.recus)
        j.cancelAndJoin()
    }

    @Test fun coupureReprendAuMemeEndroit() = runBlocking {
        val s = Serveur()
        val t = Tel()
        val a = (0 until 150).map { s.deposer(s.now - H + it * 10_000L) }
        val j = brancher(s, t)
        calme()
        // L'appli reste ouverte 30 h : le départ de la première écoute serait refusé par les règles.
        s.now += 30 * H
        val b = (0 until 500).map { s.deposer(s.now - 6 * H + it * 30_000L) }
        s.coupures.value++
        calme()
        assertEquals(a + b, t.recus.toList())
        // Deuxième coupure, sans rien de neuf : ni relecture complète, ni attente allongée.
        val lus = s.lus
        s.coupures.value++
        calme()
        assertTrue("relus : ${s.lus - lus}", s.lus - lus <= 2)
        assertEquals(listOf(LectureMessages.PAUSE_MS, LectureMessages.PAUSE_MS), s.pauses)
        j.cancelAndJoin()
    }

    @Test fun refusDurableEspaceLesEssais() = runBlocking {
        val pauses = mutableListOf<Long>()
        val l = LectureMessages({ _, _ -> flow { throw IllegalStateException("PERMISSION_DENIED") } }, { 0L }, { pauses += it; if (pauses.size == 9) throw kotlinx.coroutines.CancellationException() ; yield() })
        runCatching { l.suivre(0, FENETRE).collect { } }
        assertEquals(listOf(5L, 10L, 20L, 40L, 80L, 160L, 300L, 300L, 300L).map { it * 1_000 }, pauses)
    }

    private companion object {
        const val H = 3_600_000L
        const val FENETRE = 23 * H + 45 * 60_000
        val ORDRE = compareBy<Doc>({ it.at.secondes }, { it.at.nanos }, { it.at.id })
    }
}
