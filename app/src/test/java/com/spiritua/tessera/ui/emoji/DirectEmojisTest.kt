package com.spiritua.tessera.ui.emoji

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.spiritua.tessera.data.ChatMessage
import com.spiritua.tessera.data.Kind
import com.spiritua.tessera.data.SealedMedia
import com.spiritua.tessera.data.VaultRepository
import com.spiritua.tessera.domain.ReadMode
import com.spiritua.tessera.domain.RetractionRule
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.ui.screens.rememberDirectEmojis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Cycle de vie d'un message en emojis : « lu », Murmure, Éclair, message mixte, hors écran, écran quitté. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w400dp-h800dp", application = Application::class)
class DirectEmojisTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var vault: VaultRepository
    private val published = ArrayList<String>()
    private val shown = HashMap<String, List<LucioleEmoji>?>()
    private var onScreen by mutableStateOf(true)

    @Before fun setUp() {
        Tr.init(RuntimeEnvironment.getApplication())
        EmojiCatalog.init(RuntimeEnvironment.getApplication())
        vault = VaultRepository()
        val t = System.currentTimeMillis()
        fun add(id: String, text: String, mode: ReadMode, i: Int, moi: Boolean = false) = vault.addMessage(
            ChatMessage(id, "x", moi, Kind.TEXT, mode, t + i, vault.newExpiry(t), media = SealedMedia.seal(text.toByteArray(), id)),
        )
        add("murmure", ":sourire:", ReadMode.MURMURE, 1)
        add("mixte", "code 4827 :sourire:", ReadMode.MURMURE, 2)
        add("eclair", ":pizza:", ReadMode.ECLAIR, 3)
        add("envoye", ":coucou:", ReadMode.ECLAIR, 4, moi = true)
        repeat(6) { add("plein$it", "texte", ReadMode.MURMURE, 5 + it) }
        add("bas", ":sante:", ReadMode.ECLAIR, 20)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            if (onScreen) {
                val all by vault.messages.collectAsState()
                val state = rememberLazyListState()
                val direct = rememberDirectEmojis(vault, "x", state) { published += it.id }
                all.forEach { shown[it.id] = direct(it) }
                LazyColumn(state = state) { items(all, key = { it.id }) { Box(Modifier.fillMaxWidth().height(150.dp)) } }
            }
        }
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
    }

    private fun m(id: String) = vault.message(id)!!

    @Test fun visibleVautOuvertureEtLu() {
        assertNotNull(shown["murmure"]); assertTrue(m("murmure").opened)
        assertNotNull(shown["eclair"]); assertTrue(m("eclair").opened)
        assertEquals(listOf("murmure", "eclair"), published)
        // Un retrait demandé après l'affichage est refusé.
        assertEquals(RetractionRule.Verdict.ALREADY_OPENED, RetractionRule.recipientDecision(0, 1, m("murmure").opened))
        // Mixte : scellé, non lu. Envoyé : montré, sans « lu ».
        assertNull(shown["mixte"]); assertFalse(m("mixte").opened)
        assertNotNull(shown["envoye"]); assertFalse(m("envoye").opened)
        // Hors de l'écran : ni ouvert ni publié, la vue unique n'est pas entamée.
        assertFalse(m("bas").opened)
    }

    @Test fun eclairUneSeuleVuePuisCleDetruite() {
        compose.mainClock.advanceTimeBy(13_000)
        compose.waitForIdle()
        assertNotNull(shown["eclair"]); assertNotNull(m("eclair").media)
        compose.mainClock.advanceTimeBy(3_000)
        compose.waitForIdle()
        assertNull(shown["eclair"]); assertNull(m("eclair").media); assertTrue(m("eclair").opened)
        // Murmure : rien à rebrouiller, toujours visible.
        compose.mainClock.advanceTimeBy(40_000)
        compose.waitForIdle()
        assertNotNull(shown["murmure"]); assertNotNull(m("murmure").media)
        assertNotNull(m("bas").media)
    }

    @Test fun ecranQuitteTermineLaVueUnique() {
        assertNotNull(m("eclair").media)
        compose.runOnIdle { onScreen = false }
        compose.waitForIdle() // état publié ; l'horloge étant manuelle, l'image suivante recompose
        compose.mainClock.advanceTimeBy(100)
        compose.waitForIdle()
        assertNull(m("eclair").media)
        assertNotNull(m("murmure").media)
    }

    @Test fun retraitEffaceLesEmojis() {
        vault.retract("murmure")
        compose.mainClock.advanceTimeBy(100)
        compose.waitForIdle()
        assertNull(shown["murmure"])
    }
}
