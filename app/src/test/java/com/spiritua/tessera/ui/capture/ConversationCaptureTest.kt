package com.spiritua.tessera.ui.capture

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import com.spiritua.tessera.data.Kind
import com.spiritua.tessera.domain.ReadMode
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.Flight
import com.spiritua.tessera.ui.components.LocalSkyMoment
import com.spiritua.tessera.ui.components.LucioleFlightLayer
import com.spiritua.tessera.ui.components.NavCapsule
import com.spiritua.tessera.ui.screens.ComposerBar
import com.spiritua.tessera.ui.screens.ConvRowUi
import com.spiritua.tessera.ui.screens.ConversationHeader
import com.spiritua.tessera.ui.screens.ConversationListView
import com.spiritua.tessera.ui.screens.ConversationView
import com.spiritua.tessera.ui.screens.MessageUi
import com.spiritua.tessera.ui.screens.PreviewKind
import com.spiritua.tessera.ui.screens.ProcheUi
import com.spiritua.tessera.ui.screens.RetractOverlay
import com.spiritua.tessera.ui.screens.SwarmUi
import com.spiritua.tessera.ui.screens.b1Label
import com.spiritua.tessera.ui.screens.dayLine
import com.spiritua.tessera.ui.theme.LocalMotion
import com.spiritua.tessera.ui.theme.TesseraTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Calendar
import kotlin.random.Random

/**
 * Captures « Nuit de Paris » B1 : liste des conversations (planche 06), conversation avec l'envoi en cours
 * (planche 07, vol de la luciole figé à 640 ms) et retrait d'un message (planche 08). Données des maquettes,
 * ciel figé à 23 h le 23 décembre. Images dans app/build/nuit-captures (artefact « Luzelle-captures »).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [30], qualifiers = "fr-w412dp-h915dp-xhdpi", application = Application::class)
class ConversationCaptureTest {
    private val PORTRAITS = mapOf("léa" to "chat-paris", "léa martin" to "chat-paris", "maman" to "koala-dodo", "hugo" to "lion-sport", "inès benali" to "lapin-pluie", "inès" to "lapin-pluie", "c" to "renard-fete")

    @get:Rule val compose = createComposeRule()

    private val out = File("build/nuit-captures").apply { mkdirs() }

    private fun shot(name: String, moment: com.spiritua.tessera.ui.components.SkyMoment = EntryCaptureTest.NIGHT, content: @Composable () -> Unit) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            Tr.init(LocalContext.current)
            CompositionLocalProvider(LocalMotion provides false, com.spiritua.tessera.ui.components.LocalPortraits provides PORTRAITS, LocalSkyMoment provides moment.copy(attendues = setOf(com.spiritua.tessera.ui.components.VilleMath.fenetresProches[0]))) {
                TesseraTheme { content() }
            }
        }
        for (c in PORTRAITS.values.toSet()) com.spiritua.tessera.ui.components.Portraits.info(org.robolectric.RuntimeEnvironment.getApplication(), c)?.let { com.spiritua.tessera.ui.components.Portraits.charger(org.robolectric.RuntimeEnvironment.getApplication(), it) }
        compose.mainClock.advanceTimeBy(200)
        compose.mainClock.advanceTimeBy(200)
        compose.onRoot().captureRoboImage(File(out, "$name.png").path)
    }

    private fun at(h: Int, m: Int, s: Int = 0): Long = Calendar.getInstance().apply {
        set(2026, Calendar.DECEMBER, 23, h, m, s); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun cipher(seed: Int, n: Int) = Random(seed).nextBytes(n)

    @Test fun n06_conversations() = shot("b1-06-conversations") { liste() }

    /** Le ciel suit l'heure réelle : aube, plein jour, soir (23 décembre). */
    @Test fun n06b_aube() = shot("b1-06b-aube", EntryCaptureTest.NIGHT.copy(hour = 8.5f)) { liste() }
    @Test fun n06c_jour() = shot("b1-06c-jour", EntryCaptureTest.NIGHT.copy(hour = 13f)) { liste() }
    @Test fun n06d_soir() = shot("b1-06d-soir", EntryCaptureTest.NIGHT.copy(hour = 17.3f)) { liste() }

    /** Lecture en plein jour : le cas le plus difficile pour des textes clairs. */
    @Test fun n07c_conversation_jour() = shot("b1-07c-conversation-jour", EntryCaptureTest.NIGHT.copy(hour = 13f)) {
        Backdrop(toits = com.spiritua.tessera.ui.components.Toits.Conversation, lune = false) {
            ConversationView(
                header = { header() }, banner = null, dayLine = "Ce jour · tout s'efface demain à 13:00",
                messages = listOf(
                    MessageUi("m1", false, Kind.TEXT, ReadMode.MURMURE, at(12, 38), cipher = cipher(1, 120), canOpen = true),
                    MessageUi("m3", true, Kind.TEXT, ReadMode.MURMURE, at(12, 43), openedByPeer = true, cipher = cipher(3, 70)),
                ),
                now = at(13, 0), readVisible = true, sealingId = null, listState = androidx.compose.foundation.lazy.rememberLazyListState(),
                onOpen = {}, onSentTap = {}, onBubbleBounds = { _, _ -> }, blurred = false, bottom = { composer() },
            )
        }
    }

    @Composable
    private fun liste() {
        Backdrop(toits = com.spiritua.tessera.ui.components.Toits.Haut) {
            ConversationListView(
                greeting = "Bonsoir, Camille",
                dateLine = "Mardi 23 décembre · lune croissante",
                meInitial = "C",
                query = "", onQuery = {},
                proches = listOf(
                    ProcheUi("lea", "Léa", Color(0xFF5A7356), true),
                    ProcheUi("maman", "Maman", Color(0xFF7A5A50), false),
                    ProcheUi("ines", "Inès", Color(0xFF465A80), false),
                    ProcheUi("hugo", "Hugo", Color(0xFF6E567A), false),
                ),
                showAdd = true, onAdd = {}, onProche = {},
                rows = listOf(
                    ConvRowUi("lea", "Léa Martin", Color(0xFF5A7356), "Nouveau message scellé", PreviewKind.Scelle, "22:41", true),
                    ConvRowUi("bat", "Les Batignolles", Color(0xFF6E567A), "Hugo a réagi à votre photo", PreviewKind.Simple, "21:58", false),
                    ConvRowUi("maman", "Maman", Color(0xFF7A5A50), "Vocal scellé · 0:42", PreviewKind.Vocal, "20:15", false),
                    ConvRowUi("ines", "Inès Benali", Color(0xFF465A80), "Vous : message scellé · lu", PreviewKind.Simple, "Hier", false),
                    ConvRowUi("theo", "Théo Garnier", Color(0xFF4E6070), "Message retiré", PreviewKind.Retire, "Hier", false),
                ),
                onRow = {}, onProfile = {},
                endLine = "C'est tout pour ce soir. Chaque message s'efface après 24 h.",
                swarm = SwarmUi("Léa", 5),
            )
            NavCapsule(current = "messages", onTab = {}, onSeal = {}, modifier = Modifier.align(Alignment.BottomCenter))
        }
        }

    @Composable
    private fun header(title: String = "Léa Martin") = ConversationHeader(
        title = title, color = Color(0xFF5A7356), sealed = true, alert = null, hint = null,
        onBack = {}, onContact = {}, onCall = {}, onChallenge = null,
    )

    @Composable
    private fun composer() = ComposerBar(
        draft = "", onDraft = {}, placeholder = "Message scellé…", onAttach = {}, onEmoji = {},
        ready = false, onSend = {}, micEnabled = true, onMic = {}, modeLabel = ReadMode.MURMURE.b1Label, onMode = {},
    )

    @Test fun n07_conversation_envoi() {
        val now = at(22, 49, 30)
        val messages = listOf(
            MessageUi("m1", false, Kind.TEXT, ReadMode.MURMURE, at(22, 38), cipher = cipher(1, 120), canOpen = true),
            MessageUi("m2", false, Kind.TEXT, ReadMode.MURMURE, at(22, 41), opened = true, cipher = cipher(2, 90), canOpen = true),
            MessageUi("m3", true, Kind.TEXT, ReadMode.MURMURE, at(22, 43), openedByPeer = true, cipher = cipher(3, 70)),
            MessageUi("m4", true, Kind.IMAGE, ReadMode.ECLAIR, at(22, 44), cipher = cipher(4, 400)),
            MessageUi("m5", false, Kind.VOICE, ReadMode.MURMURE, at(22, 45), cipher = cipher(5, 600), size = 18 * 32_000L, canOpen = true),
            MessageUi("m6", true, Kind.TEXT, ReadMode.MURMURE, at(22, 49), cipher = cipher(6, 60)),
        )
        shot("b1-07-conversation-envoi") {
            val bounds = remember { mutableStateMapOf<String, Rect>() }
            val density = LocalDensity.current.density
            Backdrop(lune = false) {
                ConversationView(
                    header = { header() }, banner = null, dayLine = dayLine(messages, now), messages = messages, now = now,
                    readVisible = true, sealingId = "m6", listState = rememberLazyListState(),
                    onOpen = {}, onSentTap = {}, onBubbleBounds = { id, r -> bounds[id] = r }, blurred = false,
                ) { composer() }
                val b = bounds["m6"]
                LucioleFlightLayer(
                    b?.let { Flight(1L, Offset(it.left + it.width * 0.15f, it.top + 4f * density), golden = false) },
                    onDone = {}, frameMs = 640f, modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }

    /** Même instant, luciole dorée (rare : au plus une par jour). */
    @Test fun n07b_luciole_doree() {
        val now = at(22, 46, 10)
        val messages = listOf(
            MessageUi("m5", false, Kind.VOICE, ReadMode.MURMURE, at(22, 45), cipher = cipher(5, 600), size = 18 * 32_000L, canOpen = true),
            MessageUi("m6", true, Kind.TEXT, ReadMode.MURMURE, at(22, 46), cipher = cipher(6, 60)),
        )
        shot("b1-07b-luciole-doree") {
            val bounds = remember { mutableStateMapOf<String, Rect>() }
            val density = LocalDensity.current.density
            Backdrop(lune = false) {
                ConversationView(
                    header = { header() }, banner = null, dayLine = dayLine(messages, now), messages = messages, now = now,
                    readVisible = true, sealingId = "m6", listState = rememberLazyListState(),
                    onOpen = {}, onSentTap = {}, onBubbleBounds = { id, r -> bounds[id] = r }, blurred = false,
                ) { composer() }
                LucioleFlightLayer(
                    bounds["m6"]?.let { Flight(2L, Offset(it.left + it.width * 0.15f, it.top + 4f * density), golden = true) },
                    onDone = {}, frameMs = 760f, modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }

    @Test fun n08_retrait() {
        val sent = at(22, 47)
        val now = sent + 108_000L // 3:12 restantes
        val messages = listOf(
            MessageUi("r1", false, Kind.TEXT, ReadMode.MURMURE, at(22, 41), opened = true, cipher = cipher(11, 90), canOpen = true),
            MessageUi("r2", true, Kind.TEXT, ReadMode.MURMURE, at(22, 43), openedByPeer = true, cipher = cipher(12, 70)),
            MessageUi("r3", false, Kind.TEXT, ReadMode.MURMURE, at(22, 45), cipher = cipher(13, 80), canOpen = true),
            MessageUi("r4", true, Kind.TEXT, ReadMode.MURMURE, sent, cipher = cipher(14, 110)),
        )
        shot("b1-08-retrait") {
            val bounds = remember { mutableStateMapOf<String, Rect>() }
            Box(Modifier.fillMaxSize()) {
                Backdrop(lune = false) {
                    ConversationView(
                        header = { header() }, banner = null, dayLine = dayLine(messages, now), messages = messages, now = now,
                        readVisible = true, sealingId = null, listState = rememberLazyListState(),
                        onOpen = {}, onSentTap = {}, onBubbleBounds = { id, r -> bounds[id] = r }, blurred = true, hiddenId = "r4",
                    ) { composer() }
                    RetractOverlay(
                        message = messages.last(), bounds = bounds["r4"], now = now, peerName = "Léa",
                        onReply = {}, onReact = {}, onRetract = {}, onKeep = {},
                    )
                }
            }
        }
    }

    /** « Le tri » figé à cinq instants : scellé, lettres en trop qui s'éteignent, vol, fin, texte lu. */
    private fun tri(nom: String, ms: Float?) {
        val now = at(22, 49, 30)
        fun c(s: String) = if (ms == null) null else s
        val messages = listOf(
            MessageUi("t1", false, Kind.TEXT, ReadMode.MURMURE, at(22, 41), cipher = cipher(1, 180), canOpen = true, clair = c("Coucou, on se retrouve à 20 h devant le restaurant ?"), secondes = 27, etapeTri = ms),
            MessageUi("t2", true, Kind.TEXT, ReadMode.MURMURE, at(22, 42), openedByPeer = true, cipher = cipher(3, 180), canOpen = true, clair = c("Oui, j\u2019arrive dans dix minutes. Garde-moi une place près de la fenêtre."), secondes = 27, etapeTri = ms),
            MessageUi("t3", false, Kind.TEXT, ReadMode.MURMURE, at(22, 43), cipher = cipher(5, 180), canOpen = true, clair = c("Ok"), secondes = 27, etapeTri = ms),
        )
        shot("tri-$nom") {
            Backdrop(lune = false) {
                ConversationView(
                    header = { header() }, banner = null, dayLine = dayLine(messages, now), messages = messages, now = now,
                    readVisible = true, sealingId = null, listState = rememberLazyListState(),
                    onOpen = {}, onSentTap = {}, onBubbleBounds = { _, _ -> }, blurred = false, onShareText = {}, onReportText = {},
                ) { composer() }
            }
        }
    }

    @Test fun tri0_scelle() = tri("0-scelle", null)
    @Test fun tri1_debut() = tri("1-700ms", 700f)
    @Test fun tri2_vol() = tri("2-1200ms", 1200f)
    @Test fun tri3_fin() = tri("3-1700ms", 1700f)
    @Test fun tri4_lu() = tri("4-lu", 2300f)

    private fun photo() = com.spiritua.tessera.ui.screens.PhotoClaire(android.graphics.Bitmap.createBitmap(600, 750, android.graphics.Bitmap.Config.ARGB_8888).also {
        android.graphics.Canvas(it).drawPaint(android.graphics.Paint().apply { shader = android.graphics.LinearGradient(0f, 0f, 600f, 750f, 0xFF3B4560.toInt(), 0xFFE8C77E.toInt(), android.graphics.Shader.TileMode.CLAMP) })
    }).also { it.montee = true }

    /** Mode simple : tout est lisible ; l'Éclair reste scellé ; la 1re bulle montre ses actions. */
    @Test fun mode1_simple() {
        val now = at(22, 49, 30)
        val messages = listOf(
            MessageUi("s1", false, Kind.TEXT, ReadMode.MURMURE, at(22, 41), opened = true, cipher = cipher(1, 180), canOpen = true, clair = "Coucou, tu rentres à quelle heure ?", secondes = -1, etapeTri = 2300f, actions = true),
            MessageUi("s2", true, Kind.TEXT, ReadMode.MURMURE, at(22, 42), openedByPeer = true, cipher = cipher(3, 180), canOpen = true, clair = "Vers 23 h, je t\u2019attends.", secondes = -1, etapeTri = 2300f),
            MessageUi("s3", false, Kind.IMAGE, ReadMode.MURMURE, at(22, 43), opened = true, cipher = cipher(4, 400), canOpen = true, photo = photo()),
            MessageUi("s4", false, Kind.TEXT, ReadMode.ECLAIR, at(22, 44), cipher = cipher(5, 180), canOpen = true),
        )
        shot("mode-1-simple") {
            Backdrop(lune = false) {
                ConversationView(
                    header = { ConversationHeader("Léa Martin", Color(0xFF5A7356), true, null, "Mode simple", {}, {}, {}, null) }, banner = null, dayLine = dayLine(messages, now), messages = messages, now = now,
                    readVisible = true, sealingId = null, listState = rememberLazyListState(),
                    onOpen = {}, onSentTap = {}, onBubbleBounds = { _, _ -> }, blurred = false, onShareText = {}, onReportText = {},
                ) { composer() }
            }
        }
    }

    @Test fun mode2_empreinte() = shot("mode-2-empreinte") {
        Backdrop { com.spiritua.tessera.ui.screens.DemandeModeSimpleView(false, "", null, false, true, {}, {}, {}, {}, {}) }
    }

    @Test fun mode3_code() = shot("mode-3-code") {
        Backdrop { com.spiritua.tessera.ui.screens.DemandeModeSimpleView(true, "1234", "Biométrie annulée : saisissez votre code.", false, true, {}, {}, {}, {}, {}) }
    }
}
