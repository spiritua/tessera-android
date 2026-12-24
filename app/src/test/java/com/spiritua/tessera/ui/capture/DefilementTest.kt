package com.spiritua.tessera.ui.capture

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import com.spiritua.tessera.data.Kind
import com.spiritua.tessera.domain.ReadMode
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.ui.screens.ConversationView
import com.spiritua.tessera.ui.screens.MessageUi
import com.spiritua.tessera.ui.theme.LocalMotion
import com.spiritua.tessera.ui.theme.TesseraTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.random.Random

/** Lire les anciens messages : rien ne doit ramener la liste en bas pendant ce temps. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "fr-w412dp-h915dp-xhdpi", application = Application::class)
class DefilementTest {
    @get:Rule val compose = createComposeRule()
    private val chiffres = (0..40).map { Random(it).nextBytes(180) }
    private fun m(i: Int, moi: Boolean = i % 2 == 0) = MessageUi("m$i", moi, Kind.TEXT, ReadMode.MURMURE, 1_766_000_000_000L + i * 60_000L, cipher = chiffres[i], canOpen = true)

    private var messages by mutableStateOf((0 until 30).map { m(it) })
    private var maintenant by mutableStateOf(1_766_010_000_000L)
    private var hauteur by mutableStateOf(800)
    private lateinit var liste: LazyListState

    private fun afficher(t: StateRestorationTester) = t.setContent {
        Tr.init(LocalContext.current)
        liste = rememberLazyListState()
        CompositionLocalProvider(LocalMotion provides false) {
            TesseraTheme {
                Box(Modifier.height(hauteur.dp)) {
                    ConversationView(
                        header = {}, banner = null, dayLine = "", messages = messages, now = maintenant, readVisible = true, sealingId = null, listState = liste,
                        onOpen = {}, onSentTap = {}, onBubbleBounds = { _, _ -> }, blurred = false,
                    ) {}
                }
            }
        }
    }

    private fun place() = compose.runOnIdle { liste.firstVisibleItemIndex to liste.firstVisibleItemScrollOffset }
    private fun enBas() = compose.runOnIdle { !liste.canScrollForward }
    private fun remonter() { repeat(2) { compose.onRoot().performTouchInput { swipeDown() }; compose.waitForIdle() } }

    @Test fun laLectureNEstJamaisDerangee() {
        val t = StateRestorationTester(compose)
        afficher(t)
        assertTrue("ouverture en bas", enBas())
        remonter()
        assertFalse(enBas())
        val p = place()
        compose.runOnIdle { maintenant += 5_000 }
        assertEquals("une seconde passe", p, place())
        compose.runOnIdle { messages = messages + m(30, moi = false) }
        assertEquals("message reçu", p, place())
        compose.runOnIdle { hauteur = 500 }
        assertEquals("clavier ouvert", p, place())
        compose.runOnIdle { hauteur = 800 }
        assertEquals("clavier fermé", p, place())
        t.emulateSavedInstanceStateRestore()
        assertEquals("retour d'une photo", p, place())
        compose.runOnIdle { messages = messages + m(32, moi = true) }
        assertTrue("mon message envoyé", enBas())
    }

    @Test fun resteEnBasQuandOnYEst() {
        afficher(StateRestorationTester(compose))
        compose.runOnIdle { messages = messages + m(31, moi = false) }
        assertTrue("message reçu", enBas())
        compose.runOnIdle { hauteur = 500 }
        assertTrue("clavier ouvert", enBas())
        remonter()
        repeat(4) { compose.onRoot().performTouchInput { swipeUp() }; compose.waitForIdle() }
        assertTrue(enBas())
        compose.runOnIdle { messages = messages + m(33, moi = false) }
        assertTrue("redescendu puis message reçu", enBas())
    }
}
