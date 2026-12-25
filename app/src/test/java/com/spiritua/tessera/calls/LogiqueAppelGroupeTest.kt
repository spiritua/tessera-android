package com.spiritua.tessera.calls

import com.spiritua.tessera.calls.LogiqueAppelGroupe.Effet
import com.spiritua.tessera.calls.LogiqueAppelGroupe.Etape
import com.spiritua.tessera.calls.LogiqueAppelGroupe.Fin
import com.spiritua.tessera.calls.LogiqueAppelGroupe.Phase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.PriorityQueue
import java.util.Random

/** Plusieurs téléphones, un faux serveur qui ordonne les dépôts et un faux réseau pair à pair, en temps simulé. */
class LogiqueAppelGroupeTest {
    private val cid = "C".repeat(22)

    private inner class Monde(val uids: List<String>, graine: Long = 1) {
        val hasard = Random(graine)
        var now = 1_000_000L
        private var ordre = 0L
        private inner class Tache(val a: Long, val n: Long, val f: () -> Unit)
        private val taches = PriorityQueue<Tache>(compareBy<Tache> { it.a }.thenBy { it.n })
        val membres = uids.toMutableSet()
        val tels = uids.associateWith { Tel(it) }
        val depots = mutableMapOf<String, Int>()
        val coupes = mutableSetOf<Set<String>>()
        val horsLigne = mutableSetOf<String>()
        private var dernierAt = 0L
        private var ids = 0

        fun dans(ms: Long, f: () -> Unit) { taches += Tache(now + ms, ordre++, f) }
        fun avancer(ms: Long) {
            val fin = now + ms
            while (true) {
                val t = taches.peek()?.takeIf { it.a <= fin } ?: break
                taches.poll()
                now = t.a
                t.f()
            }
            now = fin
        }

        /** Dépôt au serveur : même ordre et même heure pour tous. */
        fun deposer(de: String, e: Effet.Envoyer, fini: (Boolean) -> Unit) {
            if (de in horsLigne) { dans(9_000) { fini(false) }; return }
            dans(100L + hasard.nextInt(400)) {
                if (de !in membres) { fini(false); return@dans }
                depots.merge(de, 1, Int::plus)
                val at = maxOf(now, dernierAt + 1).also { dernierAt = it }
                val lecteurs = membres.toList()
                dans(20L + hasard.nextInt(150)) { fini(true) }
                dans(200L + hasard.nextInt(200)) { tels.getValue(de).heure(e.signal.g, at) }
                for (u in lecteurs) if (u != de) dans(50L + hasard.nextInt(300)) {
                    tels.getValue(u).lire(de, e.signal.copy(l = e.liens[u]), at)
                }
            }
        }

        inner class Tel(val uid: String) {
            val l = LogiqueAppelGroupe({ uid }, { "id%020d".format(ids++) }, { c -> if (c == cid && uid in membres) membres - uid else null })
            var libre = true
            var eteint = false
            var sonneries = 0
            /** lid → dernier état local : offre faite, réponse posée. */
            val ouverts = mutableMapOf<String, String>()
            private val file = ArrayDeque<Triple<String, GroupeWire, Long>>()
            val s get() = l.session
            val phase get() = s?.phase ?: Phase.REPOS
            val relies get() = s?.liens?.values?.filter { it.etape == Etape.CONNECTE }?.map { it.uid }?.toSet().orEmpty()

            init { battre() }
            private fun battre() { dans(500) { if (!eteint) faire(l.tic(now)); battre() } }
            fun heure(g: String, at: Long) { if (!eteint) faire(l.heureServeur(g, at, now)) }
            fun lire(de: String, w: GroupeWire, at: Long) {
                if (uid in horsLigne) { file.addLast(Triple(de, w, at)); return }
                if (eteint) return
                val avant = phase
                faire(l.recevoir(cid, de, w, at, now - at, now, libre && now - at < 50_000))
                if (avant != Phase.SONNE && phase == Phase.SONNE) sonneries++
            }
            fun revenir() { horsLigne -= uid; while (file.isNotEmpty()) file.removeFirst().let { (d, w, a) -> lire(d, w, a) } }

            fun faire(effets: List<Effet>) {
                for (e in effets) when (e) {
                    is Effet.CreerOffre -> { ouverts[e.lid] = e.uid; dans(300L + hasard.nextInt(1_500)) { if (e.lid in ouverts) faire(l.pret(e.uid, LienWire(e.lid, "o", "o:" + e.lid), now)) } }
                    is Effet.CreerReponse -> {
                        assertEquals("o:" + e.lid, e.z)
                        ouverts[e.lid] = e.uid
                        dans(300L + hasard.nextInt(1_500)) { if (e.lid in ouverts) faire(l.pret(e.uid, LienWire(e.lid, "a", "a:" + e.lid, "0".repeat(64)), now)) }
                    }
                    is Effet.AppliquerReponse -> { assertEquals("a:" + e.lid, e.z); dans(200L + hasard.nextInt(300)) { relier(uid, e.uid, e.lid) } }
                    is Effet.Fermer -> {
                        ouverts.remove(e.lid)
                        if (e.adieu && setOf(uid, e.uid) !in coupes && uid !in horsLigne) dans(50) { tels[e.uid]?.let { t -> if (!t.eteint) t.faire(t.l.adieu(uid, e.lid, now)) } }
                    }
                    is Effet.Envoyer -> deposer(uid, e) { ok -> faire(l.envoiFini(e.lot, ok, now)) }
                }
            }
            fun lancer(video: Boolean = false) = faire(l.lancer(cid, video, now))
            fun rejoindre() = faire(l.rejoindre(cid, false, now))
            fun accepter() = faire(l.accepter(now))
            fun raccrocher() = faire(l.raccrocher(now))
        }

        private fun relier(a: String, b: String, lid: String) {
            if (setOf(a, b) in coupes || a in horsLigne || b in horsLigne) return
            for ((x, y) in listOf(a to b, b to a)) tels.getValue(x).let { t -> if (lid in t.ouverts && !t.eteint && lid in tels.getValue(y).ouverts) t.faire(t.l.connecte(y, lid, now)) }
        }

        /** Le réseau entre [a] et les autres tombe : chacun s'en aperçoit au bout de 8 s. */
        fun couperReseau(a: String) {
            horsLigne += a
            for (t in tels.values) for ((lid, autre) in t.ouverts.toMap()) if (t.uid == a || autre == a) dans(8_000) { if (!t.eteint) t.faire(t.l.coupe(autre, lid, now)) }
        }

        fun complet(vararg qui: String) {
            for (u in qui) {
                val t = tels.getValue(u)
                assertEquals("phase de $u, fin=${t.s?.fin}", Phase.ACTIF, t.phase)
                assertEquals("reliés à $u", qui.toSet() - u, t.relies)
                for (v in qui) if (v != u) assertEquals(t.s!!.liens.getValue(v).lid, tels.getValue(v).s!!.liens.getValue(u).lid)
            }
            assertEquals("un seul appel", 1, qui.map { tels.getValue(it).s!!.gid }.toSet().size)
        }
    }

    private operator fun Monde.get(u: String) = tels.getValue(u)
    private fun noms(n: Int) = (1..n).map { "u%02d".format(it) }

    @Test fun demarrerSonnerRejoindreQuitterFinir() {
        val m = Monde(noms(4))
        m["u02"].lancer()
        m.avancer(2_000)
        assertEquals(Phase.LANCEMENT, m["u02"].phase)
        for (u in listOf("u01", "u03", "u04")) assertEquals(Phase.SONNE, m[u].phase)
        m["u01"].accepter()
        m.avancer(8_000)
        m.complet("u01", "u02")
        m["u03"].accepter()
        m.avancer(8_000)
        m.complet("u01", "u02", "u03")
        // Refus : aucun dépôt, l'appel reste rejoignable et n'est pas « manqué ».
        m["u04"].raccrocher()
        assertEquals(Fin.REFUSE, m["u04"].s!!.fin)
        assertNull(m.depots["u04"])
        assertTrue(m["u04"].l.manques.isEmpty())
        m["u04"].l.oublier()
        assertEquals(setOf("u01", "u02", "u03"), m["u04"].l.enCours(m.now).single().participants.toSet())
        // En cours de route, bien après la sonnerie.
        m.avancer(120_000)
        m["u04"].rejoindre()
        m.avancer(8_000)
        m.complet("u01", "u02", "u03", "u04")
        m["u02"].raccrocher()
        m.avancer(2_000)
        m.complet("u01", "u03", "u04")
        m["u01"].raccrocher()
        m["u04"].raccrocher()
        m.avancer(2_000)
        assertEquals("il ne reste qu'une personne", Fin.SEUL, m["u03"].s!!.fin)
        m.avancer(1_000)
        for (u in m.uids) assertTrue(m[u].l.enCours(m.now).isEmpty())
    }

    @Test fun tousDecrochentEnMemeTemps() {
        repeat(150) { g ->
            val n = 2 + g % 7
            val m = Monde(noms(n), g.toLong())
            m.uids[g % n].let { m[it].lancer() }
            m.avancer(1_500)
            for (u in m.uids) if (m[u].phase == Phase.SONNE) m.dans(m.hasard.nextInt(3_000).toLong()) { m[u].accepter() }
            // Sans attendre aucun délai de secours (12 s au moins).
            m.avancer(11_500)
            m.complet(*m.uids.toTypedArray())
            assertTrue("dépôts ${m.depots}", m.depots.values.max() <= n + 2)
        }
    }

    @Test fun deuxAppelsEnMemeTempsFusionnent() {
        repeat(150) { g ->
            val n = 3 + g % 4
            val m = Monde(noms(n), 1_000L + g)
            val (a, b) = m.uids.shuffled(m.hasard)
            m.dans(m.hasard.nextInt(1_200).toLong()) { m[a].lancer() }
            m.dans(m.hasard.nextInt(1_200).toLong()) { m[b].lancer() }
            for (u in m.uids) if (u != a && u != b) m.dans(1_000L + m.hasard.nextInt(6_000)) { m[u].accepter() }
            m.avancer(90_000)
            val dedans = m.uids.filter { m[it].phase == Phase.ACTIF }
            assertTrue("$a et $b ensemble, dedans=$dedans (graine $g)", a in dedans && b in dedans)
            m.complet(*dedans.toTypedArray())
        }
    }

    @Test fun lancerRejointLAppelDejaEnCours() {
        val m = Monde(noms(3))
        m["u01"].lancer(); m.avancer(1_500); m["u02"].accepter(); m.avancer(8_000)
        m["u03"].raccrocher()
        m.avancer(200_000)
        m["u03"].lancer()
        m.avancer(8_000)
        m.complet("u01", "u02", "u03")
        assertEquals("pas de deuxième sonnerie", 1, m["u02"].sonneries)
    }

    @Test fun personneNeRepond() {
        val m = Monde(noms(3))
        m["u01"].lancer()
        m.avancer(50_000)
        assertEquals(Fin.PAS_DE_REPONSE, m["u01"].s!!.fin)
        for (u in listOf("u02", "u03")) {
            assertEquals(Fin.MANQUE, m[u].s!!.fin)
            assertEquals("u01", m[u].l.manques.single().par)
        }
    }

    @Test fun lanceurRaccrocheAvantReponse() {
        val m = Monde(noms(3))
        m["u01"].lancer(); m.avancer(3_000); m["u01"].raccrocher(); m.avancer(2_000)
        assertEquals(Fin.MANQUE, m["u02"].s!!.fin)
        assertEquals(1, m["u02"].l.manques.size)
    }

    @Test fun occupeAilleursNeSonnePas() {
        val m = Monde(noms(3))
        m["u03"].libre = false
        m["u01"].lancer(); m.avancer(1_500)
        assertEquals(Phase.REPOS, m["u03"].phase)
        assertEquals(1, m["u03"].l.manques.size)
        m["u02"].accepter(); m.avancer(8_000)
        // Son appel à deux terminé, il peut encore entrer.
        m["u03"].rejoindre(); m.avancer(8_000)
        m.complet("u01", "u02", "u03")
        assertTrue("plus manqué", m["u03"].l.manques.isEmpty())
    }

    @Test fun membreExcluEstCoupeAussitot() {
        val m = Monde(noms(4))
        m["u01"].lancer(); m.avancer(1_500)
        for (u in listOf("u02", "u03", "u04")) m[u].accepter()
        m.avancer(20_000)
        m.complet("u01", "u02", "u03", "u04")
        m.membres -= "u03"
        for (t in m.tels.values) t.faire(t.l.compositionChangee(m.now))
        assertEquals(Fin.EXCLU, m["u03"].s!!.fin)
        assertTrue(m["u03"].ouverts.isEmpty())
        m.complet("u01", "u02", "u04")
        // Il ne peut ni sonner ni revenir, même avec un signal bien formé.
        val avant = m["u01"].s!!.liens.keys.toSet()
        m["u01"].lire("u03", GroupeWire(m["u01"].s!!.gid, "in", l = LienWire("L".repeat(22), "o", "o:" + "L".repeat(22))), m.now)
        m["u01"].lire("u02", GroupeWire(m["u01"].s!!.gid, "in", p = listOf("u02", "u03", "u01")), m.now)
        assertEquals(avant, m["u01"].s!!.liens.keys.toSet())
    }

    @Test fun coupureReseauPuisReprise() {
        for (perdu in listOf("u01", "u03")) repeat(20) { g ->
            val m = Monde(noms(3), g.toLong())
            m["u02"].lancer(); m.avancer(1_500); m["u01"].accepter(); m["u03"].accepter(); m.avancer(20_000)
            m.complet("u01", "u02", "u03")
            m.couperReseau(perdu)
            m.avancer(20_000)
            m[perdu].revenir()
            m.avancer(90_000)
            m.complet("u01", "u02", "u03")
            assertTrue("quota ${m.depots}", m.depots.values.max() <= 14)
        }
    }

    @Test fun coupureDefinitive() {
        val m = Monde(noms(3))
        m["u01"].lancer(); m.avancer(1_500); m["u02"].accepter(); m["u03"].accepter(); m.avancer(20_000)
        m.couperReseau("u02")
        m.avancer(240_000)
        assertEquals(Fin.PERDU, m["u02"].s!!.fin)
        assertEquals(setOf("u03"), m["u01"].relies)
        assertEquals(Etape.ECHEC, m["u01"].s!!.liens.getValue("u02").etape)
    }

    @Test fun unePaireInjoignableNEmpechePasLesAutres() {
        val m = Monde(noms(3))
        m.coupes += setOf("u01", "u03")
        m["u02"].lancer(); m.avancer(1_500); m["u01"].accepter(); m["u03"].accepter()
        m.avancer(300_000)
        assertEquals(setOf("u01", "u03"), m["u02"].relies)
        assertEquals(setOf("u02"), m["u01"].relies)
        assertEquals(LogiqueAppelGroupe.Erreur.INJOIGNABLE, m["u01"].s!!.liens.getValue("u03").erreur)
        assertTrue("essais bornés ${m.depots}", m.depots.values.max() <= 14)
        // Le réseau s'arrange : nouvel essai demandé à l'écran.
        m.coupes.clear()
        m["u01"].faire(m["u01"].l.relancer(null, m.now))
        m.avancer(10_000)
        m.complet("u01", "u02", "u03")
    }

    @Test fun neufPersonnesHuitPlaces() {
        repeat(20) { g ->
            val m = Monde(noms(10), g.toLong())
            m["u05"].lancer(); m.avancer(1_500)
            for (u in m.uids) if (m[u].phase == Phase.SONNE) m.dans(m.hasard.nextInt(500).toLong()) { m[u].accepter() }
            m.avancer(120_000)
            val dedans = m.uids.filter { m[it].phase == Phase.ACTIF }
            assertEquals("dedans $dedans", GroupeSignal.MAX, dedans.size)
            m.complet(*dedans.toTypedArray())
            for (u in m.uids - dedans.toSet()) assertEquals(Fin.COMPLET, m[u].s!!.fin)
            assertTrue(m[(m.uids - dedans.toSet()).first()].l.enCours(m.now).single().complet)
        }
    }

    @Test fun appelLongResteVisibleEtTientLeQuota() {
        val m = Monde(noms(4))
        m["u04"].libre = false
        m["u01"].lancer(); m.avancer(1_500); m["u02"].accepter(); m["u03"].accepter(); m.avancer(20_000)
        val avant = m.depots.values.sum()
        m.avancer(3_600_000)
        m.complet("u01", "u02", "u03")
        assertEquals(1, m["u04"].l.enCours(m.now).size)
        val balises = m.depots.values.sum() - avant
        assertTrue("$balises balises en une heure", balises in 12..16)
        // Appli de u04 relancée (mémoire vide) : la balise suivante suffit.
        val neuf = LogiqueAppelGroupe({ "u04" }, { "x".repeat(22) }, { m.membres - "u04" })
        neuf.recevoir(cid, "u01", GroupeWire(m["u01"].s!!.gid, "in", p = listOf("u01", "u02", "u03")), m.now, 0, m.now, false)
        assertEquals(3, neuf.enCours(m.now).single().participants.size)
        assertEquals(3, neuf.rejoindre(cid, false, m.now).filterIsInstance<Effet.CreerOffre>().size)
    }

    @Test fun appelTousDisparusExpire() {
        val m = Monde(noms(3))
        m["u03"].libre = false
        m["u01"].lancer(); m.avancer(1_500); m["u02"].accepter(); m.avancer(20_000)
        m["u01"].eteint = true; m["u02"].eteint = true
        assertEquals(1, m["u03"].l.enCours(m.now).size)
        m.avancer(LogiqueAppelGroupe.EXPIRE_MS + 1_000)
        assertTrue(m["u03"].l.enCours(m.now).isEmpty())
    }

    @Test fun signauxRefuses() {
        val m = Monde(noms(3))
        val t = m["u01"]
        val g = "g".repeat(22)
        t.lire("intrus", GroupeWire(g, "ring"), m.now)
        t.lire("u02", GroupeWire("court", "ring"), m.now)
        t.lire("u02", GroupeWire(g, "autre"), m.now)
        t.lire("u02", GroupeWire(g, "ring", l = LienWire("L".repeat(22), "o", "z")), m.now)
        assertEquals(Phase.REPOS, t.phase)
        assertTrue(t.l.enCours(m.now).isEmpty())
        // Vieille sonnerie : appel manqué, téléphone muet.
        t.lire("u02", GroupeWire(g, "ring"), m.now - 60_000)
        assertEquals(Phase.REPOS, t.phase)
        assertEquals(1, t.l.manques.size)
        // Une réponse que je n'ai pas demandée, ou pour une autre connexion, ne fait rien.
        t.rejoindre()
        val offre = t.s!!.liens.getValue("u02")
        val faux = LienWire("F".repeat(22), "a", "a", "0".repeat(64))
        assertTrue(t.l.recevoir(cid, "u02", GroupeWire(g, "in", l = faux), m.now, 0, m.now, true).none { it is Effet.AppliquerReponse })
        assertTrue(t.l.recevoir(cid, "u03", GroupeWire(g, "in", l = faux.copy(i = offre.lid)), m.now, 0, m.now, true).none { it is Effet.AppliquerReponse })
    }

    @Test fun appelTardifNEmportePersonne() {
        val m = Monde(noms(4))
        m["u01"].lancer(); m.avancer(1_500); m["u02"].accepter(); m.avancer(100_000)
        val gid = m["u01"].s!!.gid
        // u03 n'a pas vu l'appel et en ouvre un autre, avec un identifiant plus petit.
        m["u01"].lire("u03", GroupeWire("0".repeat(22), "ring", p = listOf("u03")), m.now)
        assertEquals(gid, m["u01"].s!!.gid)
        // Un appel bien plus ancien, appris seulement maintenant, n'emporte personne non plus.
        m["u01"].lire("u04", GroupeWire("1".repeat(22), "in", p = listOf("u04")), m.now - 400_000)
        assertEquals(gid, m["u01"].s!!.gid)
        m.complet("u01", "u02")
    }

    @Test fun sonnerieJamaisPartie() {
        val m = Monde(noms(3))
        m.horsLigne += "u01"
        m["u01"].lancer(); m.avancer(10_000)
        assertEquals(Fin.IMPOSSIBLE, m["u01"].s!!.fin)
        assertNull(m.depots["u01"])
    }

    @Test fun accordRequisLaisseLeTempsDeRepondre() {
        val l = LogiqueAppelGroupe({ "u01" }, { "x".repeat(22) + System.nanoTime() }, { setOf("u02") })
        var now = 1L
        l.recevoir(cid, "u02", GroupeWire("g".repeat(22), "ring", p = listOf("u02")), 1, 0, now, true)
        val o = l.accepter(now).filterIsInstance<Effet.CreerOffre>().single()
        l.impossible("u02", o.lid, LogiqueAppelGroupe.Erreur.ACCORD_REQUIS, now)
        now += 30_000; l.tic(now)
        assertEquals(Phase.CONNEXION, l.session!!.phase)
        assertNotNull(l.relancer("u02", now).filterIsInstance<Effet.CreerOffre>().single())
        val o2 = l.session!!.liens.getValue("u02")
        l.impossible("u02", o2.lid, LogiqueAppelGroupe.Erreur.RELAIS_ABSENT, now)
        assertEquals(Fin.IMPOSSIBLE, l.session!!.fin)
        assertFalse("rien n'a été annoncé", l.session!!.annonce)
    }

    /**
     * Deux téléphones se proposent une connexion en même temps. Sans cette règle, chacun répond à l'offre de l'autre en
     * abandonnant la sienne : l'appel finit par se rétablir après un délai, ce que les essais simulés ne voient pas toujours.
     */
    @Test fun offresCroiseesUneSeuleGagne() {
        class Cote(val uid: String, val autre: String) {
            var n = 0
            val l = LogiqueAppelGroupe({ uid }, { (uid + "x".repeat(22)).take(19) + "%03d".format(n++) }, { setOf(autre) })
            /** Dans l'appel, une offre faite à l'autre ; [partie] : déjà déposée. Renvoie mon offre. */
            fun offrir(partie: Boolean): LienWire {
                l.recevoir(cid, autre, GroupeWire(G, "in", p = listOf(autre)), 1, 0, 0, false)
                val o = l.rejoindre(cid, false, 0).filterIsInstance<Effet.CreerOffre>().single()
                val w = LienWire(o.lid, "o", "o")
                if (partie) {
                    val e = l.pret(autre, w, 0).filterIsInstance<Effet.Envoyer>().single()
                    l.envoiFini(e.lot, true, 0)
                }
                assertEquals(if (partie) Etape.OFFERT else Etape.PREPARE_OFFRE, lien.etape)
                return w
            }
            val lien get() = l.session!!.liens.getValue(autre)
            fun lire(w: LienWire, now: Long) = l.recevoir(cid, autre, GroupeWire(G, "in", p = listOf(autre), l = w), 1, 0, now, false)
        }
        for (partie in listOf(false, true)) {
            val petit = Cote("u01", "u02"); val grand = Cote("u02", "u01")
            val offrePetit = petit.offrir(partie); val offreGrand = grand.offrir(partie)
            // Le plus petit garde son offre et n'y répond pas.
            assertTrue("offre partie=$partie", petit.lire(offreGrand, 1_000).isEmpty())
            assertEquals(offrePetit.i, petit.lien.lid)
            assertTrue(petit.lien.offrant)
            // Le plus grand ferme la sienne et répond.
            val effets = grand.lire(offrePetit, 1_000)
            assertEquals(listOf(offreGrand.i), effets.filterIsInstance<Effet.Fermer>().map { it.lid })
            assertEquals(offrePetit.i, effets.filterIsInstance<Effet.CreerReponse>().single().lid)
            assertEquals(Etape.PREPARE_REPONSE, grand.lien.etape)
        }
        // Mon offre est partie depuis longtemps : l'autre ne l'a pas eue, je réponds à la sienne.
        val petit = Cote("u01", "u02")
        petit.offrir(partie = true)
        val juste = LienWire("J".repeat(22), "o", "o")
        assertTrue(petit.lire(juste, LogiqueAppelGroupe.CROISEMENT_OFFRE_MS - 1).isEmpty())
        assertEquals(1, petit.lire(juste, LogiqueAppelGroupe.CROISEMENT_OFFRE_MS).filterIsInstance<Effet.CreerReponse>().size)
    }

    /** Attaque : un membre déclare présents des gens qui ne le sont pas, pour faire croire l'appel complet. */
    @Test fun fauxPresentsNePrennentAucunePlace() {
        val gens = noms(13)
        fun tel(uid: String) = LogiqueAppelGroupe({ uid }, object : () -> String { var n = 0; override fun invoke() = (uid + "x".repeat(22)).take(19) + "%03d".format(n++) }, { gens.toSet() - uid })
        val menteur = "u13"
        val faux = GroupeWire(G, "in", p = gens - "u01" - "u12")

        // Vu du dehors : rejoignable, et on entre.
        val dehors = tel("u12")
        dehors.recevoir(cid, menteur, faux, 1, 0, 0, false)
        dehors.recevoir(cid, "u11", GroupeWire(G, "in", p = listOf("u11")), 2, 0, 0, false)
        assertFalse(dehors.enCours(0).single().complet)
        val offres = dehors.rejoindre(cid, false, 0).filterIsInstance<Effet.CreerOffre>().map { it.uid }
        assertEquals(Phase.CONNEXION, dehors.session!!.phase)
        assertEquals("les vrais présents d'abord", setOf("u11", menteur), offres.take(2).toSet())
        assertTrue(offres.size <= GroupeSignal.MAX - 1)

        // Vu du dedans : les faux présents cèdent leur place à chaque vraie personne, jusqu'à 7.
        val dedans = tel("u01")
        dedans.lancer(cid, false, 0)
        val g = dedans.session!!.gid
        dedans.recevoir(cid, menteur, faux.copy(g = g), 2, 0, 0, false)
        assertTrue(dedans.session!!.liens.values.count { it.vivant } <= GroupeSignal.MAX - 1)
        val vrais = gens.subList(6, 12)
        for (u in vrais) {
            val o = LienWire((u + "o".repeat(22)).take(22), "o", "o")
            val e = dedans.recevoir(cid, u, GroupeWire(g, "in", p = listOf(u), l = o), 3, 0, 100, false)
            assertEquals("$u entre", o.i, e.filterIsInstance<Effet.CreerReponse>().single().lid)
        }
        assertEquals((vrais + menteur).toSet(), dedans.session!!.liens.filterValues { it.vivant }.keys)
        // Sept vraies personnes : la suivante n'en chasse aucune.
        val trop = LienWire("T".repeat(22), "o", "o")
        assertTrue(dedans.recevoir(cid, "u02", GroupeWire(g, "in", p = listOf("u02"), l = trop), 4, 0, 200, false).none { it is Effet.CreerReponse || it is Effet.Fermer })

        // Huit personnes qui se signalent elles-mêmes : là, c'est complet.
        val juste = tel("u12")
        for (i in 1..8) juste.recevoir(cid, "u%02d".format(i), GroupeWire(G, "in", p = listOf("u%02d".format(i))), i.toLong(), 0, 0, false)
        assertTrue(juste.enCours(0).single().complet)
    }

    private companion object { val G = "g".repeat(22) }
}
