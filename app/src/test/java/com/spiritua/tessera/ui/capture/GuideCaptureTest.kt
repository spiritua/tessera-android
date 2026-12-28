package com.spiritua.tessera.ui.capture

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.LocalSkyMoment
import com.spiritua.tessera.ui.guide.GuideCatalog
import com.spiritua.tessera.ui.guide.GuideLibraryView
import com.spiritua.tessera.ui.guide.GuidePlayer
import com.spiritua.tessera.ui.guide.GuideWelcome
import com.spiritua.tessera.ui.guide.LecturePlayer
import com.spiritua.tessera.ui.guide.LigneDeTemps
import com.spiritua.tessera.ui.guide.SceneAt
import com.spiritua.tessera.ui.theme.LocalMotion
import com.spiritua.tessera.ui.theme.TesseraTheme
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam

/**
 * Guide « Apprendre Luzelle » : bibliothèque, proposition d'accueil, lecteur de 3 tutoriels à 3 instants,
 * diapositive « Supprimer les animations », et l'image de fin de chaque étape de chaque tutoriel (relevé des
 * positions) et images de la vidéo de démonstration du tutoriel 3 (12 images/s,
 * JPEG), assemblées ensuite en MP4. Images : app/build/nuit-captures/guide-*.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [30], qualifiers = "fr-w412dp-h915dp-xhdpi", application = Application::class)
class GuideCaptureTest {

    @get:Rule val compose = createComposeRule()

    private val out = File("build/nuit-captures").apply { mkdirs() }

    private fun setContent(content: @Composable () -> Unit) {
        compose.mainClock.autoAdvance = false
        Tr.init(RuntimeEnvironment.getApplication())
        compose.setContent {
            CompositionLocalProvider(LocalMotion provides false, LocalSkyMoment provides EntryCaptureTest.NIGHT) {
                TesseraTheme { content() }
            }
        }
        compose.mainClock.advanceTimeBy(200)
    }

    private fun shot(name: String, scale: Double = 1.0, content: @Composable () -> Unit) {
        setContent(content)
        compose.onRoot().captureRoboImage(File(out, "$name.png").path, roborazziOptions = options(scale))
    }

    /** Laisse la composition rattraper un changement d'état (plusieurs images : changement d'écran compris). */
    private fun avancer() {
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        repeat(4) { compose.mainClock.advanceTimeByFrame() }
        compose.waitForIdle()
    }

    private fun options(scale: Double) = RoborazziOptions(recordOptions = RoborazziOptions.RecordOptions(resizeScale = scale))

    @Test fun g01_bibliotheque() = shot("guide-01-bibliotheque") {
        GuideLibraryView(vus = setOf("compte", "message"), onBack = {}, onParcours = {}, onTuto = {})
    }

    @Test fun g02_bienvenue() = shot("guide-02-bienvenue") {
        Box(Modifier.fillMaxSize()) {
            Backdrop { }
            GuideWelcome(onStart = {})
        }
    }

    /** Lecteur figé à [ms] (lecture en pause : pas d'horloge). */
    private fun lecteur(name: String, id: String, ms: Float, mouvement: Boolean = true, diapo: Int = 0) = shot(name) {
        val tuto = GuideCatalog.parId(id)!!
        val l = LecturePlayer(tuto, debut = ms, lecture = true).also { it.diapo = diapo }
        GuidePlayer(l, onClose = {}, onSuite = null, suiteTitre = null, onFini = {}, horloge = false, mouvement = mouvement)
    }

    @Test fun g10_message_a() = lecteur("guide-10-message-a", "message", 7_200f)
    @Test fun g11_message_b() = lecteur("guide-11-message-b", "message", 15_900f)
    @Test fun g12_message_c() = lecteur("guide-12-message-c", "message", 21_800f)

    @Test fun g20_medias_a() = lecteur("guide-20-medias-a", "medias", 12_600f)
    @Test fun g21_medias_b() = lecteur("guide-21-medias-b", "medias", 16_800f)
    @Test fun g22_medias_c() = lecteur("guide-22-medias-c", "medias", 27_500f)

    @Test fun g30_proche_a() = lecteur("guide-30-proche-a", "proche", 6_500f)
    @Test fun g31_proche_b() = lecteur("guide-31-proche-b", "proche", 15_600f)
    @Test fun g32_proche_c() = lecteur("guide-32-proche-c", "proche", 21_000f)

    @Test fun g50_guetteur_a() = lecteur("guide-50-guetteur-a", "guetteur", 5_000f)
    @Test fun g51_guetteur_b() = lecteur("guide-51-guetteur-b", "guetteur", 10_500f)
    @Test fun g52_guetteur_c() = lecteur("guide-52-guetteur-c", "guetteur", 13_300f)
    @Test fun g53_guetteur_d() = lecteur("guide-53-guetteur-d", "guetteur", 16_000f)
    @Test fun g54_guetteur_e() = lecteur("guide-54-guetteur-e", "guetteur", 22_000f)
    @Test fun g55_supprimer() = lecteur("guide-55-supprimer", "supprimer", 4_500f)

    @Test fun g60_anneau_a() = lecteur("guide-60-anneau-a", "anneau", 4_000f)
    @Test fun g61_anneau_b() = lecteur("guide-61-anneau-b", "anneau", 18_500f)
    @Test fun g62_anneau_c() = lecteur("guide-62-anneau-c", "anneau", 31_500f)
    @Test fun g63_champ_a() = lecteur("guide-63-champ-a", "champ", 2_000f)
    @Test fun g64_champ_b() = lecteur("guide-64-champ-b", "champ", 9_000f)
    @Test fun g65_champ_c() = lecteur("guide-65-champ-c", "champ", 20_500f)

    /** « Supprimer les animations » : diapositive fixe. */
    @Test fun g40_diapo() = lecteur("guide-40-diapositive", "retrait", 0f, mouvement = false, diapo = 2)

    /** Fin de chaque étape de chaque tutoriel (écran réduit de moitié) : relevé des positions du doigt et des zones. */
    @Test fun g90_etapes() {
        assumeTrue("Relevé des étapes : workflow « Guide — captures et vidéo »", System.getenv("TUTO_VIDEO") == "1")
        var cible by mutableFloatStateOf(0f)
        var tuto by androidx.compose.runtime.mutableStateOf(GuideCatalog.tous.first())
        setContent {
            Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black), contentAlignment = Alignment.TopStart) {
                SceneAt(LigneDeTemps(tuto), cible, 412.dp, fixe = true)
            }
        }
        for (t in GuideCatalog.tous) {
            val ligne = LigneDeTemps(t)
            for (r in ligne.reperes) {
                compose.runOnIdle { tuto = t; cible = r.debut.toFloat() }
                avancer()
                compose.onRoot().captureRoboImage(File(out, "guide-etape-${t.id}-${r.index + 1}.png").path, roborazziOptions = options(0.5))
            }
        }
    }

    /** Images de la vidéo de démonstration du tutoriel 3, au même minutage que le lecteur (12 images/s). */
    @Test fun g99_video_message() {
        assumeTrue("Vidéo : workflow « Guide — captures et vidéo »", System.getenv("TUTO_VIDEO") == "1")
        val dir = File(out, "guide-video").apply { mkdirs() }
        val tuto = GuideCatalog.parId("message")!!
        val l = LecturePlayer(tuto, debut = 0f, lecture = true)
        setContent { GuidePlayer(l, onClose = {}, onSuite = null, suiteTitre = null, onFini = {}, horloge = false, mouvement = true) }
        val fps = 12
        val n = tuto.dureeMs * fps / 1000 + fps / 2
        val tmp = File(dir, "tmp.png")
        val writer = ImageIO.getImageWritersByFormatName("jpg").next()
        for (i in 0..n) {
            compose.runOnIdle { l.position = (i * 1000f / fps).coerceAtMost(tuto.dureeMs.toFloat()) }
            avancer()
            compose.onRoot().captureRoboImage(tmp.path, roborazziOptions = options(0.66))
            val img = ImageIO.read(tmp)
            val rgb = java.awt.image.BufferedImage(img.width, img.height, java.awt.image.BufferedImage.TYPE_INT_RGB)
            rgb.graphics.drawImage(img, 0, 0, null)
            val f = File(dir, "f%04d.jpg".format(i))
            ImageIO.createImageOutputStream(f).use { ios ->
                writer.output = ios
                val p = writer.defaultWriteParam.apply { compressionMode = ImageWriteParam.MODE_EXPLICIT; compressionQuality = 0.9f }
                writer.write(null, IIOImage(rgb, null, null), p)
            }
        }
        tmp.delete()
        writer.dispose()
    }
}
