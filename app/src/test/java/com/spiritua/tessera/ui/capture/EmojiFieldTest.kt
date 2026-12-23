package com.spiritua.tessera.ui.capture

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.KeyEvent
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.github.takahirom.roborazzi.captureRoboImage
import com.spiritua.tessera.data.Kind
import com.spiritua.tessera.domain.ReadMode
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.LocalSkyMoment
import com.spiritua.tessera.ui.emoji.EmojiCatalog
import com.spiritua.tessera.ui.emoji.EmojiDraft
import com.spiritua.tessera.ui.emoji.EmojiOnly
import com.spiritua.tessera.ui.screens.ComposerBar
import com.spiritua.tessera.ui.screens.ConversationHeader
import com.spiritua.tessera.ui.screens.ConversationView
import com.spiritua.tessera.ui.screens.MessageUi
import com.spiritua.tessera.ui.screens.b1Label
import com.spiritua.tessera.ui.theme.LocalMotion
import com.spiritua.tessera.ui.theme.TesseraTheme
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.random.Random

/** Vrai champ du composeur : emojis dessinés, effacement, sélection, copier, couper, coller ; captures. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [30], qualifiers = "fr-w412dp-h915dp-xhdpi", application = Application::class)
class EmojiFieldTest {
    @get:Rule val compose = createComposeRule()
    private val out = File("build/nuit-captures").apply { mkdirs() }
    private var draft by mutableStateOf(TextFieldValue())
    private val clip get() = RuntimeEnvironment.getApplication().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    private val clipText get() = clip.primaryClip?.getItemAt(0)?.text?.toString()

    @Before fun load() { EmojiCatalog.init(RuntimeEnvironment.getApplication()) }

    @Composable private fun composer() = ComposerBar(
        draft = draft, onDraft = { draft = it }, placeholder = "Message", onAttach = {}, onEmoji = {}, ready = true, onSend = {},
        micEnabled = true, onMic = {}, modeLabel = ReadMode.MURMURE.b1Label, onMode = {},
    )

    private fun show(messages: List<MessageUi> = emptyList()) {
        compose.setContent {
            Tr.init(LocalContext.current)
            CompositionLocalProvider(LocalMotion provides false, LocalSkyMoment provides EntryCaptureTest.NIGHT) {
                TesseraTheme {
                    Backdrop(lune = false) {
                        ConversationView(
                            header = { ConversationHeader("Léa Martin", Color(0xFF5A7356), true, null, null, {}, {}, {}, null) },
                            banner = null, dayLine = "Aujourd'hui", messages = messages, now = 1_766_000_600_000L, readVisible = true, sealingId = null,
                            listState = rememberLazyListState(), onOpen = {}, onSentTap = {}, onBubbleBounds = { _, _ -> }, blurred = false,
                        ) { composer() }
                    }
                }
            }
        }
        compose.waitForIdle()
    }
    private fun put(tokens: String) { draft = EmojiDraft.decode(tokens).let { TextFieldValue(it, TextRange(it.length)) } }
    private fun field() = compose.onNodeWithContentDescription("Message")
    private fun sent() = EmojiDraft.encode(draft.text)
    private fun capture(name: String) = compose.onRoot().captureRoboImage(File(out, "$name.png").path)

    @Test fun effacementDUnSeulAppui() {
        put("Oui :sourire::coucou:!")
        show()
        field().performTouchInput { click() }
        field().performTextInputSelection(TextRange(6)) // après les deux emojis
        field().performKeyInput { pressKey(androidx.compose.ui.input.key.Key(KeyEvent.KEYCODE_DEL)) }
        compose.waitForIdle()
        assertEquals("Oui :sourire:!", sent())
        assertEquals(TextRange(5), draft.selection)
        field().performTextInput("a")
        compose.waitForIdle()
        assertEquals("Oui :sourire:a!", sent())
    }

    @Test fun copierCouperColler() {
        put("Oui :sourire::coucou:!")
        show()
        field().performTouchInput { click() }
        field().performTextInputSelection(TextRange(4, 6))
        field().performSemanticsAction(SemanticsActions.CopyText)
        compose.waitForIdle()
        assertEquals(":sourire::coucou:", clipText)
        field().performTextInputSelection(TextRange(5, 6))
        field().performSemanticsAction(SemanticsActions.CutText)
        compose.waitForIdle()
        assertEquals(":coucou:", clipText)
        assertEquals("Oui :sourire:!", sent())
        clip.setPrimaryClip(ClipData.newPlainText(null, "x:pizza:y"))
        field().performTextInputSelection(TextRange(0))
        field().performSemanticsAction(SemanticsActions.PasteText)
        compose.waitForIdle()
        assertEquals("x:pizza:yOui :sourire:!", sent())
        assertEquals(TextRange(3), draft.selection)
    }

    @Test fun captureChamp() {
        put("Ce soir :fetard: on trinque :sante::mojito: et on danse :dj~3: jusqu'au matin")
        show()
        field().performTouchInput { click() }
        field().performTextInputSelection(TextRange(8, 11))
        compose.mainClock.advanceTimeBy(100)
        capture("saisie_emojis_dessines")
    }

    @Test fun captureChampLongDefile() {
        put((1..9).joinToString("\n") { "Ligne $it :sourire~$it:" } + " :coucou:")
        show()
        field().performTouchInput { click() }
        field().performTextInput("!")
        compose.waitForIdle()
        capture("saisie_emojis_long")
    }

    @Test fun captureMessagesEmojis() {
        fun ui(i: Int, moi: Boolean, t: String?, mode: ReadMode = ReadMode.MURMURE, lu: Boolean = false) = MessageUi(
            "m$i", moi, Kind.TEXT, mode, 1_766_000_000_000L + i * 60_000L, openedByPeer = lu, cipher = Random(i).nextBytes(90), canOpen = t == null, emojis = t?.let { EmojiOnly.of(it) },
        )
        show(
            listOf(
                ui(1, false, ":sourire:"), ui(2, true, ":coucou::coeurs:".replace(":coeurs:", ":amoureux:"), lu = true), ui(3, false, null),
                ui(4, false, ":pizza::biere::sante::fetard::dj:", ReadMode.ECLAIR), ui(5, true, ":sourire:".repeat(20)),
            ),
        )
        capture("messages_emojis_directs")
    }
}
