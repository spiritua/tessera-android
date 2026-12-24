package com.spiritua.tessera.guetteur

import org.junit.Assert.*
import org.junit.Test

class VigieTest {
    private val m = Sensibilite.MOYENNE
    private fun v(tel: Float = 0f, vararg f: Float, ir: Boolean = false) = Vue(f.toList(), tel, ir)

    @Test fun monVisageSeulNeDeclencheRien() { val g = Vigie(); for (i in 0..20) assertNull(g.voir(v(0f, 0.95f), m, i * 100L)) }
    @Test fun uneSeuleImageNeSuffitPas() { val g = Vigie(); assertNull(g.voir(v(0.9f, 0.9f), m, 0)); assertNull(g.voir(v(0f, 0.9f), m, 100)) }
    @Test fun telephone() { val g = Vigie(); g.voir(v(0.6f), m, 0); assertEquals(Raison.TELEPHONE, g.voir(v(0.6f), m, 100)) }
    @Test fun deuxVisages() { val g = Vigie(); g.voir(v(0f, 0.9f, 0.6f), m, 0); assertEquals(Raison.VISAGE, g.voir(v(0f, 0.9f, 0.6f), m, 100)) }
    @Test fun infrarougeSeulNeVerrouillePas() { val g = Vigie(); for (i in 0..20) assertNull(g.voir(v(0f, 0.9f, ir = true), m, i * 100L)) }
    @Test fun infrarougeRendPlusSensible() { assertNull(Vigie().voir(v(0.36f), m, 0)); assertEquals(Raison.TELEPHONE, Vigie().voir(v(0.36f, ir = true), m, 0)) }
    @Test fun retourAuCalme() {
        val g = Vigie(); g.voir(v(0.9f), m, 0); g.voir(v(0.9f), m, 100)
        assertNotNull(g.voir(v(), m, 1000)); assertNull(g.voir(v(), m, 3000))
    }

    private fun image(point: Boolean, fond: Int = 20, taille: Int = 4): IntArray { val l = IntArray(320 * 240) { fond }; if (point) for (y in 0 until taille) for (x in 0 until taille) l[(120 + y) * 320 + 160 + x] = 255; return l }
    @Test fun pointQuiClignote() { val i = Infrarouge(); var vu = false; for (k in 0 until 10) vu = i.voir(image(k % 2 == 0), 320, 240); assertTrue(vu) }
    @Test fun lampeFixe() { val i = Infrarouge(); for (k in 0 until 12) assertFalse(i.voir(image(true), 320, 240)) }
    @Test fun grandeSurfaceOuPleinJour() {
        val a = Infrarouge(); val b = Infrarouge()
        for (k in 0 until 12) { assertFalse(a.voir(image(k % 2 == 0, taille = 60), 320, 240)); assertFalse(b.voir(image(k % 2 == 0, fond = 180), 320, 240)) }
    }
}
