package com.spiritua.tessera.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class EssaimRulesTest {

    @Test fun dorée_rare_et_au_plus_une_par_jour() {
        var golden = 0
        var sends = 0
        for (day in 20_000L until 20_400L) {
            var used = false
            var today = 0
            for (i in 0 until 40) {
                sends++
                if (EssaimRules.isGolden(0x5EED1234L, day, i, used)) { golden++; today++; used = true }
            }
            assertTrue("jamais plus d'une luciole dorée par jour", today <= 1)
        }
        val rate = golden.toDouble() / sends
        // un envoi sur quarante, plafonné à une par jour : entre 1/80 et 1/30
        assertTrue("taux $rate", rate in (1.0 / 80)..(1.0 / 30))
    }

    @Test fun dorée_deterministe() {
        for (i in 0 until 200) {
            assertEquals(EssaimRules.isGolden(42L, 20_445L, i, false), EssaimRules.isGolden(42L, 20_445L, i, false))
        }
        assertFalse(EssaimRules.isGolden(42L, 20_445L, 3, goldAlreadyToday = true))
    }

    @Test fun une_luciole_par_jour_et_seulement_s_il_y_a_echange() {
        assertTrue(EssaimRules.earnsLuciole(lastEarnedDay = 10L, today = 11L, peerWroteRecently = true))
        assertFalse(EssaimRules.earnsLuciole(lastEarnedDay = 11L, today = 11L, peerWroteRecently = true))
        assertFalse(EssaimRules.earnsLuciole(lastEarnedDay = 10L, today = 11L, peerWroteRecently = false))
    }

    @Test fun jour_local() {
        val paris = TimeZone.getTimeZone("Europe/Paris")
        // 23/12/2026 23 h 30 à Paris (22 h 30 UTC) et 00 h 30 le lendemain : deux jours différents
        val a = 1_798_065_000_000L
        assertEquals(EssaimRules.dayIndex(a, paris) + 1, EssaimRules.dayIndex(a + 3_600_000L, paris))
    }
}
