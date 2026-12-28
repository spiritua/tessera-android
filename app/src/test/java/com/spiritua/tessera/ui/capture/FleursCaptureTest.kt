package com.spiritua.tessera.ui.capture

import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.github.takahirom.roborazzi.captureRoboImage
import com.spiritua.tessera.fleurs.Accord
import com.spiritua.tessera.fleurs.AnneauVu
import com.spiritua.tessera.fleurs.Commentaire
import com.spiritua.tessera.fleurs.CommentaireVu
import com.spiritua.tessera.fleurs.FilCommentaires
import com.spiritua.tessera.fleurs.FleurVue
import com.spiritua.tessera.fleurs.Petale
import com.spiritua.tessera.fleurs.PetaleVu
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.LocalNavBarShown
import com.spiritua.tessera.ui.components.LocalSkyMoment
import com.spiritua.tessera.ui.components.NavCapsule
import com.spiritua.tessera.ui.fleurs.ActionsAnneau
import com.spiritua.tessera.ui.fleurs.ActionsChamp
import com.spiritua.tessera.ui.fleurs.AnneauOuvert
import com.spiritua.tessera.ui.fleurs.ChampDeFleurs
import com.spiritua.tessera.ui.fleurs.Choix
import com.spiritua.tessera.ui.fleurs.ComposerVue
import com.spiritua.tessera.ui.fleurs.ImagePetale
import com.spiritua.tessera.ui.fleurs.LecteurMedias
import com.spiritua.tessera.ui.fleurs.LocalMediasFleurs
import com.spiritua.tessera.ui.screens.ConvRowUi
import com.spiritua.tessera.ui.screens.ConversationListView
import com.spiritua.tessera.ui.screens.PreviewKind
import com.spiritua.tessera.ui.theme.LocalMotion
import com.spiritua.tessera.ui.theme.TesseraTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Captures de l'Anneau, du choix d'un pétale et du Champ de fleurs, avec des images de synthèse. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [30], qualifiers = "fr-w412dp-h915dp-xhdpi", application = Application::class)
class FleursCaptureTest {
    @get:Rule val compose = createComposeRule()
    private val out = File("build/nuit-captures").apply { mkdirs() }
    private val now = System.currentTimeMillis()

    private val teintes = listOf(0xFFB5651D, 0xFF2F6F8F, 0xFF7A3E6B, 0xFF3E7A4C, 0xFFC08A2E, 0xFF46509A, 0xFF9A4646, 0xFF2E8A86)
    private val medias = object : LecteurMedias {
        override val arrivees = MutableStateFlow(0)
        fun image(p: Petale, w: Int, h: Int): ImageBitmap = ImageBitmap(w, h).also { b ->
            val t = Color(teintes[p.id.toInt() % teintes.size])
            Canvas(b).drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { Brush.linearGradient(listOf(t, Color(0xFFF6EEC8)), Offset.Zero, Offset(w.toFloat(), h.toFloat())).applyTo(androidx.compose.ui.geometry.Size(w.toFloat(), h.toFloat()), this, 1f) })
        }
        override suspend fun vignette(p: Petale) = image(p, 200, 260)
        override suspend fun ouvrir(p: Petale) = ImagePetale(image(p, 600, 800), image(p, 24, 32))
    }

    private fun petale(i: Int, moi: Boolean, nom: String = "@lea", animal: String = "renard-chic", texte: String = "") =
        PetaleVu(Petale("$i", if (moi) "moi" else "lui", now, texte, cle = "", nonce = "", aad = "", fichier = "f$i"), moi, if (moi) "@boris" else nom, if (moi) "" else animal)
    private fun anneau(n: Int, uid: String = "lea", numero: Int = 2, efface: Int = 0) = AnneauVu(uid, "@$uid", "", numero, List(n) { petale(it, it % 2 == 0) }, if (n > 0) now + 14 * 3_600_000L else null, efface)
    private fun fil(id: String, qui: String, texte: String, moi: Boolean = false, efface: Boolean = false, rep: List<CommentaireVu> = emptyList()) = FilCommentaires(com(id, qui, texte, moi, efface), rep)
    private fun com(id: String, qui: String, texte: String, moi: Boolean = false, efface: Boolean = false) = CommentaireVu(Commentaire(id, null, qui, qui, "", texte, now - 7_200_000L, efface), moi, moi, false)
    private fun fleur(id: String = "a", accord: Accord = Accord.AUCUN, aMoi: Boolean = true, coms: List<FilCommentaires> = emptyList(), lucioles: Int = 0, maLuciole: Boolean = false) = FleurVue(
        id, listOf(FleurVue.PetalesDe("@lea", "", false, 4), FleurVue.PetalesDe("@boris", "", aMoi, 4)), aMoi, "lea",
        List(8) { petale(it, aMoi && it % 2 == 0, texte = if (it == 0) "Le premier café, enfin" else "") }, 2, now + 18 * 3_600_000L - 60_000, accord, false, aMoi, false, lucioles, maLuciole, coms,
    )
    private val rienA = ActionsAnneau({}, {}, { _, _ -> }, {}, {}, {}, {}, {})
    private fun rienC(vue: (String) -> Unit = {}, luciole: () -> Unit = {}) = ActionsChamp({}, { id, _ -> vue(id) }, {}, {}, {}, {}, { luciole() }, { _, _, _ -> }, { _, _ -> }, { _, _ -> })

    private fun shot(nom: String, avant: () -> Unit = {}, contenu: @Composable () -> Unit) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            Tr.init(LocalContext.current)
            CompositionLocalProvider(LocalMotion provides false, LocalSkyMoment provides EntryCaptureTest.NIGHT, LocalMediasFleurs provides medias) { TesseraTheme { contenu() } }
        }
        compose.mainClock.advanceTimeBy(400)
        avant()
        compose.mainClock.advanceTimeBy(300)
        compose.onRoot().captureRoboImage(File(out, "$nom.png").path)
    }

    @Test fun accueil() = shot("fleurs-1-accueil") {
        CompositionLocalProvider(LocalNavBarShown provides true) {
            Box(Modifier.fillMaxSize()) {
                Backdrop {
                    ConversationListView(
                        greeting = "Bonsoir, Boris", dateLine = "Dimanche 27 décembre · lune décroissante", meInitial = "B", query = "", onQuery = {}, proches = emptyList(), showAdd = true, onAdd = {}, onProche = {},
                        rows = listOf(
                            ConvRowUi("lea", "@lea", Color(0xFF5B4E80), "Nouveau message scellé", PreviewKind.Scelle, "17:41", true, anneau = anneau(4)),
                            ConvRowUi("maman", "@maman", Color(0xFF7A5A34), "Vocal scellé · 0:42", PreviewKind.Vocal, "15:15", false, anneau = anneau(1, "maman", 1)),
                            ConvRowUi("untrestreslongpseudo", "@untrestreslongpseudo", Color(0xFF3E6A5A), "Vous : message scellé · lu", PreviewKind.Simple, "Hier", false, anneau = anneau(0, "theo", 128)),
                        ),
                        onRow = {}, onProfile = {}, endLine = "C’est tout pour ce soir.", swarm = null,
                    )
                }
                NavCapsule("messages", {}, Modifier.align(Alignment.BottomCenter))
            }
        }
    }

    @Test fun anneau_en_cours() = shot("fleurs-2-anneau") { AnneauOuvert(anneau(4), null, null, now, false, rienA) }
    @Test fun anneau_vide() = shot("fleurs-3-anneau-vide") { AnneauOuvert(anneau(0, efface = 3), null, null, now, true, rienA) }
    @Test fun anneau_fleur() = shot("fleurs-4-eclose") { AnneauOuvert(anneau(0, numero = 3), fleur(), null, now, false, rienA) }
    @Test fun anneau_demande() = shot("fleurs-5-demande") { AnneauOuvert(anneau(0, numero = 3), fleur(accord = Accord.ATTENTE_MOI), null, now, false, rienA) }
    @Config(qualifiers = "fr-w1180dp-h820dp-land-xhdpi")
    @Test fun anneau_tablette() = shot("fleurs-6-tablette") { AnneauOuvert(anneau(5), null, null, now, false, rienA) }
    @Config(qualifiers = "fr-w320dp-h568dp-xhdpi")
    @Test fun anneau_petit() = shot("fleurs-7-petit-ecran") { AnneauOuvert(anneau(5), null, null, now, true, rienA) }

    @Test fun composer() = shot("fleurs-8-petale") {
        val p = petale(1, true).petale
        ComposerVue(Choix(medias.image(p, 400, 500), null, 400, 500, android.net.Uri.EMPTY, 42_000L), 12_000L, {}, listOf(anneau(4), anneau(1, "maman", 1), anneau(0, "theo", 1), anneau(8, "ines", 3)), setOf("lea"), null, false, {}, {}, {}, { _, _ -> })
    }
    @Test fun composer_vide() = shot("fleurs-13-sources") { ComposerVue(null, 0L, {}, listOf(anneau(4), anneau(1, "maman", 1)), setOf("lea"), null, false, {}, {}, {}, { _, _ -> }) }

    @Composable private fun camera(video: Boolean = false, filme: Boolean = false, ms: Long = 0L, permise: Boolean = true, pris: Choix? = null, gestes: MutableList<String> = mutableListOf()) =
        com.spiritua.tessera.ui.fleurs.CameraVue(permise, true, video, filme, true, ms, null, pris, {}, {}, {}, { gestes += "photo" }, { gestes += "filmer $it" }, { gestes += "arreter" }, {}, {}, {}) {
            if (pris == null && permise) androidx.compose.foundation.Image(medias.image(petale(1, true).petale, 600, 1200), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        }

    /** Une touche photographie ; maintenir filme et relâcher arrête, même hors du bouton. */
    @Test fun camera_gestes() {
        val gestes = mutableListOf<String>()
        shot("fleurs-14-camera", avant = {
            val b = { compose.onNodeWithContentDescription("Prendre la photo") }
            b().performTouchInput { down(center); advanceEventTime(80); up() }
            compose.mainClock.advanceTimeBy(500)
            b().performTouchInput { down(center) }
            compose.mainClock.advanceTimeBy(900)
            b().performTouchInput { moveBy(Offset(0f, -500f)); up() }
        }) { camera(gestes = gestes) }
        File(out, "fleurs-19-gestes.txt.png").writeText(gestes.toString())
        assertEquals(listOf("photo", "filmer true", "arreter"), gestes)
    }
    @Test fun camera_touche_video() {
        val gestes = mutableListOf<String>()
        shot("fleurs-15-camera-video", avant = { compose.onNodeWithContentDescription("Commencer la vidéo").performClick() }) { camera(video = true, gestes = gestes) }
        File(out, "fleurs-19-touche.txt.png").writeText(gestes.toString())
        assertEquals(listOf("filmer false"), gestes)
    }
    @Test fun camera_filme() = shot("fleurs-16-camera-filme") { camera(filme = true, ms = 4_200L) }
    @Test fun camera_revue() = shot("fleurs-17-camera-revue") { camera(pris = Choix(medias.image(petale(2, true).petale, 600, 900), null, 600, 900)) }
    @Test fun camera_refusee() = shot("fleurs-18-camera-refusee") { camera(permise = false) }

    @Test fun champ() {
        var vue = ""
        var poses = 0
        shot("fleurs-9-champ", avant = { compose.onNodeWithContentDescription("Poser une luciole, 6").performClick() }) {
            ChampDeFleurs(listOf(fleur(lucioles = 6), fleur("b", Accord.PUBLIQUE, false)), true, null, now, { "@lea" }, rienC({ vue = it }) { poses++ })
        }
        assertEquals("a", vue); assertEquals(1, poses)
    }

    @Test fun champ_demande() = shot("fleurs-10-champ-demande") { ChampDeFleurs(listOf(fleur(accord = Accord.ATTENTE_MOI, lucioles = 1, maLuciole = true)), true, null, now, { "@lea" }, rienC()) }
    @Test fun champ_fin() = shot("fleurs-11-champ-vide") { ChampDeFleurs(emptyList(), true, null, now, { "" }, rienC()) }

    @Test fun commentaires() = shot("fleurs-12-commentaires", avant = { compose.onNodeWithContentDescription("4 commentaires").performClick(); compose.mainClock.advanceTimeBy(300); compose.onNodeWithText("Le chat du voisin, toujours là").assertExists() }) {
        val f = fleur(accord = Accord.PUBLIQUE, coms = listOf(
            fil("1", "lea", "Le pont est magnifique ce soir", rep = listOf(com("2", "hugo", "On t’emmène la prochaine fois !"))),
            fil("3", "maman", "", efface = true, rep = listOf(com("4", "ines", "Le chat du voisin, toujours là"))),
            fil("5", "boris", "Merci !", moi = true),
        ))
        ChampDeFleurs(listOf(f), true, null, now, { "@lea" }, rienC())
    }

    /** Le vrai assemblage, avec le vrai moteur : tirer la fleur, refermer, ouvrir un Anneau et le choix d'un pétale. */
    @Test fun assemblage() {
        lateinit var ui: com.spiritua.tessera.ui.fleurs.FleursUi
        compose.setContent {
            Tr.init(LocalContext.current)
            val container = androidx.compose.runtime.remember { com.spiritua.tessera.di.AppContainer(org.robolectric.RuntimeEnvironment.getApplication()) }
            CompositionLocalProvider(LocalMotion provides false, LocalSkyMoment provides EntryCaptureTest.NIGHT) {
                TesseraTheme {
                    ui = com.spiritua.tessera.ui.fleurs.rememberFleursUi()
                    Box(Modifier.fillMaxSize()) {
                        NavCapsule("messages", {}, Modifier.align(Alignment.BottomCenter)) { com.spiritua.tessera.ui.fleurs.FleurBarre(ui, 0) }
                        com.spiritua.tessera.ui.fleurs.FleursHost(container, ui, true) {}
                    }
                }
            }
        }
        compose.mainClock.autoAdvance = false
        // Horloge figée : l'écriture d'un état hors d'un geste doit être annoncée à Compose à la main.
        fun poser(f: () -> Unit) { f(); androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications() }
        fun passer(ms: Long = 800) = repeat(2) { compose.mainClock.advanceTimeBy(ms); compose.runOnIdle { } }
        passer()
        val fleur = { compose.onNodeWithContentDescription("Ouvrir le Champ de fleurs") }
        fleur().performTouchInput { down(center); repeat(10) { moveBy(Offset(0f, -8f), 60) }; up() }
        passer()
        assertEquals("petit tirage : le Champ redescend", 0f, ui.leve)
        fleur().performTouchInput { down(center); repeat(12) { moveBy(Offset(0f, -60f), 30) }; up() }
        passer()
        assertEquals(true, ui.plein)
        compose.onNodeWithText("Aucune fleur pour l’instant").assertExists()
        compose.onNodeWithContentDescription("Fermer le Champ de fleurs").performClick(); passer()
        assertEquals(0f, ui.leve)
        compose.runOnIdle { poser { ui.ouvrir("lea", null) } }; passer()
        compose.onRoot().captureRoboImage(File(out, "fleurs-20-assemblage.png").path)
        compose.onNodeWithText("Poser le pétale 1").performClick(); passer()
        compose.onNodeWithText("Ton pétale").assertExists()
        compose.runOnIdle { poser { ui.composer = null; ui.anneau = null } }; passer()
        fleur().performClick(); passer()
        assertEquals(true, ui.plein)
    }

    /** Repérage temporaire : où le geste se perd. */
    @Test fun zz_reperage() {
        val j = StringBuilder()
        fun essai(nom: String, m: Modifier) = m.pointerInputTest(nom, j)
        var ecran by androidx.compose.runtime.mutableStateOf(0)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            Tr.init(LocalContext.current)
            CompositionLocalProvider(LocalMotion provides false, LocalMediasFleurs provides medias) { TesseraTheme {
                when (ecran) {
                    0 -> Box(essai("seul", Modifier.fillMaxSize()))
                    1 -> Box(Modifier.fillMaxSize().clickableTest { j.append("clic parent\n") }) { Box(essai("enfant", Modifier.fillMaxSize())) }
                    2 -> Box(essai("autour", Modifier.fillMaxSize())) { com.spiritua.tessera.ui.fleurs.CameraVue(true, true, true, false, false, 0, null, null, { j.append("mode\n") }, { j.append("tourner\n") }, {}, { j.append("photo\n") }, { j.append("filmer $it\n") }, { j.append("arreter\n") }, {}, {}, { j.append("fermer\n") }) {} }
                }
            } }
        }
        for (e in 0..2) {
            j.append("== $e\n")
            compose.runOnIdle { ecran = e; androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications() }
            repeat(3) { compose.mainClock.advanceTimeBy(100); compose.runOnIdle {} }
            if (e < 2) compose.onRoot().performTouchInput { down(center); advanceEventTime(50); up() }
            else {
                val n = compose.onNodeWithContentDescription("Commencer la vidéo")
                j.append(n.fetchSemanticsNode().boundsInRoot).append('\n')
                n.performClick(); j.append("-- toucher separe\n")
                n.performTouchInput { down(center) }; compose.mainClock.advanceTimeBy(100); n.performTouchInput { up() }
                j.append("-- semantique\n"); n.fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsActions.OnClick].action?.invoke()
                compose.onNodeWithContentDescription("Changer de caméra").performClick()
            }
            compose.mainClock.advanceTimeBy(200)
        }
        File(out, "fleurs-19-reperage.txt.png").writeText(j.toString())
    }
    private fun Modifier.clickableTest(f: () -> Unit) = this.then(Modifier.clickable(onClick = f))
    private fun Modifier.pointerInputTest(nom: String, j: StringBuilder) = this.then(Modifier.pointerInput(Unit) {
        awaitPointerEventScope { while (true) { val e = awaitPointerEvent(); j.append(nom).append(' ').append(e.type).append(' ').append(e.changes.map { "${it.pressed}/${it.isConsumed}/${it.position}" }).append('\n') } }
    })
}
