package com.spiritua.tessera.ui.capture

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.spiritua.tessera.domain.ReadMode
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.LocalSkyMoment
import com.spiritua.tessera.ui.emoji.EmojiCatalog
import com.spiritua.tessera.ui.emoji.EmojiPicker
import com.spiritua.tessera.ui.emoji.EmojiRenderer
import com.spiritua.tessera.ui.screens.ComposerBar
import com.spiritua.tessera.ui.screens.ConversationHeader
import com.spiritua.tessera.ui.screens.ConversationView
import com.spiritua.tessera.ui.screens.b1Label
import com.spiritua.tessera.ui.theme.LocalMotion
import com.spiritua.tessera.ui.theme.TesseraTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Emojis maison : planches au même cadrage que tools/emoji/reference.py (démo HTML, Playwright) pour
 * comparaison à l'œil et au pixel — 135 emojis sans variante, cases de 64 px, emoji de 52 px, fond
 * #0A0C0B ; image fixe et animations figées à 700 ms. Puis le sélecteur dans le composeur.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [30], qualifiers = "fr-w412dp-h915dp-xhdpi", application = Application::class)
class EmojiCaptureTest {
    @get:Rule val compose = createComposeRule()
    private val out = File("build/nuit-captures").apply { mkdirs() }

    @Before fun load() { EmojiCatalog.init(RuntimeEnvironment.getApplication()) }

    private fun sheet(name: String, timeMs: Long?): Bitmap {
        val sel = EmojiCatalog.all.filter { '~' !in it.code }
        assertEquals(135, sel.size)
        val rows = (sel.size + 9) / 10
        val b = Bitmap.createBitmap(640, rows * 64, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(0xFF0A0C0B.toInt())
        sel.forEachIndexed { i, e ->
            c.save()
            c.translate((i % 10) * 64f + 6f, (i / 10) * 64f + 6f)
            EmojiRenderer.draw(c, e, 52f, timeMs)
            c.restore()
        }
        File(out, name).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return b
    }

    @Test fun grilleFixe() = compare(sheet("emoji_grille_kotlin.png", null), "emoji_grille_demo.png")
    @Test fun grilleAnimee700() = compare(sheet("emoji_grille_kotlin_t700.png", 700L), "emoji_grille_demo_t700.png")

    /**
     * Comparaison au pixel avec la planche de la démo (tools/emoji/reference) : écart moyen par canal et
     * part des pixels qui diffèrent nettement (> 64 sur un canal : forme absente, couleur fausse, décalage).
     * L'anticrénelage diffère un peu entre Chromium et Skia : seuils faits pour lui, pas pour une erreur de dessin.
     */
    private fun compare(mine: Bitmap, refName: String) {
        val f = listOf(File("../tools/emoji/reference/$refName"), File("tools/emoji/reference/$refName")).firstOrNull { it.exists() } ?: return
        val ref = android.graphics.BitmapFactory.decodeFile(f.path)
        assertEquals(mine.width, ref.width); assertEquals(mine.height, ref.height)
        val diff = Bitmap.createBitmap(mine.width, mine.height, Bitmap.Config.ARGB_8888)
        var sum = 0L; var big = 0
        for (y in 0 until mine.height) for (x in 0 until mine.width) {
            val a = mine.getPixel(x, y); val b = ref.getPixel(x, y)
            val dr = kotlin.math.abs((a shr 16 and 255) - (b shr 16 and 255))
            val dg = kotlin.math.abs((a shr 8 and 255) - (b shr 8 and 255))
            val db = kotlin.math.abs((a and 255) - (b and 255))
            sum += dr + dg + db
            val m = maxOf(dr, dg, db)
            if (m > 64) big++
            diff.setPixel(x, y, android.graphics.Color.rgb(minOf(255, m * 3), minOf(255, m * 3), minOf(255, m * 3)))
        }
        File(out, refName.replace("demo", "ecart")).outputStream().use { diff.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val n = mine.width * mine.height
        val mean = sum.toDouble() / (3.0 * n)
        val bigShare = big.toDouble() / n
        File(out, refName.replace(".png", "_ecart.txt")).writeText("ecart moyen %.3f / 255, pixels tres differents %.4f %%\n".format(mean, bigShare * 100))
        assertTrue("écart moyen $mean", mean < 4.0)
        assertTrue("pixels très différents $bigShare", bigShare < 0.02)
    }

    /** Toutes les variantes (couleurs, teintes) : rien ne plante, chaque emoji dessine quelque chose. */
    @Test fun toutesLesVariantes() {
        val b = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        for (e in EmojiCatalog.all) {
            b.eraseColor(0)
            EmojiRenderer.draw(Canvas(b), e, 32f, 1234L)
            var ink = 0
            for (y in 0 until 32 step 2) for (x in 0 until 32 step 2) if (b.getPixel(x, y) ushr 24 != 0) ink++
            assertTrue("emoji vide : ${e.code}", ink > 3)
        }
        for (i in 0 until 1004) EmojiRenderer.draw(Canvas(b), EmojiCatalog.legacy(i)!!, 32f, null)
    }

    private fun shot(name: String, content: @Composable () -> Unit) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            Tr.init(LocalContext.current)
            CompositionLocalProvider(LocalMotion provides false, LocalSkyMoment provides EntryCaptureTest.NIGHT) {
                TesseraTheme { content() }
            }
        }
        compose.mainClock.advanceTimeBy(300)
        compose.onRoot().captureRoboImage(File(out, "$name.png").path)
    }

    @Test fun selecteurDansLeComposeur() = shot("emoji_selecteur_composeur") {
        Backdrop(lune = false) {
            ConversationView(
                header = {
                    ConversationHeader(
                        title = "Léa Martin", color = Color(0xFF5A7356), sealed = true, alert = null, hint = null,
                        onBack = {}, onContact = {}, onCall = {}, onChallenge = null,
                    )
                },
                banner = null, dayLine = "Aujourd'hui", messages = emptyList(), now = 0L, readVisible = true, sealingId = null,
                listState = rememberLazyListState(), onOpen = {}, onSentTap = {}, onBubbleBounds = { _, _ -> }, blurred = false,
            ) {
                EmojiPicker(onPick = {}, modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp), height = 310.dp)
                ComposerBar(
                    draft = "Ce soir :fetard: :sante:", onDraft = {}, placeholder = "Message scellé…", onAttach = {}, onEmoji = {},
                    ready = true, onSend = {}, micEnabled = true, onMic = {}, modeLabel = ReadMode.MURMURE.b1Label, onMode = {},
                )
            }
        }
    }

    @Test fun selecteurRecherche() = shot("emoji_selecteur_plein") {
        Backdrop(lune = false) {
            Box(Modifier.fillMaxSize().padding(12.dp)) { EmojiPicker(onPick = {}, height = 820.dp) }
        }
    }
}
