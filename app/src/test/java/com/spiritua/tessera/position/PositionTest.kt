package com.spiritua.tessera.position

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale

class PositionTest {
    @Test fun `coordonnees invalides refusees`() {
        for ((a, o) in listOf(90.1 to 0.0, -90.1 to 0.0, 0.0 to 180.1, 0.0 to -180.1, Double.NaN to 0.0, 0.0 to Double.NaN, Double.POSITIVE_INFINITY to 0.0)) {
            assertNull("$a,$o", Position.creer(a, o))
        }
        for (s in listOf(
            "", "geo:", "geo:48.85661", "geo:48.85661,2.35222?q=http://x", "geo:48.85661,2.35222;u=-1", "GEO:48.85661,2.35222", "geo:48.85661,2.35222\n",
            " geo:48.85661,2.35222", "geo:91.00000,2.35222", "geo:48.85661,181.00000", "geo:NaN,NaN", "geo:1e5,2.35222", "http://48.85661,2.35222", "geo:٤٨.٨٥٦٦١,2.35222",
        )) assertNull(s, Position.lire(s))
    }

    @Test fun `aller retour, quelle que soit la langue du telephone`() {
        val avant = Locale.getDefault()
        try {
            for (l in listOf(Locale.FRANCE, Locale.forLanguageTag("ar-EG"))) {
                Locale.setDefault(l)
                val p = Position.creer(-33.8567844, 151.2152967, 8)!!
                assertEquals("geo:-33.85678,151.21530;u=8", p.geo())
                assertEquals(p, Position.lire(p.geo()))
                assertEquals("geo:-33.85678,151.21530?q=-33.85678,151.21530", p.lienCarte())
                assertFalse("jamais dans un journal", p.toString().contains("33"))
            }
        } finally {
            Locale.setDefault(avant)
        }
    }

    @Test fun `jamais de position en arriere plan`() {
        val m = listOf("src/main/AndroidManifest.xml", "app/src/main/AndroidManifest.xml").map(::File).first { it.exists() }.readText()
        assertFalse(m.contains("uses-permission android:name=\"android.permission.ACCESS_BACKGROUND_LOCATION\""))
        assertFalse(m.contains("FOREGROUND_SERVICE_LOCATION"))
        assertTrue(m.contains("ACCESS_COARSE_LOCATION"))
    }
}
