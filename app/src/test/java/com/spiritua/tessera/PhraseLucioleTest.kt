package com.spiritua.tessera

import com.spiritua.tessera.notify.Notifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class PhraseLucioleTest {
    @Test fun `une phrase existe a toute heure`() {
        for (h in 0..23) for (t in -5..20) assertNotEquals(0, Notifier.phraseLuciole(h, t))
    }

    @Test fun `le matin et la nuit ont leurs phrases`() {
        assertEquals(R.string.notif_luciole_matin, Notifier.phraseLuciole(7, 0))
        assertEquals(R.string.notif_luciole_nuit_1, Notifier.phraseLuciole(23, 0))
        assertEquals(R.string.notif_luciole_1, Notifier.phraseLuciole(14, 0))
    }
}
