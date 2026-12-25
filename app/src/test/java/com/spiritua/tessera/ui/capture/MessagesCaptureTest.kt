package com.spiritua.tessera.ui.capture

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.github.takahirom.roborazzi.captureRoboImage
import com.spiritua.tessera.data.Kind
import com.spiritua.tessera.domain.ReadMode
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.messaging.ContenuTexte
import com.spiritua.tessera.partage.Destination
import com.spiritua.tessera.partage.PartageEntrant
import com.spiritua.tessera.ui.components.AutocollantAnime
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.TIcons
import com.spiritua.tessera.ui.screens.ActionJoindre
import com.spiritua.tessera.ui.screens.GrilleJoindre
import com.spiritua.tessera.ui.screens.MsgIcons
import com.spiritua.tessera.ui.components.LocalPortraits
import com.spiritua.tessera.ui.components.LocalSkyMoment
import com.spiritua.tessera.ui.components.Portraits
import com.spiritua.tessera.ui.components.Toits
import com.spiritua.tessera.ui.nuit.CarteListe
import com.spiritua.tessera.ui.nuit.LigneReglage
import com.spiritua.tessera.ui.screens.AvertirCartes
import com.spiritua.tessera.ui.screens.ComposerBar
import com.spiritua.tessera.ui.screens.ConfirmerPosition
import com.spiritua.tessera.ui.screens.ConversationHeader
import com.spiritua.tessera.ui.screens.ConversationView
import com.spiritua.tessera.ui.screens.DestinataireUi
import com.spiritua.tessera.ui.screens.EtapePartage
import com.spiritua.tessera.ui.screens.LocalPair
import com.spiritua.tessera.ui.screens.MessageUi
import com.spiritua.tessera.ui.screens.ModificationEnCours
import com.spiritua.tessera.ui.screens.PanneauAutocollants
import com.spiritua.tessera.ui.screens.PartageView
import com.spiritua.tessera.ui.screens.PositionRefusee
import com.spiritua.tessera.ui.screens.RetractOverlay
import com.spiritua.tessera.ui.screens.b1Label
import com.spiritua.tessera.ui.screens.dayLine
import com.spiritua.tessera.ui.screens.ordreAutocollants
import com.spiritua.tessera.ui.theme.LocalMotion
import com.spiritua.tessera.ui.theme.TesseraTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Calendar
import kotlin.random.Random

/**
 * Captures des fonctions de messages (démonstration « Léa » et « Partage ») : modifier, autocollants, position, « écrit »,
 * partage ; petits écrans, grande police, clavier ouvert, anglais. Images : app/build/nuit-captures/msg-*.png.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [30], qualifiers = "fr-w412dp-h915dp-xhdpi", application = Application::class)
class MessagesCaptureTest {
    @get:Rule val compose = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication()
    private val out = File("build/nuit-captures").apply { mkdirs() }
    private val portraits = mapOf("léa" to "chat-paris", "hugo" to "tigre-sport", "inès" to "lapin-pluie", "maman" to "koala-hiver")
    private var vue: View? = null

    private fun poser(police: Float = 1f, contenu: @Composable () -> Unit) {
        Tr.init(app)
        // Images déjà en mémoire : la capture n'attend pas le chargement.
        val codes = ordreAutocollants(Portraits.catalogue(app).map { it.code }).take(16) + portraits.values
        for (c in codes) Portraits.info(app, c)?.let { Portraits.charger(app, it) }
        compose.mainClock.autoAdvance = false
        compose.setContent {
            Tr.init(LocalContext.current)
            vue = LocalView.current
            CompositionLocalProvider(
                LocalMotion provides false, LocalPortraits provides portraits, LocalPair provides "Léa", LocalSkyMoment provides EntryCaptureTest.NIGHT,
                LocalDensity provides Density(LocalDensity.current.density, police),
            ) { TesseraTheme { contenu() } }
        }
        compose.mainClock.advanceTimeBy(400)
    }
    private fun prendre(nom: String) { compose.mainClock.advanceTimeBy(200); compose.onRoot().captureRoboImage(File(out, "msg-$nom.png").path) }
    private fun capture(nom: String, police: Float = 1f, contenu: @Composable () -> Unit) { poser(police, contenu); prendre(nom) }

    private fun at(h: Int, m: Int): Long = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 24, h, m, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
    private val maintenant = at(21, 6)
    private fun c(n: Int, t: Int = 180) = Random(n).nextBytes(t)

    private fun texte(id: String, moi: Boolean, clair: String?, m: Int, revision: Int = 0, apres: Boolean = false, lu: Boolean = false, modifiable: Boolean = false) = MessageUi(
        id, moi, Kind.TEXT, ReadMode.MURMURE, at(21, m), opened = !moi, openedByPeer = lu, cipher = c(id.hashCode()), canOpen = true, clair = clair, secondes = if (clair == null) 0 else -1,
        etapeTri = if (clair == null) null else 2300f, revision = revision, modifieApresLecture = apres, modifiable = modifiable,
    )
    private fun autocollant(id: String, moi: Boolean, code: String, m: Int, connu: Boolean = true) =
        MessageUi(id, moi, Kind.TEXT, ReadMode.MURMURE, at(21, m), opened = !moi, openedByPeer = moi, cipher = c(7), autocollant = ContenuTexte.Autocollant(code, connu))
    private fun position(id: String, moi: Boolean, m: Int, mode: ReadMode = ReadMode.MURMURE, vue: Boolean = false) =
        MessageUi(id, moi, Kind.TEXT, mode, at(21, m), opened = vue, openedByPeer = moi, cipher = c(9), canOpen = !moi && !vue, position = true)

    @Composable
    private fun Entete(ecrit: Boolean = false) = ConversationHeader("Léa", Color(0xFF5A7356), true, null, null, {}, {}, {}, {}, ecrit = ecrit, phaseEcrit = 0.45f)

    @Composable
    private fun Saisie(texte: String = "") = ComposerBar(
        androidx.compose.ui.text.input.TextFieldValue(texte), {}, "Message scellé…", {}, {}, texte.isNotEmpty(), {}, true, {}, ReadMode.MURMURE.b1Label, {},
        onAutocollants = {}, onPosition = {},
    )

    @Composable
    private fun Conversation(messages: List<MessageUi>, ecrit: Boolean = false, bas: @Composable ColumnScope.() -> Unit = { Saisie() }) =
        Backdrop(toits = Toits.Conversation, lune = false) {
            ConversationView(
                header = { Entete(ecrit) }, banner = null, dayLine = dayLine(messages, maintenant), messages = messages, now = maintenant,
                readVisible = true, sealingId = null, listState = rememberLazyListState(), onOpen = {}, onSentTap = {}, onBubbleBounds = { _, _ -> }, blurred = false,
                onRepondre = {}, onReagir = { _, _ -> }, onModifier = {}, bottom = bas,
            )
        }

    private val fil get() = listOf(
        texte("a", false, "On se retrouve où ?", 1),
        texte("b", true, "Devant le café, à 20 h", 2, revision = 1, lu = true),
        autocollant("c", false, "chat-fete", 3),
        position("d", true, 4),
    )

    // ------------------------------------------------------------------ Onglet « Léa »

    @Test fun m01_conversation() = capture("01-conversation") { Conversation(fil, ecrit = true) }
    @Test fun m02_panneau() = capture("02-autocollants") {
        Conversation(fil, ecrit = true) { PanneauAutocollants({}, Modifier.padding(horizontal = 8.dp, vertical = 6.dp)); Saisie() }
    }
    @Test fun m03_securite() = capture("03-securite") {
        Conversation(listOf(
            texte("a", false, null, 1, revision = 1, apres = true), texte("b", true, null, 2, revision = 1),
            autocollant("c", false, "ours-pluie", 3), position("d", false, 4), position("e", false, 5, ReadMode.ECLAIR, vue = true),
        ))
    }
    @Test fun m04_inconnu() = capture("04-autocollant-inconnu") { Conversation(listOf(autocollant("a", false, "dragon-lune", 1, connu = false), autocollant("b", true, "panda-dodo", 2), position("c", false, 3))) }

    /** Appui long : « Modifier » est proposé, seulement sur mon message récent. */
    @Test fun m05_menu() {
        poser { Conversation(listOf(texte("a", false, "On se retrouve où ?", 1), texte("b", true, "Devant le caffé, à 20 h", 4, lu = true, modifiable = true))) }
        val bulle = compose.onNodeWithText("Devant le caffé", substring = true, useUnmergedTree = false)
        bulle.performSemanticsAction(SemanticsActions.OnLongClick)
        compose.runOnIdle { androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications() }
        compose.mainClock.advanceTimeBy(300)
        prendre("05-menu")
        compose.onNodeWithText("Modifier").assertIsDisplayed().assertHasClickAction()
    }

    @Composable
    private fun EnModification(lu: Boolean) = Conversation(listOf(texte("a", false, "On se retrouve où ?", 1), texte("b", true, "Devant le caffé, à 20 h", 4, lu = lu, modifiable = true))) {
        ModificationEnCours(192, app.getString(if (lu) com.spiritua.tessera.R.string.modif_info_lu else com.spiritua.tessera.R.string.modif_info, "Léa")) {}
        Saisie("Devant le café, à 20 h")
    }
    @Test fun m06_modification() = capture("06-modification") { EnModification(true) }

    @Test fun m07_retrait() {
        val messages = listOf(texte("a", false, "On se retrouve où ?", 1), texte("b", true, null, 4, modifiable = true))
        capture("07-feuille-modifier") {
            val cadres = remember { mutableStateMapOf<String, Rect>() }
            Backdrop(toits = Toits.Conversation, lune = false) {
                ConversationView(
                    header = { Entete() }, banner = null, dayLine = dayLine(messages, maintenant), messages = messages, now = maintenant, readVisible = true, sealingId = null,
                    listState = rememberLazyListState(), onOpen = {}, onSentTap = {}, onBubbleBounds = { id, r -> cadres[id] = r }, blurred = true, hiddenId = "b",
                ) { Saisie() }
                RetractOverlay(messages.last(), cadres["b"], maintenant, "Léa", {}, {}, {}, {}, onModifier = {})
            }
        }
    }

    private val joindre get() = listOf(
        ActionJoindre(TIcons.Image, "Galerie") {}, ActionJoindre(TIcons.Camera, "Photo") {}, ActionJoindre(TIcons.Play, "Vidéo") {}, ActionJoindre(TIcons.Video, "Filmer") {},
        ActionJoindre(TIcons.File, "Fichier") {}, ActionJoindre(MsgIcons.Autocollant, "Autocollant") {}, ActionJoindre(MsgIcons.Lieu, "Position") {}, ActionJoindre(TIcons.Piece, "Sceller") {},
    )
    @Test fun m08_joindre() = capture("08-joindre") { Conversation(fil) { GrilleJoindre(joindre); Saisie() } }

    // ------------------------------------------------------------------ Position

    @Test fun m10_confirmer() = capture("10-position-confirmer") { Conversation(fil); ConfirmerPosition("Léa", {}, {}) }
    @Test fun m11_refusee() = capture("11-position-refusee") { Conversation(fil); PositionRefusee({}, {}) }
    @Test fun m12_cartes() = capture("12-position-cartes") { Conversation(listOf(position("a", false, 4))); AvertirCartes({}, {}) }

    // ------------------------------------------------------------------ Partage

    private val photo by lazy {
        Bitmap.createBitmap(900, 600, Bitmap.Config.ARGB_8888).also {
            Canvas(it).drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 900f, 600f, intArrayOf(0xFF24304F.toInt(), 0xFF8A6A4A.toInt(), 0xFFE8C77E.toInt()), null, Shader.TileMode.CLAMP) })
        }
    }
    private val lea = Destination.Contact("lea")
    private val proches = listOf(
        DestinataireUi(Destination.Contact("hugo"), "Hugo", Color(0xFF6E567A)), DestinataireUi(lea, "Léa", Color(0xFF5A7356)),
        DestinataireUi(Destination.Contact("ines"), "Inès", Color(0xFF465A80)), DestinataireUi(Destination.Contact("maman"), "Maman", Color(0xFF7A5A50)),
        DestinataireUi(Destination.Cercle("bat"), "Les Batignolles", Color(0xFF6E5A80)),
    )
    private val unePhoto = listOf(PartageEntrant.Element(PartageEntrant.Type.PHOTO, nom = "toits.jpg"))
    private val melange = listOf(
        PartageEntrant.Element(PartageEntrant.Type.TEXTE, texte = "Les photos de ce soir"), PartageEntrant.Element(PartageEntrant.Type.PHOTO, nom = "toits.jpg"),
        PartageEntrant.Element(PartageEntrant.Type.VIDEO, nom = "seine.mp4"), PartageEntrant.Element(PartageEntrant.Type.FICHIER, nom = "programme.pdf"),
    )

    @Composable
    private fun Partage(etape: EtapePartage, elements: List<PartageEntrant.Element> = unePhoto, choisis: Set<Destination> = setOf(lea), refuses: Int = 0, mode: ReadMode = ReadMode.MURMURE, liste: List<DestinataireUi> = proches) =
        PartageView(etape, elements, refuses, if (elements.size == 1) mapOf(0 to photo) else mapOf(1 to photo), liste, choisis, mode, {}, {}, {}, {}, {})

    @Test fun p20_choix() {
        poser { Partage(EtapePartage.Choix) }
        prendre("20-partage")
        compose.onNodeWithText("Léa").assertIsOn()
        compose.onNodeWithText("Sceller et envoyer à 1").assertHasClickAction()
    }
    @Test fun p21_vide() = capture("21-partage-rien-choisi") { Partage(EtapePartage.Choix, choisis = emptySet()) }
    @Test fun p22_plusieurs() = capture("22-partage-plusieurs") { Partage(EtapePartage.Choix, melange, setOf(lea, Destination.Cercle("bat")), refuses = 2, mode = ReadMode.ECLAIR) }
    @Test fun p28_ancienne_version() = poser {
        PartageView(EtapePartage.Choix, melange, 0, emptyMap(), proches, setOf(Destination.Cercle("bat")), ReadMode.ECLAIR, {}, {}, {}, {}, {}, anciens = listOf("@ines", "@hugo"))
    }.also {
        prendre("28-partage-ancienne-version")
        compose.onNodeWithText("@ines, @hugo", substring = true).assertExists()
        // Averti, jamais bloqué.
        compose.onNodeWithText("Sceller et envoyer à 1").assertHasClickAction().assertIsEnabled()
    }
    @Test fun p23_envoi() = capture("23-partage-envoi") { Partage(EtapePartage.Envoi(3, 8), melange, setOf(lea, Destination.Cercle("bat"))) }
    @Test fun p24_echecs() = capture("24-partage-echecs") {
        Partage(EtapePartage.Fini(6, 8, listOf("seine.mp4, pour Les Batignolles : Pas de connexion au réseau.", "programme.pdf, pour Léa : Fichier trop gros (16 Mio au plus).")), melange)
    }
    @Test fun p25_fini() = capture("25-partage-fini") { Partage(EtapePartage.Fini(1, 1, emptyList())) }
    @Test fun p26_expire() = capture("26-partage-expire") { Partage(EtapePartage.Impossible("Ce partage a expiré. Recommencez depuis l'autre application."), emptyList()) }
    @Test fun p27_personne() = capture("27-partage-sans-proche") { Partage(EtapePartage.Choix, choisis = emptySet(), liste = emptyList()) }

    // ------------------------------------------------------------------ Réglage, petits écrans, grande police, clavier, anglais

    @Test fun r30_reglage() = capture("30-reglage-ecrit") {
        Backdrop { Box(Modifier.padding(13.dp).padding(top = 60.dp)) { CarteListe {
            LigneReglage(app.getString(com.spiritua.tessera.R.string.reglage_frappe), app.getString(com.spiritua.tessera.R.string.reglage_frappe_detail), trailing = { com.spiritua.tessera.ui.components.TSwitch(false, {}) })
        } } }
    }

    @Config(qualifiers = "fr-w360dp-h640dp-xhdpi")
    @Test fun s40_petit_panneau() = capture("40-petit-autocollants") { Conversation(fil) { PanneauAutocollants({}, Modifier.padding(horizontal = 8.dp, vertical = 6.dp)); Saisie() } }
    @Config(qualifiers = "fr-w360dp-h640dp-xhdpi")
    @Test fun s41_petit_partage() = capture("41-petit-partage") { Partage(EtapePartage.Choix) }
    @Config(qualifiers = "fr-w360dp-h640dp-xhdpi")
    @Test fun s42_police() = capture("42-petit-grande-police", 1.6f) { Conversation(fil, ecrit = true) }
    @Config(qualifiers = "fr-w360dp-h640dp-xhdpi")
    @Test fun s43_police_modif() = capture("43-petit-grande-police-modification", 1.6f) { EnModification(false) }
    @Config(qualifiers = "fr-w360dp-h640dp-xhdpi")
    @Test fun s44_police_feuille() = capture("44-petit-grande-police-position", 1.6f) { ConfirmerPosition("Léa", {}, {}) }
    @Config(qualifiers = "fr-w360dp-h640dp-xhdpi")
    @Test fun s45_police_partage() = capture("45-petit-grande-police-partage", 1.6f) { Partage(EtapePartage.Choix) }

    @Config(qualifiers = "fr-w360dp-h640dp-xhdpi")
    @Test fun s46_police_joindre() = capture("46-petit-grande-police-joindre", 1.6f) { Conversation(fil) { GrilleJoindre(joindre); Saisie() } }

    @Config(qualifiers = "en-w412dp-h915dp-xhdpi")
    @Test fun e50_anglais() = capture("50-anglais") { Conversation(fil, ecrit = true) }
    @Config(qualifiers = "en-w412dp-h915dp-xhdpi")
    @Test fun e51_anglais_partage() = capture("51-anglais-partage") { Partage(EtapePartage.Choix) }

    @Test fun k60_clavier() {
        poser {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().imePadding()) { EnModification(true) }
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(WindowInsets.ime.asPaddingValues().calculateBottomPadding()).background(Color(0xFF3A3F47)))
            }
        }
        val px = (330 * vue!!.resources.displayMetrics.density).toInt()
        compose.runOnUiThread {
            ViewCompat.dispatchApplyWindowInsets(vue!!, WindowInsetsCompat.Builder().setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, px)).setVisible(WindowInsetsCompat.Type.ime(), true).build())
        }
        compose.mainClock.advanceTimeBy(400)
        prendre("60-clavier-modification")
        compose.onNodeWithContentDescription("Annuler la modification").assertIsDisplayed()
    }

    // ------------------------------------------------------------------ TalkBack et envoi au toucher

    @Test fun t70_talkback() {
        var envoye: String? = null
        poser { Conversation(fil, ecrit = true) { PanneauAutocollants({ envoye = it }); Saisie() } }
        compose.onNodeWithContentDescription("Léa vous écrit").assertExists()
        compose.onNodeWithContentDescription("Autocollants").assertHasClickAction()
        compose.onNodeWithContentDescription("Envoyer ma position").assertHasClickAction()
        compose.onNodeWithContentDescription("Autocollant : Panda, Dodo").performClick()
        assertEquals("panda-dodo", envoye)
    }

    /** Un autocollant hors de l'écran n'anime rien : sinon l'écran ne serait jamais au repos et ce test échouerait. */
    @Test fun t72_aucune_animation_hors_ecran() {
        Portraits.info(app, "chat-fete")?.let { Portraits.charger(app, it) }
        compose.setContent {
            CompositionLocalProvider(LocalMotion provides true) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) { Spacer(Modifier.height(3000.dp)); AutocollantAnime("chat-fete", 138.dp) }
            }
        }
        compose.waitForIdle()
        val avant = compose.mainClock.currentTime
        compose.waitForIdle()
        assertEquals("aucune image demandée", avant, compose.mainClock.currentTime)
    }

    @Test fun t71_envoi_impossible_sans_choix() {
        var envois = 0
        poser { PartageView(EtapePartage.Choix, unePhoto, 0, emptyMap(), proches, emptySet(), ReadMode.MURMURE, {}, {}, {}, { envois++ }, {}) }
        compose.onNodeWithText("Choisissez un proche").assertIsNotEnabled().performClick()
        assertEquals(0, envois)
    }
}
