package com.spiritua.tessera.ui.capture

import android.app.Application
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.github.takahirom.roborazzi.captureRoboImage
import com.spiritua.tessera.data.Kind
import com.spiritua.tessera.domain.ReadMode
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.LocalSkyMoment
import com.spiritua.tessera.ui.screens.ComposerBar
import com.spiritua.tessera.ui.screens.ConversationHeader
import com.spiritua.tessera.ui.screens.ConversationView
import com.spiritua.tessera.ui.screens.b1Label
import com.spiritua.tessera.ui.screens.MessageUi
import com.spiritua.tessera.ui.theme.LocalMotion
import com.spiritua.tessera.ui.theme.TesseraTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.random.Random

/**
 * Clavier simulé (insets IME de 330 dp envoyés à la vue Compose) : comme dans TesseraRoot, le contenu
 * est sous imePadding ; le composeur et la dernière bulle doivent rester au-dessus du clavier
 * (rectangle gris = clavier). Captures avant / après.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [30], qualifiers = "fr-w412dp-h915dp-xhdpi", application = Application::class)
class ImeCaptureTest {
    @get:Rule val compose = createComposeRule()
    private val out = File("build/nuit-captures").apply { mkdirs() }
    private val imeDp = 330

    @Test fun composeurAuDessusDuClavier() {
        var host: View? = null
        compose.setContent {
            Tr.init(LocalContext.current)
            host = LocalView.current
            CompositionLocalProvider(LocalMotion provides false, LocalSkyMoment provides EntryCaptureTest.NIGHT) {
                TesseraTheme {
                    Box(Modifier.fillMaxSize()) {
                        Box(Modifier.fillMaxSize().imePadding()) {
                            Backdrop(lune = false) {
                                val msgs = (1..8).map { i ->
                                    MessageUi("m$i", i % 2 == 0, Kind.TEXT, ReadMode.MURMURE, 1_766_000_000_000L + i * 60_000L, cipher = Random(i).nextBytes(60 + i * 10), canOpen = true)
                                }
                                val state = rememberLazyListState(initialFirstVisibleItemIndex = msgs.size)
                                ConversationView(
                                    header = { ConversationHeader("Léa Martin", Color(0xFF5A7356), true, null, null, {}, {}, {}, null) },
                                    banner = null, dayLine = "Aujourd'hui", messages = msgs, now = 1_766_000_600_000L, readVisible = true,
                                    sealingId = null, listState = state, onOpen = {}, onSentTap = {}, onBubbleBounds = { _, _ -> }, blurred = false,
                                ) {
                                    ComposerBar(
                                        draft = "Je réponds tout de suite", onDraft = {}, placeholder = "Message scellé…", onAttach = {}, onEmoji = {},
                                        ready = true, onSend = {}, micEnabled = true, onMic = {}, modeLabel = ReadMode.MURMURE.b1Label, onMode = {},
                                    )
                                }
                            }
                        }
                        // Clavier simulé : occupe la hauteur de l'inset IME.
                        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(WindowInsets.ime.asPaddingValues().calculateBottomPadding()).background(Color(0xFF3A3F47)))
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(out, "clavier_avant.png").path)
        val px = (imeDp * RuntimeDensity.of(host!!)).toInt()
        compose.runOnUiThread {
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, px))
                .setVisible(WindowInsetsCompat.Type.ime(), true)
                .build()
            ViewCompat.dispatchApplyWindowInsets(host!!, insets)
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(out, "clavier_apres.png").path)
        val root = compose.onRoot().getUnclippedBoundsInRoot()
        val field = compose.onNodeWithContentDescription("Message scellé…").getUnclippedBoundsInRoot()
        assertTrue("composeur sous le clavier : ${field.bottom} > ${root.bottom.value - imeDp}", field.bottom.value <= root.bottom.value - imeDp + 1f)
    }
}

private object RuntimeDensity {
    fun of(v: View): Float = v.resources.displayMetrics.density
}
