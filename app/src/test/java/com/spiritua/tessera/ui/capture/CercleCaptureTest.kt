package com.spiritua.tessera.ui.capture

import android.app.Application
import android.graphics.Bitmap
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.github.takahirom.roborazzi.captureRoboImage
import com.spiritua.tessera.R
import com.spiritua.tessera.domain.ReadMode
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.messaging.ContenuTexte
import com.spiritua.tessera.puzzle.PuzzleEngine
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.LocalPortraits
import com.spiritua.tessera.ui.components.LocalSkyMoment
import com.spiritua.tessera.ui.components.Portraits
import com.spiritua.tessera.ui.components.Toits
import com.spiritua.tessera.ui.screens.ActionsCercle
import com.spiritua.tessera.ui.screens.ActionsInfos
import com.spiritua.tessera.ui.screens.AvertissementVersion
import com.spiritua.tessera.ui.screens.CercleConversationView
import com.spiritua.tessera.ui.screens.CercleEnTete
import com.spiritua.tessera.ui.screens.CercleUi
import com.spiritua.tessera.ui.screens.ChoixUi
import com.spiritua.tessera.ui.screens.CircleInfoView
import com.spiritua.tessera.ui.screens.CirclesListView
import com.spiritua.tessera.ui.screens.CoffreUi
import com.spiritua.tessera.ui.screens.ComposerBar
import com.spiritua.tessera.ui.screens.GenreCercle
import com.spiritua.tessera.ui.screens.ListeMentions
import com.spiritua.tessera.ui.screens.MembreInfoUi
import com.spiritua.tessera.ui.screens.MembreUi
import com.spiritua.tessera.ui.screens.MessageCercleUi
import com.spiritua.tessera.ui.screens.ModificationEnCours
import com.spiritua.tessera.ui.screens.PanneauAutocollants
import com.spiritua.tessera.ui.screens.PanneauPlus
import com.spiritua.tessera.ui.screens.PhotoClaire
import com.spiritua.tessera.ui.screens.PhotoEnPuzzle
import com.spiritua.tessera.ui.screens.RecordingBar
import com.spiritua.tessera.ui.screens.SondageForm
import com.spiritua.tessera.ui.screens.SondageUi
import com.spiritua.tessera.ui.screens.VoixOuverte
import com.spiritua.tessera.ui.screens.b1Label
import com.spiritua.tessera.ui.screens.ordreAutocollants
import com.spiritua.tessera.ui.screens.teinteCercle
import com.spiritua.tessera.ui.theme.LocalMotion
import com.spiritua.tessera.ui.theme.TesseraTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
 * Conversation d'un Cercle, d'après la démonstration validée (onglet « Cercle ») : mêmes messages, chaque état de l'écran.
 * Images : app/build/nuit-captures/cercle-*.png.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [30], qualifiers = "fr-w390dp-h844dp-xhdpi", application = Application::class)
class CercleCaptureTest {
    @get:Rule val compose = createComposeRule()
    private val out = File("build/nuit-captures").apply { mkdirs() }
    private val portraits = mapOf("hugo" to "tigre-sport", "inès" to "lapin-pluie", "léa" to "chat-paris", "maman" to "koala-hiver", "théo" to "ours-soiree", "boris" to "renard-naturel")
    private val nomsMembres = listOf("Léa", "Hugo", "Inès", "Maman", "Théo", "Boris", "Nadia", "Paul", "Sam", "Zoé", "Ana", "Karim", "Lou")

    private fun at(h: Int, m: Int): Long = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 23, h, m, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
    private fun chiffre(n: Int, taille: Int = 180) = Random(n).nextBytes(taille)

    private var aPrecharger: List<String>? = null

    private fun montrer(police: Float? = null, content: @Composable () -> Unit) {
        val app = RuntimeEnvironment.getApplication()
        val codes = aPrecharger ?: Portraits.catalogue(app).filter { it.tenue == "paris" }.map { it.code } + listOf("chat-fete", "panda-dodo")
        for (c in codes + portraits.values) Portraits.info(app, c)?.let { Portraits.charger(app, it) }
        compose.mainClock.autoAdvance = false
        compose.setContent {
            Tr.init(LocalContext.current)
            val d = LocalDensity.current
            CompositionLocalProvider(
                LocalMotion provides false, LocalPortraits provides portraits, LocalSkyMoment provides EntryCaptureTest.NIGHT,
                LocalDensity provides if (police == null) d else Density(d.density, police),
            ) { TesseraTheme { content() } }
        }
        compose.mainClock.advanceTimeBy(400)
    }

    private fun photo(nom: String) = compose.onRoot().captureRoboImage(File(out, "cercle-$nom.png").path)
    private fun shot(nom: String, police: Float? = null, ms: Long = 0, content: @Composable () -> Unit) {
        montrer(police, content)
        if (ms > 0) compose.mainClock.advanceTimeBy(ms)
        photo(nom)
    }

    // ---------------------------------------------------------------- Données de la démonstration

    private fun m(id: Int, nom: String, genre: GenreCercle, attend: Boolean = true, mode: ReadMode = ReadMode.MURMURE, f: (MessageCercleUi) -> MessageCercleUi = { it }) =
        f(MessageCercleUi("m$id", nom == "Boris", nom, teinteCercle(nom), at(21, id), genre, mode, chiffre(id), attend = attend, ouvert = !attend, peutOuvrir = nom != "Boris" || genre == GenreCercle.Texte))

    private fun texte(id: Int, nom: String, clair: String?, mentions: List<IntRange> = emptyList(), cite: Boolean = false, secondes: Int = 24, mode: ReadMode = ReadMode.MURMURE) =
        MessageCercleUi("m$id", nom == "Boris", nom, teinteCercle(nom), at(21, id), GenreCercle.Texte, mode, chiffre(id), attend = clair == null && nom != "Boris", ouvert = clair != null, peutOuvrir = true, cite = cite, clair = clair, secondes = secondes, mentions = mentions, etapeTri = 2300f)

    private fun vocal(id: Int, voix: VoixOuverte? = null) =
        MessageCercleUi("m$id", false, "Inès", teinteCercle("Inès"), at(21, id), GenreCercle.Vocal, cipher = chiffre(id, 600), attend = voix == null, ouvert = voix != null, peutOuvrir = true, taille = 18 * 32_000L, voix = voix)

    private fun sondage(id: Int, nom: String, s: SondageUi) = MessageCercleUi("m$id", nom == "Boris", nom, teinteCercle(nom), at(21, id), GenreCercle.Sondage, sondage = s)

    private fun quand(mien: Int?, clos: Boolean = false) = SondageUi(
        "On se voit quand ?",
        listOf(
            ChoixUi("Vendredi soir", listOf("@Léa", "@Hugo", "@Théo", "@Paul")),
            ChoixUi("Samedi midi", listOf("@Inès", "@Maman", "@Nadia") + if (mien == 1) listOf("Vous") else emptyList()),
            ChoixUi("Dimanche", listOf("@Sam")),
        ), mien, clos, auteur = false,
    )

    private fun demo() = listOf(
        m(1, "Hugo", GenreCercle.Photo),
        vocal(2),
        sondage(3, "Léa", quand(null)),
        texte(4, "Maman", "@Boris tu apportes le dessert ?", listOf(0..5), cite = true),
    )

    @Composable
    private fun composer(brouillon: TextFieldValue = TextFieldValue(), mode: ReadMode = ReadMode.MURMURE) = ComposerBar(
        draft = brouillon, onDraft = {}, placeholder = "Message au Cercle", onAttach = {}, onEmoji = {}, ready = brouillon.text.isNotBlank(), onSend = {},
        micEnabled = true, onMic = {}, modeLabel = mode.b1Label, onMode = {},
    )

    @Composable
    private fun Ecran(
        messages: List<MessageCercleUi>, alertes: List<String> = emptyList(), detail: String = "12 membres", actions: ActionsCercle = ActionsCercle(),
        onInfos: () -> Unit = {}, onAppel: (() -> Unit)? = null, onVoirMention: (() -> Unit)? = null, premier: Int = 0, bas: @Composable ColumnScope.() -> Unit = { composer() },
    ) = Backdrop(toits = Toits.Conversation, lune = false) {
        CercleConversationView(
            entete = { CercleEnTete("batignolles", "Les Batignolles", detail, alertes.isNotEmpty(), {}, onInfos, onAppel) },
            alertes = alertes, onInfos = onInfos, dayLine = "Ce soir · tout s'efface demain à 21:04", messages = messages,
            listState = rememberLazyListState(premier), actions = actions, onVoirMention = onVoirMention, bas = bas,
        )
    }

    // ---------------------------------------------------------------- Conversation

    /** Grand écran : tous les messages de la démonstration d'un coup. */
    @Config(qualifiers = "fr-w390dp-h1100dp-xhdpi")
    @Test fun c01_demonstration() = shot("01-demonstration") { Ecran(demo(), onAppel = {}) }

    @Test fun c02_telephone() = shot("02-telephone") { Ecran(demo()) }

    @Config(qualifiers = "fr-w390dp-h1100dp-xhdpi")
    @Test fun c03_vote_et_mon_sondage() = shot("03-vote") {
        Ecran(
            listOf(
                sondage(3, "Léa", quand(1)),
                texte(4, "Maman", null, cite = true),
                sondage(5, "Boris", SondageUi("Qui apporte la musique ?", listOf(ChoixUi("Moi", emptyList()), ChoixUi("Hugo", emptyList())), null, false, auteur = true)),
                sondage(6, "Hugo", quand(null, clos = true)),
            ),
        )
    }

    private fun image(): Bitmap = Bitmap.createBitmap(460, 330, Bitmap.Config.ARGB_8888).also { b ->
        val c = android.graphics.Canvas(b)
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        p.shader = android.graphics.LinearGradient(0f, 0f, 0f, 330f, 0xFF27406E.toInt(), 0xFFE8A05E.toInt(), android.graphics.Shader.TileMode.CLAMP)
        c.drawPaint(p)
        p.shader = null
        val r = Random(5)
        for (i in 0 until 9) {
            val h = 90f + r.nextInt(120)
            p.color = 0xFF1B2338.toInt(); c.drawRect(i * 52f, 330f - h, i * 52f + 48f, 330f, p)
            p.color = 0xFFFFD98A.toInt()
            for (k in 0 until 4) if (r.nextBoolean()) c.drawRect(i * 52f + 10f, 340f - h + k * 26f, i * 52f + 22f, 354f - h + k * 26f, p)
        }
    }

    private fun puzzle(ms: Int) = PhotoEnPuzzle(PuzzleEngine(460, 330, 80, seed = 7L).also { it.prepare(chiffre(1, 4000)); it.watermark = "@boris · 23/12 21:05"; it.reveal(image(), 0L) }, 460f / 330f).also { it.secondes = ms }

    private fun ouverts(p: PhotoEnPuzzle) = listOf(
        m(1, "Hugo", GenreCercle.Photo, attend = false) { MessageCercleUi(it.id, false, it.nom, it.teinte, it.sentAt, it.genre, cipher = it.cipher, ouvert = true, peutOuvrir = true, photo = p) },
        vocal(2, VoixOuverte("m2", null).also { it.avance = 0.45f }),
        vocal(3, VoixOuverte("m3", null).also { it.avance = 0.7f; it.enPause = true; it.secondes = 21 }),
        texte(4, "Boris", "Oui @Maman, une bûche au chocolat !", listOf(4..9)),
    )

    @Test fun c04_photo_se_construit() { val p = puzzle(30); shot("04-photo-se-construit", ms = 900) { Ecran(ouverts(p)) } }
    @Test fun c05_photo_ouverte() { val p = puzzle(24); shot("05-photo-ouverte", ms = 4000) { Ecran(ouverts(p)) } }

    @Config(qualifiers = "fr-w390dp-h1100dp-xhdpi")
    @Test fun c06_eclair_fichier_video() = shot("06-eclair-fichier-video") {
        Ecran(
            listOf(
                MessageCercleUi("s", true, "", Color.Gray, at(21, 0), GenreCercle.Systeme, clair = "@Karim a rejoint le Cercle."),
                m(1, "Hugo", GenreCercle.Photo, mode = ReadMode.ECLAIR),
                MessageCercleUi("m2", false, "Théo", teinteCercle("Théo"), at(21, 2), GenreCercle.Texte, ReadMode.ECLAIR, ouvert = true),
                m(3, "Nadia", GenreCercle.Video),
                MessageCercleUi("m4", false, "Paul", teinteCercle("Paul"), at(21, 4), GenreCercle.Fichier, cipher = chiffre(9), attend = true, peutOuvrir = true, taille = 2_400_000),
                m(5, "Boris", GenreCercle.Photo, attend = false),
            ),
        )
    }

    @Test fun c07_alertes() = shot("07-alertes") {
        Ecran(demo(), alertes = listOf("Non signés par le responsable (ne reçoivent rien) : @Karim", "La clé de @Paul a changé : écriture bloquée."), onVoirMention = {})
    }

    @Test fun c08_mode_simple() = shot("08-mode-simple") {
        Ecran(
            listOf(
                m(1, "Hugo", GenreCercle.Photo, attend = false) { MessageCercleUi(it.id, false, it.nom, it.teinte, it.sentAt, it.genre, cipher = it.cipher, ouvert = true, peutOuvrir = true, photoSimple = PhotoClaire(image()).also { p -> p.montee = true }) },
                texte(2, "Maman", "@Boris tu apportes le dessert ?", listOf(0..5), cite = true, secondes = -1),
                texte(3, "Boris", "Bien sûr.", secondes = -1),
                texte(4, "Inès", null, mode = ReadMode.ECLAIR),
            ),
            detail = "12 membres · Mode simple",
        )
    }

    @Test fun c09_vide() = shot("09-vide") { Ecran(emptyList()) }

    // ---------------------------------------------------------------- Barre du bas

    @Test fun c10_plus() = shot("10-plus") { Ecran(demo()) { PanneauPlus({}, {}, {}, {}, {}, {}, {}); composer() } }

    // ---------------------------------------------------------------- Autocollants, modification

    private fun colle(id: Int, nom: String, code: String, connu: Boolean = true, attend: Boolean = false) =
        MessageCercleUi("m$id", nom == "Boris", nom, teinteCercle(nom), at(21, id), GenreCercle.Texte, cipher = chiffre(id), attend = attend, ouvert = !attend, autocollant = ContenuTexte.Autocollant(code, connu))

    @Test fun c11_autocollants() = shot("11-autocollants") {
        Ecran(listOf(colle(1, "Hugo", "chat-fete", attend = true), colle(2, "Boris", "panda-dodo"), colle(3, "Inès", "dragon-lune", connu = false)))
    }

    @Test fun c16_panneau_autocollants() {
        // Chargés avant l'affichage, et sans dépasser le cache : un portrait évincé se rechargerait sur un autre fil que l'horloge de test.
        aPrecharger = ordreAutocollants(Portraits.catalogue(RuntimeEnvironment.getApplication()).map { it.code }).take(16) + "ours-paris"
        shot("16-panneau-autocollants") {
            Ecran(demo()) { PanneauAutocollants({}, Modifier.padding(horizontal = 8.dp, vertical = 6.dp)); composer() }
        }
    }

    private fun modifie(id: Int, nom: String, clair: String?, apres: Boolean = false, modifiable: Boolean = false, revision: Int = 1) =
        MessageCercleUi("m$id", nom == "Boris", nom, teinteCercle(nom), at(21, id), GenreCercle.Texte, cipher = chiffre(id), ouvert = true, peutOuvrir = true, clair = clair, secondes = 24, etapeTri = 2300f, revision = revision, modifieApresLecture = apres, modifiable = modifiable)

    /** Appui long sur mon message récent : « Modifier ». */
    @Test fun c17_menu_modifier() {
        val faits = mutableListOf<String>()
        montrer {
            Ecran(listOf(modifie(1, "Maman", "Rendez-vous à 20 h", apres = true), modifie(2, "Hugo", null), modifie(3, "Boris", "J'apporte la buche", modifiable = true, revision = 0)), actions = ActionsCercle(modifier = { faits += it }))
        }
        compose.onNodeWithText("J'apporte la buche").performSemanticsAction(SemanticsActions.OnLongClick)
        repeat(2) { compose.waitForIdle(); compose.mainClock.advanceTimeBy(300) }
        photo("17-menu-modifier")
        compose.onNodeWithText("Modifier").performClick()
        assertEquals(listOf("m3"), faits)
    }

    @Composable
    private fun EnModification() = Ecran(listOf(modifie(2, "Hugo", null), modifie(3, "Boris", "J'apporte la buche", modifiable = true, revision = 0))) {
        ModificationEnCours(192, stringResource(R.string.modif_info_cercle)) {}
        composer(TextFieldValue("J'apporte la bûche"))
    }

    @Test fun c18_modification() = shot("18-modification") { EnModification() }

    @Config(qualifiers = "fr-w320dp-h568dp-xhdpi")
    @Test fun c19_modification_petit_grande_police() = shot("19-modification-petit", police = 1.8f) { EnModification() }

    @Test fun c12_mention() = shot("12-mention") {
        Ecran(demo()) { ListeMentions(listOf("Léa", "Hugo", "Inès", "Maman", "Théo").map { it to it.lowercase() }) {}; composer(TextFieldValue("Tu viens @", TextRange(10))) }
    }

    @Composable
    private fun formulaire() = SondageForm("On mange où ?", listOf("Chez Léa", "Au restaurant", ""), false, {}, { _, _ -> }, {}, {}, {}, {})

    @Test fun c13_sondage() = shot("13-sondage-creation") { Ecran(demo()) { formulaire() } }
    @Test fun c14_enregistrement() = shot("14-enregistrement") { Ecran(demo()) { RecordingBar(0.6f, "Vocal 0:07 / 1:00 · enregistré en mémoire") {} } }

    // ---------------------------------------------------------------- Infos, liste

    private fun membres(n: Int, alerte: Boolean = false) = nomsMembres.take(n).mapIndexed { i, nom ->
        MembreInfoUi(
            nom, if (nom == "Boris") "Vous" else "@$nom", teinteCercle(nom),
            role = when { nom == "Léa" -> "responsable"; alerte && nom == "Hugo" -> "clé de sécurité changée"; i > 6 -> "non vérifié"; nom == "Maman" -> "membre · message à ouvrir"; else -> "membre" },
            alerte = alerte && nom == "Hugo", attend = nom == "Maman", aVerifier = i > 6, fiche = alerte && nom == "Hugo", excluable = alerte && nom != "Léa",
        )
    }

    @Composable
    private fun Infos(n: Int, alerte: Boolean = false) = CircleInfoView(
        "Les Batignolles", "$n membres · responsable @Léa", membres(n, alerte), nomsMembres.associateWith { it }, if (alerte) listOf("@Karim") else emptyList(),
        if (alerte) listOf("La clé de @Hugo a changé : écriture bloquée.") else emptyList(), listOf(CoffreUi("v", "Code du portail", 3, 5, alerte)), alerte,
        if (alerte) "Paul" to "12345 67890 12345 67890 12345 67890" else null, null, {}, ActionsInfos(),
    )

    @Config(qualifiers = "fr-w390dp-h1500dp-xhdpi")
    @Test fun c20_infos() = shot("20-infos") { Infos(6) }

    @Config(qualifiers = "fr-w390dp-h2000dp-xhdpi")
    @Test fun c21_infos_13_alertes() = shot("21-infos-13-alertes") { Infos(13, alerte = true) }

    @Test fun c23_avertissement_version() = shot("23-avertissement-version") {
        Backdrop { Box(Modifier.fillMaxSize().padding(21.dp), contentAlignment = Alignment.Center) { AvertissementVersion() } }
    }

    @Test fun c22_liste() = shot("22-liste") {
        CirclesListView(
            listOf(
                CercleUi("batignolles", "Les Batignolles", nomsMembres.map { MembreUi(it, teinteCercle(it), attend = it == "Maman") }, "13 membres · On vous a cité", unread = true),
                CercleUi("roux", "Famille Roux", emptyList(), "5 membres · message scellé", unread = true),
                CercleUi("atelier", "Atelier céramique", emptyList(), "3 membres · calme"),
            ), 0, "De 3 à 13 proches. Le coffre s'ouvre à plusieurs.", true, null, {}, {},
        )
    }

    // ---------------------------------------------------------------- Petits écrans, grande police, anglais, clavier

    @Config(qualifiers = "fr-w320dp-h568dp-xhdpi")
    @Test fun c30_petit() = shot("30-petit") { Ecran(demo(), onAppel = {}) }

    @Config(qualifiers = "fr-w320dp-h568dp-xhdpi")
    @Test fun c31_petit_grande_police() = shot("31-petit-grande-police", police = 1.8f) { Ecran(demo()) }

    @Config(qualifiers = "fr-w360dp-h740dp-xhdpi")
    @Test fun c32_grande_police_plus() = shot("32-grande-police-plus", police = 1.8f) { Ecran(demo()) { PanneauPlus({}, {}, {}, {}, {}, {}, {}); composer() } }

    @Config(qualifiers = "fr-w320dp-h568dp-xhdpi")
    @Test fun c33_petit_vocal() = shot("33-petit-vocal", police = 1.3f) { Ecran(ouverts(puzzle(10)).drop(1), detail = "13 membres") }

    @Config(qualifiers = "en-w390dp-h844dp-xhdpi")
    @Test fun c34_anglais() = shot("34-anglais") { Ecran(demo(), detail = "12 members") { PanneauPlus({}, {}, {}, {}, {}, {}, {}); composer() } }

    private fun clavier(nom: String, dp: Int, bas: @Composable ColumnScope.() -> Unit) {
        var hote: View? = null
        montrer {
            hote = LocalView.current
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().imePadding()) { Ecran(demo(), bas = bas) }
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(WindowInsets.ime.asPaddingValues().calculateBottomPadding()).background(Color(0xFF3A3F47)))
            }
        }
        compose.runOnUiThread {
            val px = (dp * hote!!.resources.displayMetrics.density).toInt()
            ViewCompat.dispatchApplyWindowInsets(hote!!, WindowInsetsCompat.Builder().setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, px)).setVisible(WindowInsetsCompat.Type.ime(), true).build())
        }
        compose.mainClock.advanceTimeBy(600)
        photo(nom)
    }

    @Test fun c35_clavier_mention() {
        clavier("35-clavier-mention", 330) { ListeMentions(listOf("Léa" to "léa", "Maman" to "maman")) {}; composer(TextFieldValue("@", TextRange(1))) }
        val bas = compose.onNodeWithContentDescription("Message au Cercle").getUnclippedBoundsInRoot().bottom.value
        assertTrue("champ sous le clavier : $bas", bas <= 844 - 330 + 1f)
    }

    /** Le formulaire défile, ses boutons restent au-dessus du clavier. */
    @Config(qualifiers = "fr-w360dp-h640dp-xhdpi")
    @Test fun c36_clavier_sondage() {
        clavier("36-clavier-sondage", 300) { formulaire() }
        val bas = compose.onNodeWithText("Envoyer").getUnclippedBoundsInRoot().bottom.value
        assertTrue("bouton sous le clavier : $bas", bas <= 640 - 300 + 1f)
    }

    // ---------------------------------------------------------------- Comportement

    @Test fun touchers() {
        val faits = mutableListOf<String>()
        montrer {
            Ecran(demo(), actions = ActionsCercle(ouvrir = { faits += "ouvre $it" }, voter = { id, i -> faits += "vote $id $i" }), onInfos = { faits += "infos" })
        }
        compose.onAllNodesWithContentDescription("Appeler le Cercle").fetchSemanticsNodes().let { assertEquals("appel masqué", 0, it.size) }
        compose.onNodeWithText("Les Batignolles", substring = true).performClick()
        compose.onNodeWithContentDescription("Écouter le vocal").performClick()
        compose.onNode(hasText("Samedi midi")).performClick()
        assertEquals(listOf("infos", "ouvre m2", "vote m3 1"), faits)
    }

    @Test fun quiAVoteQuoi() {
        montrer { Ecran(listOf(sondage(3, "Léa", quand(1)))) }
        compose.onNodeWithText("Les membres voient qui a voté quoi.").performClick()
        // Horloge à l'arrêt : laisser passer le changement d'état avant de redessiner.
        repeat(2) { compose.waitForIdle(); compose.mainClock.advanceTimeBy(300) }
        compose.onNodeWithText("@Inès, @Maman, @Nadia, Vous").assertIsDisplayed()
        photo("15-qui-a-vote-quoi")
    }

    @Test fun sondageClosEtVoteLus() {
        montrer { Ecran(listOf(sondage(3, "Léa", quand(1, clos = true)))) }
        compose.onNode(hasText("Samedi midi")).assertIsSelected().assertIsNotEnabled()
        compose.onNodeWithText("Les membres voient qui a voté quoi.").assertIsDisplayed()
    }
}
