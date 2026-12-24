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
        assertTrue(l.size >= 172)
        val parAnimal = l.groupBy { it.animal }
        assertEquals(20, parAnimal.size)
        // Garde-robe complète (9 tenues) pour tous, sauf la girafe qui n'a encore que sa tenue de plage.
        for ((a, t) in parAnimal) assertEquals(a, if (a == "girafe") 1 else 9, t.size)
        assertEquals(l.size, l.map { it.code }.toSet().size)
        for (i in l) {
            val img = Portraits.charger(ctx, i)
            assertNotNull(i.code, img)
            assertEquals(i.code, Portraits.COTE, img!!.corps.width)
            if (i.cligne) { assertEquals(i.code, i.x1 - i.x0, img.yeux!!.width); assertEquals(i.code, i.y1 - i.y0, img.yeux!!.height) }
        }
    }

    /**
     * Détourage : aucun trou transparent enfermé dans la silhouette (tête qui flotte au-dessus du col, fond visible
     * dans une capuche…). Seuls les jours voulus sont admis : l'espace entre les poings levés et la veste en tenue
     * de sport sur les dessins d'origine, entre les oreilles du lapin en soirée, entre le bonnet et l'oreille de l'éléphant.
     */
    @Test fun `aucun portrait n'a de trou dans sa silhouette`() {
        val ctx = RuntimeEnvironment.getApplication()
        val jours = setOf("renard-sport", "chat-sport", "panda-sport", "chien-sport", "lapin-sport", "koala-sport", "tigre-sport",
            "ours-sport", "singe-sport", "lapin-soiree", "elephant-dodo")
        for (i in Portraits.catalogue(ctx)) {
            if (i.code in jours) continue
            val b = Portraits.charger(ctx, i)!!.corps
            val w = b.width; val h = b.height
            val px = IntArray(w * h); b.getPixels(px, 0, w, 0, 0, w, h)
            // 0 = transparent non visité, 1 = opaque ou fond atteint depuis un bord
            val vu = ByteArray(w * h) { if ((px[it] ushr 24) >= 128) 1 else 0 }
            val pile = ArrayDeque<Int>()
            fun pousse(k: Int) { if (vu[k].toInt() == 0) { vu[k] = 1; pile.addLast(k) } }
            for (x in 0 until w) { pousse(x); pousse((h - 1) * w + x) }
            for (y in 0 until h) { pousse(y * w); pousse(y * w + w - 1) }
            while (pile.isNotEmpty()) {
                val k = pile.removeLast(); val x = k % w; val y = k / w
                if (x > 0) pousse(k - 1); if (x < w - 1) pousse(k + 1); if (y > 0) pousse(k - w); if (y < h - 1) pousse(k + w)
            }
            val enfermes = vu.count { it.toInt() == 0 }
            assertTrue("${i.code} : $enfermes pixels transparents enfermés", enfermes <= 40)
        }
    }

    /** Fenêtre éteinte ou allumée, petite ou grande : l'animal est toujours là (il avait disparu une fois éteinte). */
    @Test fun `l animal est visible fenetre eteinte comme allumee`() {
        val ctx = RuntimeEnvironment.getApplication()
        val i = Portraits.info(ctx, "renard-paris")!!
        val img = Portraits.charger(ctx, i)
        for (lum in listOf(0f, 0.5f, 1f)) for (grand in listOf(false, true)) for (mvt in listOf(0f, 1f)) {
            fun dessin(im: Portraits.Images?): android.graphics.Bitmap = android.graphics.Bitmap.createBitmap(312, 333, android.graphics.Bitmap.Config.ARGB_8888).also {
                com.spiritua.tessera.ui.components.PeintreFenetre().peindre(android.graphics.Canvas(it), 312f, null, i, im, 0xFF445566.toInt(), 33.3f, 99f, lum, 1f, grand, mvt)
            }
            val avec = dessin(img)
            val sans = dessin(null)
            var n = 0
            for (y in 170 until 260 step 3) for (x in 120 until 190 step 3) if (avec.getPixel(x, y) != sans.getPixel(x, y)) n++
            assertTrue("lum=$lum grand=$grand mvt=$mvt : $n", n > 500)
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
