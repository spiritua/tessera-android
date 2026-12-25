package com.spiritua.tessera.ui.capture

import android.Manifest
import android.app.Application
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.spiritua.tessera.calls.AppelsGroupe
import com.spiritua.tessera.calls.AppelsGroupe.EnCours
import com.spiritua.tessera.calls.AppelsGroupe.Erreur
import com.spiritua.tessera.calls.AppelsGroupe.Etat
import com.spiritua.tessera.calls.AppelsGroupe.Manque
import com.spiritua.tessera.calls.AppelsGroupe.Participant
import com.spiritua.tessera.calls.AppelsGroupe.Phase
import com.spiritua.tessera.calls.AppelsGroupe.PhaseParticipant
import com.spiritua.tessera.calls.CallSignal
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.LocalSkyMoment
import com.spiritua.tessera.ui.components.Portraits
import com.spiritua.tessera.ui.components.Toits
import com.spiritua.tessera.ui.screens.AccordDirectView
import com.spiritua.tessera.ui.screens.ActionsAppelGroupe
import com.spiritua.tessera.ui.screens.AppelEnCoursUi
import com.spiritua.tessera.ui.screens.AppelGroupeHote
import com.spiritua.tessera.ui.screens.AppelGroupeView
import com.spiritua.tessera.ui.screens.BandeauAppelEnCours
import com.spiritua.tessera.ui.screens.BandeauAppelManque
import com.spiritua.tessera.ui.screens.CercleEnTete
import com.spiritua.tessera.ui.screens.CercleUi
import com.spiritua.tessera.ui.screens.CirclesListView
import com.spiritua.tessera.ui.screens.DepartAppelView
import com.spiritua.tessera.ui.screens.EcranOpaque
import com.spiritua.tessera.ui.screens.FinGroupeView
import com.spiritua.tessera.ui.screens.GrilleAppel
import com.spiritua.tessera.ui.screens.MembreUi
import com.spiritua.tessera.ui.screens.MicroRefuseView
import com.spiritua.tessera.ui.screens.MoiAppel
import com.spiritua.tessera.ui.screens.ParticipantView
import com.spiritua.tessera.ui.screens.ReducedCallPill
import com.spiritua.tessera.ui.screens.SonnerieGroupeView
import com.spiritua.tessera.ui.screens.teinteCercle
import com.spiritua.tessera.ui.theme.LocalMotion
import com.spiritua.tessera.ui.theme.TesseraTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.webrtc.EglBase
import org.webrtc.VideoSink
import java.io.File

/**
 * Appel de groupe, d'après la démonstration validée (onglet « Appel ») : chaque état, puis les gestes.
 * Images : app/build/nuit-captures/appelgroupe-*.png.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [30], qualifiers = "fr-w390dp-h768dp-xhdpi", application = Application::class)
class AppelGroupeCaptureTest {
    @get:Rule val compose = createComposeRule()
    private val out = File("build/nuit-captures").apply { mkdirs() }
    private val moi = MoiAppel("moi", "renard-naturel")
    private val gens = listOf(
        "Hugo" to "tigre-sport", "Léa" to "chat-paris", "Inès" to "lapin-pluie", "Maman" to "koala-hiver", "Théo" to "ours-soiree",
        "Nadia" to "panda-dodo", "Paul" to "lion-soiree", "Sam" to "chien-sport", "Zoé" to null, "Ana" to null, "Karim" to null, "Lou" to null,
    )

    private fun montrer(police: Float? = null, content: @Composable () -> Unit) {
        val app = RuntimeEnvironment.getApplication()
        (gens.mapNotNull { it.second } + "renard-naturel").forEach { c -> Portraits.info(app, c)?.let { Portraits.charger(app, it) } }
        Portraits.catalogue(app).filter { it.tenue == "paris" }.forEach { Portraits.charger(app, it) }
        compose.mainClock.autoAdvance = false
        compose.setContent {
            Tr.init(LocalContext.current)
            val d = LocalDensity.current
            CompositionLocalProvider(
                LocalMotion provides false, LocalSkyMoment provides EntryCaptureTest.NIGHT,
                LocalDensity provides if (police == null) d else Density(d.density, police),
            ) { TesseraTheme { content() } }
        }
        compose.mainClock.advanceTimeBy(500)
    }

    private fun photo(nom: String) = compose.onRoot().captureRoboImage(File(out, "appelgroupe-$nom.png").path)
    private fun shot(nom: String, police: Float? = null, content: @Composable () -> Unit) { montrer(police, content); photo(nom) }

    private fun p(i: Int, phase: PhaseParticipant = PhaseParticipant.CONNECTE, f: (Participant) -> Participant = { it }) =
        f(Participant("u$i", "@" + gens[i].first, contact = true, phase = phase, animal = gens[i].second, verification = CallSignal.verificationEmojis("a$i", "b", "c")))

    private fun groupe(n: Int, parle: Int = -1) = (0 until n - 1).map { i -> p(i) { it.copy(parle = i == parle, niveau = if (i == parle) 0.6f else 0f) } }
    private fun etat(gens: List<Participant>, f: (Etat) -> Etat = { it }) = f(Etat(Phase.ACTIF, "c", "Les Batignolles", "a", participants = gens, hautParleur = true, actifDepuis = 1L))

    @Composable
    private fun Appel(e: Etat, statut: String = "00:04, chiffré de bout en bout", note: String? = null, actions: ActionsAppelGroupe = ActionsAppelGroupe()) =
        AppelGroupeView(e, moi, statut, actions, note) { Image(it) }

    /** Une fausse image de caméra. */
    @Composable
    private fun BoxScope.Image(uid: String) = Canvas(Modifier.fillMaxSize()) {
        val c = teinteCercle(uid)
        drawRect(Brush.verticalGradient(listOf(c, Color(0xFFE0B48A))))
        drawCircle(Color(0xFFF2D3B3), size.minDimension * 0.22f, Offset(size.width / 2, size.height * 0.42f))
        drawCircle(Color(0xFF3A4A6A), size.minDimension * 0.42f, Offset(size.width / 2, size.height * 1.05f))
    }

    // ---------------------------------------------------------------- La grille

    @Test fun a01_demonstration() = shot("01-demonstration") { Appel(etat(groupe(6, parle = 4))) }
    @Test fun a02_deux() = shot("02-deux") { Appel(etat(groupe(2, parle = 0))) }
    @Test fun a03_trois() = shot("03-trois") { Appel(etat(groupe(3)) { it.copy(jeParle = true) }) }
    @Test fun a04_quatre() = shot("04-quatre") { Appel(etat(groupe(4, parle = 1))) }
    @Test fun a05_sept() = shot("05-sept") { Appel(etat(groupe(7, parle = 5))) }
    @Test fun a06_huit() = shot("06-huit") { Appel(etat(groupe(8, parle = 2)) { it.copy(microCoupe = true, hautParleur = false) }) }

    @Test fun a07_video() = shot("07-video") {
        Appel(etat(groupe(4, parle = 1).map { it.copy(cameraAllumee = true) }) { it.copy(cameraAllumee = true, video = true) })
    }

    @Test fun a08_video_melee() = shot("08-video-melee") {
        Appel(etat(groupe(6, parle = 2).mapIndexed { i, x -> x.copy(cameraAllumee = i % 2 == 0, microCoupe = i == 1 || i == 2) }) { it.copy(cameraAllumee = true, video = true) })
    }

    @Test fun a09_video_deux() = shot("09-video-deux") { Appel(etat(groupe(2, parle = 0).map { it.copy(cameraAllumee = true) }) { it.copy(cameraAllumee = true) }) }

    // ---------------------------------------------------------------- Étapes et incidents

    @Test fun b01_lancement_cercle_de_13() = shot("10-lancement-13") {
        Appel(etat((0 until 12).map { p(it, PhaseParticipant.SONNE) }) { it.copy(phase = Phase.LANCEMENT) }, "Ça sonne…")
    }

    @Test fun b02_incidents() = shot("11-incidents") {
        Appel(
            etat(
                listOf(
                    p(0) { it.copy(parle = true) }, p(1, PhaseParticipant.CONNEXION), p(2, PhaseParticipant.RECONNEXION),
                    p(3, PhaseParticipant.ECHEC) { it.copy(erreur = Erreur.INJOIGNABLE) }, p(4, PhaseParticipant.ECHEC) { it.copy(erreur = Erreur.ACCORD_REQUIS, contact = false) },
                ),
            ),
            note = "Caméra refusée : vous êtes en audio.",
        )
    }

    @Test fun b03_fin() = shot("12-fin") { FinGroupeView("batignolles", "Les Batignolles", "Appel terminé : il ne reste que vous.") {} }
    @Test fun b04_fin_complet() = shot("13-fin-complet") { FinGroupeView("batignolles", "Les Batignolles", "Appel complet : 8 personnes au plus.") {} }

    @Test fun b05_reduit() = shot("14-reduit") {
        Backdrop(toits = Toits.Conversation) { ReducedCallPill("Les Batignolles", "00:04, chiffré de bout en bout", true, {}, {}) }
    }

    // ---------------------------------------------------------------- Feuilles

    @Composable private fun Sur(feuille: @Composable () -> Unit) = Box { Appel(etat(groupe(6, parle = 4))); feuille() }
    @Composable private fun SurCercle(feuille: @Composable () -> Unit) = Backdrop(toits = Toits.Conversation, lune = false) {
        CercleEnTete("batignolles", "Les Batignolles", "12 membres", false, {}, {}, {}); feuille()
    }

    @Test fun c01_verification() = shot("20-verification") { Sur { ParticipantView(p(4) { it.copy(relaye = true) }, {}, {}) } }
    @Test fun c02_verification_directe() = shot("21-verification-directe") { Sur { ParticipantView(p(1) { it.copy(relaye = false) }, {}, {}) } }
    @Test fun c03_echec() = shot("22-fiche-echec") { Sur { ParticipantView(p(3, PhaseParticipant.ECHEC) { it.copy(erreur = Erreur.INJOIGNABLE) }, {}, {}) } }
    @Test fun c04_relais_absent() = shot("23-fiche-relais-absent") { Sur { ParticipantView(p(3, PhaseParticipant.ECHEC) { it.copy(erreur = Erreur.RELAIS_ABSENT) }, {}, {}) } }
    @Test fun c05_accord() = shot("24-accord-direct") { Sur { AccordDirectView("@Nadia", {}, {}) } }
    @Test fun c06_depart() = shot("25-depart") { SurCercle { DepartAppelView("Les Batignolles", 5, false, false, emptyList(), false, {}, {}) } }
    @Test fun c07_depart_13_relais() = shot("26-depart-13-relais") { SurCercle { DepartAppelView("Les Batignolles", 13, false, false, emptyList(), true, {}, {}) } }
    @Test fun c08_rejoindre() = shot("27-rejoindre") { SurCercle { DepartAppelView("Les Batignolles", 12, true, false, listOf("@Hugo", "@Léa", "@Théo", "@Paul"), false, {}, {}) } }
    @Test fun c09_complet() = shot("28-complet") { SurCercle { DepartAppelView("Les Batignolles", 12, true, true, listOf("@Hugo", "@Léa"), false, {}, {}) } }
    @Test fun c10_micro() = shot("29-micro-refuse") { SurCercle { MicroRefuseView(false, {}, {}) } }
    @Test fun c11_micro_bloque() = shot("30-micro-bloque") { SurCercle { MicroRefuseView(true, {}, {}) } }

    // ---------------------------------------------------------------- Sonnerie et bandeaux

    @Test fun d01_sonnerie() = shot("40-sonnerie") { SonnerieGroupeView("Les Batignolles", "@Théo", "u4", "ours-soiree", false, listOf("@Théo"), null, {}, {}) }
    @Test fun d02_sonnerie_video() = shot("41-sonnerie-video") { SonnerieGroupeView("Les Batignolles", "@Théo", "u4", "ours-soiree", true, listOf("@Théo", "@Léa", "@Hugo"), null, {}, {}) }

    private val enCours = AppelEnCoursUi("batignolles", "Appel en cours", listOf("@Hugo", "@Léa", "@Théo"), false, false)
    @Test fun d03_bandeau_cercle() = shot("42-bandeau-cercle") {
        Backdrop(toits = Toits.Conversation, lune = false) {
            Column {
                CercleEnTete("batignolles", "Les Batignolles", "12 membres", false, {}, {}, {})
                BandeauAppelEnCours(enCours, {}, Modifier.padding(horizontal = 13.dp, vertical = 5.dp))
                BandeauAppelEnCours(enCours.copy(titre = "Appel vidéo en cours", video = true, complet = true), {}, Modifier.padding(horizontal = 13.dp, vertical = 5.dp))
            }
        }
    }

    @Test fun d04_bandeau_liste() = shot("43-bandeau-liste") {
        CirclesListView(
            listOf(CercleUi("batignolles", "Les Batignolles", gens.take(5).map { MembreUi(it.first, teinteCercle(it.first)) }, "5 membres · calme"), CercleUi("roux", "Famille Roux", emptyList(), "5 membres · calme")),
            0, "De 3 à 13 proches.", true, null, {}, {}, listOf(enCours.copy(titre = "Les Batignolles")), {},
        )
    }

    @Test fun d05_manque() = shot("44-manque") { Backdrop { BandeauAppelManque("Les Batignolles", "@Théo", "21:04", false, {}, {}) } }

    // ---------------------------------------------------------------- Petits écrans, grande police, large, anglais

    @Config(qualifiers = "fr-w320dp-h568dp-xhdpi")
    @Test fun e01_petit_huit() = shot("50-petit-huit") { Appel(etat(groupe(8, parle = 2))) }

    @Config(qualifiers = "fr-w320dp-h568dp-xhdpi")
    @Test fun e02_petit_grande_police() = shot("51-petit-grande-police", 1.8f) { Appel(etat(listOf(p(0) { it.copy(parle = true) }, p(1), p(2, PhaseParticipant.ECHEC) { it.copy(erreur = Erreur.INJOIGNABLE) }, p(3), p(4)))) }

    @Config(qualifiers = "fr-w320dp-h568dp-xhdpi")
    @Test fun e03_petit_verification() = shot("52-petit-verification", 1.8f) { Sur { ParticipantView(p(4) { it.copy(relaye = true) }, {}, {}) } }

    @Config(qualifiers = "fr-w320dp-h568dp-xhdpi")
    @Test fun e04_petit_accord() = shot("53-petit-accord", 1.8f) { Sur { AccordDirectView("@Nadia", {}, {}) } }

    @Config(qualifiers = "fr-w320dp-h568dp-xhdpi")
    @Test fun e05_petit_sonnerie() = shot("54-petit-sonnerie", 1.8f) { SonnerieGroupeView("Les Batignolles", "@Théo", "u4", "ours-soiree", true, listOf("@Théo", "@Léa", "@Hugo"), null, {}, {}) }

    @Config(qualifiers = "fr-w320dp-h568dp-xhdpi")
    @Test fun e06_petit_depart() = shot("55-petit-depart", 1.8f) { SurCercle { DepartAppelView("Les Batignolles", 13, false, false, emptyList(), true, {}, {}) } }

    @Config(qualifiers = "fr-w960dp-h540dp-land-xhdpi")
    @Test fun e07_paysage() = shot("56-paysage") { Appel(etat(groupe(7, parle = 1))) }

    @Config(qualifiers = "en-w390dp-h768dp-xhdpi")
    @Test fun e08_anglais() = shot("57-anglais") { Sur { ParticipantView(p(4) { it.copy(relaye = false) }, {}, {}) } }

    // ---------------------------------------------------------------- Règles de la grille

    @Test fun grille() {
        for (n in 2..8) for (large in listOf(false, true)) {
            val c = GrilleAppel.colonnes(n, large); val l = GrilleAppel.lignes(n, c)
            assertTrue("$n dans $c x $l", c * l >= n && c * (l - 1) < n)
        }
        assertEquals(2 to 3, GrilleAppel.colonnes(6, false).let { it to GrilleAppel.lignes(6, it) })
        // Un Cercle de 13 qui sonne : 7 autres au plus, ceux qui ont répondu d'abord.
        val tous = (0 until 12).map { p(it, if (it >= 10) PhaseParticipant.CONNECTE else PhaseParticipant.SONNE) }
        assertEquals(listOf("u10", "u11", "u0", "u1", "u2", "u3", "u4"), GrilleAppel.montres(tous).map { it.uid })
    }

    // ---------------------------------------------------------------- Gestes, TalkBack

    @Test fun commandesAvecUnDoigtQuiTremble() {
        val vus = mutableListOf<String>()
        montrer {
            EcranOpaque {
                Appel(
                    etat(listOf(p(0) { it.copy(parle = true, microCoupe = true) }, p(1, PhaseParticipant.ECHEC) { it.copy(erreur = Erreur.INJOIGNABLE) })) { it.copy(cameraAllumee = true) },
                    actions = ActionsAppelGroupe({ vus += "reduire" }, { vus += "micro" }, { vus += "son" }, { vus += "camera" }, { vus += "retourner" }, { vus += "raccrocher" }, { vus += "relancer $it" }, { vus += "voir $it" }),
                )
            }
        }
        for (d in listOf("Réduire l'appel", "Couper le micro", "Haut-parleur activé", "Couper la caméra", "Retourner la caméra", "Raccrocher", "Relancer, Léa", "Hugo, parle, micro coupé")) {
            compose.onNodeWithContentDescription(d).assertIsDisplayed().performTouchInput { down(center); repeat(5) { moveBy(Offset(1.5f, 1f)) }; up() }
            compose.mainClock.advanceTimeBy(100)
        }
        assertEquals(listOf("reduire", "micro", "son", "camera", "retourner", "raccrocher", "relancer u1", "voir u0"), vus)
    }

    /** Moteur factice : note les commandes, l'écran suit les états qu'on lui donne. */
    private class Moteur : AppelsGroupe {
        val vus = mutableListOf<String>()
        override val etat = MutableStateFlow(Etat())
        override val enCours = MutableStateFlow<List<EnCours>>(emptyList())
        override val manques = MutableStateFlow<List<Manque>>(emptyList())
        override val eglContext: EglBase.Context? = null
        override fun lancer(cid: String, video: Boolean) { vus += "lancer $cid $video" }
        override fun rejoindre(cid: String, camera: Boolean) { vus += "rejoindre $cid $camera" }
        override fun accepter(camera: Boolean) { vus += "accepter $camera" }
        override fun raccrocher() { vus += "raccrocher" }
        override fun fermer() { vus += "fermer" }
        override fun oublierManques() { vus += "oublier"; manques.value = emptyList() }
        override fun basculerMicro() { vus += "micro" }
        override fun basculerCamera() { vus += "camera" }
        override fun retournerCamera() { vus += "retourner" }
        override fun basculerHautParleur() { vus += "son" }
        override fun relancer(uid: String?) { vus += "relancer $uid" }
        override fun accepterConnexionDirecte(uid: String) { vus += "direct $uid" }
        override fun imageLocale(sink: VideoSink?) = Unit
        override fun imageDistante(uid: String, sink: VideoSink?) = Unit
    }

    private var demande by mutableStateOf<String?>(null)
    private fun hote(m: Moteur) = montrer {
        AppelGroupeHote(m, moi, demande, { demande = it }, { "Les Batignolles" to 5 }, { _, u -> gens.getOrNull(u.drop(1).toIntOrNull() ?: 0)?.first ?: u }, { _, _ -> null }, relaisSeulement = false)
    }
    /** Deux fois : un état changé hors de l'écran n'est vu qu'au passage suivant (horloge manuelle). */
    private fun pause() = repeat(2) { compose.waitForIdle(); compose.mainClock.advanceTimeBy(500) }
    private fun toucher(texte: String) { compose.onNodeWithText(texte).performClick(); pause() }
    private fun toucherImage(d: String) { compose.onNodeWithContentDescription(d).performClick(); pause() }
    private fun autoriser(vararg p: String) = shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(*p)

    @Test fun audioOuVideoAvantDAppeler() {
        autoriser(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
        val m = Moteur()
        hote(m)
        demande = "c"; pause()
        toucherImage("Appel vidéo")
        assertEquals(listOf("lancer c true"), m.vus)
        assertEquals(null, demande)
        // Un appel a commencé entre-temps : on le rejoint, sans faire sonner.
        m.enCours.value = listOf(EnCours("c", "a", listOf("u0", "u1"), false, complet = false))
        demande = "c"; pause()
        compose.onNodeWithText("Rejoindre l'appel").assertIsDisplayed()
        toucherImage("Appel audio")
        assertEquals("rejoindre c false", m.vus.last())
        // Complet : la limite est expliquée, rien ne part.
        m.enCours.value = listOf(EnCours("c", "a", (0..7).map { "u$it" }, false, complet = true))
        demande = "c"; pause()
        toucher("Fermer")
        assertEquals(2, m.vus.size)
    }

    @Test fun accordPersonneParPersonne() {
        autoriser(Manifest.permission.RECORD_AUDIO)
        val m = Moteur()
        hote(m)
        fun requis(i: Int) = p(i, PhaseParticipant.ECHEC) { it.copy(contact = false, erreur = Erreur.ACCORD_REQUIS) }
        m.etat.value = etat(listOf(p(0), requis(1), requis(2))); pause()
        compose.onNodeWithText("Vous connecter directement à Léa ?").assertIsDisplayed()
        toucher("Ne pas me connecter")
        assertTrue("refuser n'envoie rien", m.vus.isEmpty())
        // La question suivante concerne une autre personne ; accepter ne vaut que pour elle.
        compose.onNodeWithText("Vous connecter directement à Inès ?").assertIsDisplayed()
        toucher("Accepter pour cet appel")
        assertEquals(listOf("direct u2"), m.vus)
        m.etat.value = etat(listOf(p(0), requis(1), p(2))); pause()
        compose.onNodeWithText("Vous connecter directement à Léa ?").assertDoesNotExist()
        // Changer d'avis : la question revient, rien ne se relie sans réponse.
        toucherImage("Choisir, Léa")
        compose.onNodeWithText("Vous connecter directement à Léa ?").assertIsDisplayed()
        assertEquals(1, m.vus.size)
    }

    @Test fun sonnerieFicheEtReduction() {
        autoriser(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
        val m = Moteur()
        hote(m)
        m.etat.value = Etat(Phase.SONNE, "c", "Les Batignolles", "a", lancePar = "u0", video = true); pause()
        compose.onNodeWithText("Hugo appelle le Cercle").assertIsDisplayed()
        toucherImage("Répondre sans caméra")
        toucherImage("Répondre en vidéo")
        assertEquals(listOf("accepter false", "accepter true"), m.vus)
        m.etat.value = etat(groupe(3)); pause()
        toucherImage("Hugo")
        compose.onNodeWithText("Lisez ces 4 emojis à voix haute. Si Hugo voit les mêmes, personne ne peut vous écouter.").assertIsDisplayed()
        toucher("Fermer")
        toucherImage("Réduire l'appel")
        compose.onNodeWithContentDescription("Raccrocher").assertIsDisplayed()
        compose.onNodeWithContentDescription("Couper le micro").assertDoesNotExist()
        // La fin revient en grand, avec sa raison.
        m.etat.value = Etat(Phase.TERMINE, "c", "Les Batignolles", message = "Appel complet : 8 personnes au plus."); pause()
        compose.onNodeWithText("Appel complet : 8 personnes au plus.").assertIsDisplayed()
        toucher("Fermer")
        assertEquals("fermer", m.vus.last())
        m.etat.value = Etat(); m.manques.value = listOf(Manque("c", "Les Batignolles", "u0", "@Hugo", 0L, false)); pause()
        toucher("Rappeler")
        assertEquals("oublier", m.vus.last())
        assertEquals("c", demande)
    }

    @Test fun microRefuse() {
        val m = Moteur()
        hote(m)
        demande = "c"; pause()
        toucherImage("Appel audio")
        compose.waitForIdle()
        assertTrue("rien ne part sans micro", m.vus.isEmpty())
    }
}
