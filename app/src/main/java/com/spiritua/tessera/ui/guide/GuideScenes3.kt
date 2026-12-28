package com.spiritua.tessera.ui.guide

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.graphics.scale
import com.spiritua.tessera.R
import com.spiritua.tessera.fleurs.Accord
import com.spiritua.tessera.fleurs.AnneauVu
import com.spiritua.tessera.fleurs.Commentaire
import com.spiritua.tessera.fleurs.CommentaireVu
import com.spiritua.tessera.fleurs.FilCommentaires
import com.spiritua.tessera.fleurs.FleurVue
import com.spiritua.tessera.fleurs.Petale
import com.spiritua.tessera.fleurs.PetaleVu
import com.spiritua.tessera.ui.fleurs.ActionsAnneau
import com.spiritua.tessera.ui.fleurs.ActionsChamp
import com.spiritua.tessera.ui.fleurs.AnneauOuvert
import com.spiritua.tessera.ui.fleurs.CameraVue
import com.spiritua.tessera.ui.fleurs.ChampDeFleurs
import com.spiritua.tessera.ui.fleurs.ComposerVue
import com.spiritua.tessera.ui.fleurs.ImagePetale
import com.spiritua.tessera.ui.fleurs.LecteurMedias
import com.spiritua.tessera.ui.fleurs.LocalMediasFleurs
import com.spiritua.tessera.ui.fleurs.LocalVitrine
import com.spiritua.tessera.ui.fleurs.Vitrine
import kotlinx.coroutines.flow.MutableStateFlow

// =====================================================================================================
// Écrans des démonstrations : l'Anneau, l'appareil photo et le Champ de fleurs (vrais composants, en vitrine :
// rien ne joue seul). Les photos des pétales sont les illustrations du guide.
// =====================================================================================================

private val PHOTOS = intArrayOf(
    R.drawable.guide_couv_12, R.drawable.guide_couv_06, R.drawable.guide_couv_02, R.drawable.guide_couv_10,
    R.drawable.guide_couv_11, R.drawable.guide_couv_05, R.drawable.guide_couv_15, R.drawable.guide_couv_07,
)

private const val HEURE = 3_600_000L

/** Les photos d'exemple. */
private class MediasDemo(private val context: Context) : LecteurMedias {
    override val arrivees = MutableStateFlow(0)
    private val images = LruCache<Int, ImageBitmap>(12)

    private fun lire(i: Int, reduction: Int): Bitmap =
        BitmapFactory.decodeResource(context.resources, PHOTOS[i], BitmapFactory.Options().apply { inSampleSize = reduction; inScaled = false })

    override suspend fun vignette(p: Petale): ImageBitmap {
        val i = p.id.toInt()
        return images[i] ?: lire(i, 2).asImageBitmap().also { images.put(i, it) }
    }

    override suspend fun ouvrir(p: Petale): ImagePetale = lire(p.id.toInt(), 1).let { ImagePetale(it.asImageBitmap(), it.scale(24, 14).asImageBitmap()) }
}

@Composable
private fun Scene(vitrine: Vitrine = Vitrine(), contenu: @Composable () -> Unit) {
    val context = LocalContext.current
    val medias = remember { MediasDemo(context) }
    CompositionLocalProvider(LocalMediasFleurs provides medias, LocalVitrine provides vitrine, content = contenu)
}

private fun petales(n: Int, premier: String = "", moi: String = "Camille", autre: String = "Léa", amis: Boolean = false) = List(n) { i ->
    val deMoi = !amis && i % 2 == 0
    PetaleVu(Petale("$i", if (deMoi) "moi" else "lui", 0L, if (i == 0) premier else "", cle = "", nonce = "", aad = "", fichier = "f$i"), deMoi, if (i % 2 == 0) moi else autre, "")
}

/** Anneau d'exemple avec [n] pétales. */
internal fun anneauDemo(n: Int, nom: String = "Léa", numero: Int = 3): AnneauVu =
    AnneauVu(nom, nom, "", numero, petales(n, autre = nom), if (n > 0) System.currentTimeMillis() + (if (n == 1) 24 else 14) * HEURE - 60_000L else null)

private val SansAnneau = ActionsAnneau({}, {}, { _, _ -> }, {}, {}, {}, {}, {})
private val SansChamp = ActionsChamp({}, { _, _ -> }, {}, {}, {}, {}, {}, { _, _, _ -> }, { _, _ -> }, { _, _ -> })

/** La fleur de Camille et Léa, ou celle que deux proches ont montrée ([amis]). */
@Composable
private fun fleurDemo(accord: Accord, amis: Boolean = false, lucioles: Int = 0, maLuciole: Boolean = false, commentaires: List<FilCommentaires> = emptyList()): FleurVue {
    val texte = stringResource(R.string.guide_ex_petale)
    val gens = if (amis) listOf(FleurVue.PetalesDe("Hugo", "", false, 4), FleurVue.PetalesDe("Inès", "", false, 4))
    else listOf(FleurVue.PetalesDe("Léa", "", false, 4), FleurVue.PetalesDe("Camille", "", true, 4))
    return FleurVue(
        "demo", gens, !amis, "lea", if (amis) petales(8, texte, "Hugo", "Inès", true) else petales(8, texte), 3,
        System.currentTimeMillis() + 18 * HEURE - 60_000L, accord, false, !amis, true, lucioles, maLuciole, commentaires,
    )
}

/** L'Anneau de Léa en grand, avec [n] pétales. */
@Composable
fun EcranAnneau(n: Int) = Scene { AnneauOuvert(remember(n) { anneauDemo(n) }, null, null, System.currentTimeMillis(), false, SansAnneau) }

/** La fleur éclose, et ce qu'on en décide. */
@Composable
fun EcranFleurEclose(accord: Accord) = Scene { AnneauOuvert(remember { anneauDemo(0, numero = 4) }, fleurDemo(accord), null, System.currentTimeMillis(), false, SansAnneau) }

/** Le choix d'une image, par-dessus l'Anneau. */
@Composable
fun EcranChoixPetale() = Scene {
    Box(Modifier.fillMaxSize()) {
        AnneauOuvert(remember { anneauDemo(4) }, null, null, System.currentTimeMillis(), false, SansAnneau)
        ComposerVue(null, 0L, {}, remember { listOf(anneauDemo(4), anneauDemo(1, "Maman", 1), anneauDemo(0, "Inès", 1)) }, setOf("Léa"), null, false, {}, {}, {}, { _, _ -> })
    }
}

/** L'appareil photo ; [filmeMs] : temps filmé, null si rien ne tourne. */
@Composable
fun EcranAppareilPhoto(filmeMs: Long?) {
    val context = LocalContext.current
    val vue = remember { BitmapFactory.decodeResource(context.resources, R.drawable.guide_couv_02, BitmapFactory.Options().apply { inScaled = false }).asImageBitmap() }
    CameraVue(true, true, false, filmeMs != null, true, filmeMs ?: 0L, null, null, {}, {}, {}, {}, {}, {}, {}, {}, {}) {
        Image(vue, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

/**
 * Le Champ de fleurs. [amis] : fleur montrée par deux proches ; [petale] : celui qu'on regarde ; [fils] : commentaires
 * ouverts, avec ce nombre de messages (null : fermés).
 */
@Composable
fun EcranChamp(petale: Int, amis: Boolean = true, maLuciole: Boolean = false, fils: Int? = null, accord: Accord = Accord.PUBLIQUE) = Scene(Vitrine(petale, fils != null)) {
    val now = System.currentTimeMillis()
    @Composable fun dit(id: String, nom: String, texte: Int, minutes: Int, moi: Boolean = false) =
        CommentaireVu(Commentaire(id, null, nom, nom, "", stringResource(texte), now - minutes * 60_000L), moi, moi, false)
    val tous = listOf(
        FilCommentaires(dit("1", "lea", R.string.guide_ex_com1, 120), listOf(dit("2", "hugo", R.string.guide_ex_com2, 60))),
        FilCommentaires(dit("3", "camille", R.string.guide_ex_com3, 0, moi = true), emptyList()),
    )
    val f = fleurDemo(accord, amis, 6 + if (maLuciole) 1 else 0, maLuciole, tous.take(fils ?: 1))
    ChampDeFleurs(listOf(f), true, null, now, { "Léa" }, SansChamp)
}

/** Le Champ qui monte par-dessus l'accueil : [p] de 0 (accueil) à 1 (entièrement levé). */
@Composable
fun EcranChampMonte(p: Float) = Box(Modifier.fillMaxSize()) {
    EcranConversations()
    if (p > 0f) Box(Modifier.fillMaxSize().graphicsLayer { translationY = (1f - p) * size.height }) { EcranChamp(0) }
}
