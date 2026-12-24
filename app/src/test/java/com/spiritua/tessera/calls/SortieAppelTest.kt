package com.spiritua.tessera.calls

import android.media.AudioDeviceInfo.TYPE_BLE_HEADSET
import android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO
import android.media.AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
import android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
import android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET
import org.junit.Assert.assertEquals
import org.junit.Test

class SortieAppelTest {
    private val tel = setOf(TYPE_BUILTIN_EARPIECE, TYPE_BUILTIN_SPEAKER)

    @Test fun `le casque bluetooth prend le son en audio comme en video`() {
        for (video in listOf(false, true)) for (c in listOf(TYPE_BLUETOOTH_SCO, TYPE_BLE_HEADSET, TYPE_WIRED_HEADSET))
            assertEquals(c, SortieAppel.choisir(tel + c, video, null))
        assertEquals(TYPE_BLUETOOTH_SCO, SortieAppel.choisir(tel + TYPE_BLUETOOTH_SCO + TYPE_WIRED_HEADSET, true, null))
    }

    @Test fun `le bouton haut-parleur passe devant, puis rend le son au casque`() {
        assertEquals(TYPE_BUILTIN_SPEAKER, SortieAppel.choisir(tel + TYPE_BLUETOOTH_SCO, false, true))
        assertEquals(TYPE_BLUETOOTH_SCO, SortieAppel.choisir(tel + TYPE_BLUETOOTH_SCO, true, false))
    }

    @Test fun `sans casque rien ne change`() {
        assertEquals(TYPE_BUILTIN_EARPIECE, SortieAppel.choisir(tel, false, null))
        assertEquals(TYPE_BUILTIN_SPEAKER, SortieAppel.choisir(tel, true, null))
        assertEquals(TYPE_BUILTIN_EARPIECE, SortieAppel.choisir(tel, true, false))
    }
}
