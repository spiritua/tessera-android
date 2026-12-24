package com.spiritua.tessera.calls

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64
import java.util.zip.Deflater

class GroupeSignalTest {
    private val g = "G".repeat(22)

    @Test fun sdpAllerRetour() {
        val sdp = "v=0\r\n" + (0 until 200).joinToString("") { "a=rtpmap:$it VP8/90000\r\n" } + "é"
        val z = GroupeSignal.serrer(sdp)
        assertTrue(z.length < sdp.length / 3)
        assertEquals(sdp, GroupeSignal.desserrer(z))
    }

    @Test fun sdpAbimeOuBombeRefuse() {
        assertNull(GroupeSignal.desserrer("pas du base64 !"))
        assertNull(GroupeSignal.desserrer(Base64.getEncoder().encodeToString(ByteArray(40) { 0x55 })))
        val z = GroupeSignal.serrer("v=0\r\na=mid:0\r\n".repeat(20))
        assertNull("tronqué", GroupeSignal.desserrer(Base64.getEncoder().encodeToString(Base64.getDecoder().decode(z).copyOf(10))))
        val d = Deflater(9, true).apply { setInput(ByteArray(5_000_000)); finish() }
        val buf = ByteArray(20_000)
        val bombe = Base64.getEncoder().encodeToString(buf.copyOf(d.deflate(buf)))
        assertTrue(bombe.length < 32_000)
        assertNull(GroupeSignal.desserrer(bombe))
    }

    @Test fun formeDesSignaux() {
        val o = LienWire("L".repeat(22), "o", "z")
        assertTrue(GroupeSignal.valide(GroupeWire(g, "ring", p = listOf("a"))))
        assertTrue(GroupeSignal.valide(GroupeWire(g, "in", l = o)))
        assertTrue(GroupeSignal.valide(GroupeWire(g, "in", l = o.copy(t = "a", h = "0".repeat(64)))))
        assertFalse("réponse sans l'empreinte de l'offre", GroupeSignal.valide(GroupeWire(g, "in", l = o.copy(t = "a"))))
        assertFalse(GroupeSignal.valide(GroupeWire(g, "in", l = o.copy(t = "a", h = "zz"))))
        assertFalse(GroupeSignal.valide(GroupeWire(g, "in", l = o.copy(z = "z".repeat(40_000)))))
        assertFalse(GroupeSignal.valide(GroupeWire(g, "in", p = List(14) { "u$it" })))
        assertFalse(GroupeSignal.valide(GroupeWire(g, "in", q = g)))
        assertFalse(GroupeSignal.valide(GroupeWire(g, "out", l = o)))
    }

    /** Une adresse IP n'est jamais montrée sans relais ni accord. */
    @Test fun planDeConnexion() {
        val r = listOf(ServeurIce(listOf("turn:x:3478"), "u", "p"))
        fun p(relais: Boolean, toujours: Boolean, contact: Boolean, accord: Boolean) =
            PlanLien.pour(if (relais) r else emptyList(), toujours, contact, accord)
        for (contact in listOf(true, false)) for (accord in listOf(true, false)) {
            assertTrue((p(true, true, contact, accord) as PlanLien.Ouvert).plan.relaisSeulement)
            assertEquals("l'accord ne passe pas devant « toujours relayer »", PlanLien.SansRelais, p(false, true, contact, accord))
        }
        assertFalse((p(true, false, true, false) as PlanLien.Ouvert).plan.relaisSeulement)
        assertFalse((p(false, false, true, false) as PlanLien.Ouvert).plan.relaisSeulement)
        assertTrue("inconnu : relais d'office", (p(true, false, false, false) as PlanLien.Ouvert).plan.relaisSeulement)
        assertTrue("même après accord", (p(true, false, false, true) as PlanLien.Ouvert).plan.relaisSeulement)
        assertEquals(PlanLien.AccordRequis, p(false, false, false, false))
        assertFalse((p(false, false, false, true) as PlanLien.Ouvert).plan.relaisSeulement)
    }

    /** La limite de participants vient de là : à 8 le débit montant tient, à 9 il déborde avec l'image la plus petite. */
    @Test fun limiteDeParticipants() {
        for (n in 2..GroupeSignal.MAX - 1) assertTrue("$n autres : ${QualiteGroupe.montantKbps(n)}", QualiteGroupe.montantKbps(n) <= QualiteGroupe.BUDGET_MONTANT_KBPS)
        assertTrue(QualiteGroupe.montantKbps(GroupeSignal.MAX) > QualiteGroupe.BUDGET_MONTANT_KBPS)
        // Pixels encodés par seconde, toutes copies comprises : jamais plus qu'un appel à deux.
        fun pixels(n: Int) = QualiteGroupe.pour(n).let { n.toLong() * it.largeur * it.hauteur * it.ips }
        for (n in 2..GroupeSignal.MAX - 1) assertTrue(pixels(n) <= pixels(1))
    }

    @Test fun parole() {
        val d = DetecteurParole()
        d.mesurer(0.0, 0.0, 0); assertFalse(d.parle)
        d.mesurer(0.01, 0.4, 400); assertTrue(d.parle); assertEquals(0.158f, d.niveau, 0.01f)
        d.mesurer(0.01, 0.8, 800); assertTrue("court silence", d.parle); assertEquals(0f, d.niveau, 0f)
        d.mesurer(0.01, 1.2, 1_200); assertFalse(d.parle)
        d.mesurer(0.01001, 1.6, 1_600); assertFalse("souffle", d.parle)
        d.mesurer(0.03, 2.0, 2_000); assertTrue(d.parle)
        d.silence(); assertFalse(d.parle)
    }
}
