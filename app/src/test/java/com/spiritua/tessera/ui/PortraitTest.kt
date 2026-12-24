package com.spiritua.tessera.ui

import com.spiritua.tessera.ui.components.PortraitMath
import com.spiritua.tessera.ui.components.Portraits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [30], application = android.app.Application::class)
class PortraitTest {
    @Test fun `chaque portrait du catalogue se charge avec ses yeux`() {
        val ctx = RuntimeEnvironment.getApplication()
        val l = Portraits.catalogue(ctx)
        assertTrue(l.size >= 18)
        assertEquals(l.size, l.map { it.code }.toSet().size)
        for (i in l) {
            val img = Portraits.charger(ctx, i)
            assertNotNull(i.code, img)
            assertEquals(i.code, Portraits.COTE, img!!.corps.width)
            if (i.cligne) { assertEquals(i.code, i.x1 - i.x0, img.yeux!!.width); assertEquals(i.code, i.y1 - i.y0, img.yeux!!.height) }
        }
    }

    @Test fun `un code inconnu ou piege est ignore`() {
        val ctx = RuntimeEnvironment.getApplication()
        for (c in listOf(null, "", "licorne-paris", "../secret", "chat-paris/../x")) assertEquals(null, Portraits.info(ctx, c))
        assertTrue(Portraits.lireIndex("../x 0 0 0 0 0\nchat 1\nchat-paris a b c d e").isEmpty())
    }

    @Test fun `au repos le maillage ne deforme rien et le bas ne bouge jamais`() {
        val s = FloatArray(2 * (PortraitMath.COLS + 1) * (PortraitMath.LIGNES + 1))
        PortraitMath.maillage(12f, 0.3f, 0f, 0f, s)
        assertEquals(0f, s[0], 1e-4f); assertEquals(1f, s[s.size - 2], 1e-4f); assertEquals(1f, s[s.size - 1], 1e-4f)
        for (k in 0..400) {
            PortraitMath.maillage(k * 0.05f, 0.7f, PortraitMath.gelee(k * 0.05f, 0.7f, k * 0.01f), 1f, s)
            assertEquals(1f, s[s.size - 1], 1e-4f)
            assertTrue(s.all { it in -0.35f..1.35f })
        }
    }

    @Test fun `les yeux clignent sans rester fermes`() {
        val v = (0..2000).map { PortraitMath.clignement(it * 0.01f, 0.2f, false) }
        assertTrue(v.max() > 0.9f)
        assertTrue(v.count { it > 0.5f } < v.size / 12)
    }
}
