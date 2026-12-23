package com.spiritua.tessera.ui.capture

import com.spiritua.tessera.ui.components.SkyMath
import com.spiritua.tessera.ui.components.SkyMoment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

/** Ciel vivant : Lune, lucioles (5 à 9, jamais au-delà de 1,2 Hz), heures du jour. */
class SkyMathTest {

    @Test fun moonPhaseKnownDates() {
        // Pleine Lune du 24 déc. 2026 (≈ 14,8 j après la nouvelle Lune du 9 déc.) : éclairage proche de 1.
        val full = SkyMath.moonAge(1_798_070_400_000L) // 24/12/2026, 00 h UTC
        assertTrue("âge $full", full in 13.5f..16f)
        assertTrue(SkyMath.illumination(full) > 0.95f)
        assertEquals(0f, SkyMath.illumination(0f), 1e-4f)
    }

    @Test fun fireflyCountAndFrequency() {
        for (seed in 0L until 200L) {
            for (age in listOf(0f, 7f, 14.7f, 22f)) {
                val m = SkyMoment(23f, 100, age, seed)
                val flies = SkyMath.fireflies(m)
                assertTrue(flies.size in 5..9)
                flies.forEach { assertTrue("${it.hz} Hz", it.hz in 0.4f..1.2f) }
            }
        }
    }

    @Test fun sameDaySameSky() {
        val tz = TimeZone.getTimeZone("Europe/Paris")
        val a = SkyMath.now(7L, 1_798_000_000_000L, tz)
        val b = SkyMath.now(7L, 1_798_000_000_000L + 3_600_000L, tz)
        assertEquals(a.seed, b.seed)
        assertTrue(SkyMath.now(8L, 1_798_000_000_000L, tz).seed != a.seed)
    }

    @Test fun dayPhases() {
        val doy = 357 // décembre : coucher vers 17 h
        val dusk = SkyMath.weights(17.3f, doy)
        assertTrue("crépuscule ${dusk.toList()}", dusk[0] > 0.5f)
        val night = SkyMath.weights(23f, doy)
        assertTrue(night.all { it == 0f })
        val dawn = SkyMath.weights(8.4f, doy)
        assertTrue("aube ${dawn.toList()}", dawn[1] > 0.4f)
        val noon = SkyMath.weights(13f, doy)
        assertTrue(noon[2] > 0.9f)
    }

    @Test fun flashStaysInRange() {
        val f = SkyMath.fireflies(SkyMoment(23f, 100, 3f, 1L)).first()
        for (t in 0L..5_000L step 17L) assertTrue(SkyMath.flash(f, t) in 0.2f..1f)
    }
}
