package com.spiritua.tessera.ui.components

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Le cercle bascule le mode ; un défilement, un trait ou un gribouillis ne doivent jamais le faire. */
class GesteCercleTest {
    private fun arc(tours: Float, rx: Float = 200f, ry: Float = 200f, sens: Int = 1, depart: Float = 0f) = (0..60).map {
        val a = depart + sens * it / 60f * tours * 2 * PI.toFloat()
        Offset(500f + rx * cos(a), 900f + ry * sin(a))
    }

    @Test fun cerclesAcceptes() {
        for (s in listOf(1, -1)) for (d in listOf(0f, 1f, 2.5f, 4f)) assertTrue(GesteCercle.estCercle(arc(1f, sens = s, depart = d), 160f))
        assertTrue("ovale", GesteCercle.estCercle(arc(1f, 150f, 260f), 160f))
        assertTrue("presque fermé", GesteCercle.estCercle(arc(0.92f), 160f))
        assertTrue(abs(GesteCercle.courbure(arc(1f))) > 5f)
    }

    @Test fun gestesRefuses() {
        assertFalse("demi-cercle", GesteCercle.estCercle(arc(0.5f), 160f))
        assertFalse("trop petit", GesteCercle.estCercle(arc(1f, 60f, 60f), 160f))
        assertFalse("spirale longue", GesteCercle.estCercle(arc(2.5f), 160f))
        val defilement = (0..60).map { Offset(500f + (it % 3), 300f + it * 20f) }
        assertFalse(GesteCercle.estCercle(defilement, 160f))
        val zigzag = (0..60).map { Offset(if (it % 2 == 0) 300f else 700f, 500f + it * 8f) }
        assertFalse(GesteCercle.estCercle(zigzag, 160f))
        val huit = (0..60).map { val a = it / 60f * 2 * PI.toFloat(); Offset(500f + 200f * sin(a), 900f + 200f * sin(2 * a)) }
        assertFalse(GesteCercle.estCercle(huit, 160f))
        val vaEtVient = (0..60).map { Offset(500f, 900f + 300f * sin(it / 60f * 2 * PI.toFloat())) }
        assertTrue(abs(GesteCercle.courbure(vaEtVient)) < 6.4f)
        assertFalse(GesteCercle.estCercle(vaEtVient, 160f))
    }
}
