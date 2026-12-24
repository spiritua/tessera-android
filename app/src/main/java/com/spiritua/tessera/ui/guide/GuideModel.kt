package com.spiritua.tessera.ui.guide

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect

// =====================================================================================================
// « Apprendre Luzelle » : tutoriels animés joués comme des vidéos.
//
// Un tutoriel est une LISTE D'ÉTAPES déclaratives : un écran (vrais composants de l'appli, données d'exemple),
// un geste du doigt fantôme (la luciole), une zone mise en lumière, un texte court et une durée. Le lecteur
// (GuidePlayer) en tire une ligne de temps : tout est fonction du temps de lecture, donc la lecture, la pause,
// le saut de ±10 s, la vitesse et les captures sont exacts et reproductibles.
//
// Repère : l'écran du téléphone miniature mesure [PHONE_W] × [PHONE_H] dp (celui des planches, 412 × 915) ;
// positions et zones sont données dans ce repère, en dp.
// =====================================================================================================

const val PHONE_W = 412f
const val PHONE_H = 915f

/** Temps local d'une étape : [ms] depuis son début, [p] = ms / durée (0..1). */
class StepTime(val ms: Float, val duration: Float) {
    val p: Float get() = if (duration <= 0f) 1f else (ms / duration).coerceIn(0f, 1f)

    /** Progression 0..1 entre [fromMs] et [toMs] (temps local), adoucie. */
    fun between(fromMs: Float, toMs: Float): Float =
        if (toMs <= fromMs) (if (ms >= toMs) 1f else 0f) else ease(((ms - fromMs) / (toMs - fromMs)).coerceIn(0f, 1f))

    /** Vrai une fois [atMs] passé. */
    fun after(atMs: Float): Boolean = ms >= atMs

    companion object {
        /** Fin d'étape : l'image fixe des diapositives (« Supprimer les animations »). */
        fun end(duration: Float) = StepTime(duration, duration)
        fun ease(x: Float): Float = x * x * (3f - 2f * x)
    }
}

/**
 * Un écran du téléphone miniature. [key] : deux étapes consécutives au même [key] gardent l'écran (pas de fondu).
 * [draw] reçoit le temps local de l'étape (saisie qui avance, interrupteur qui bascule…).
 */
class Ecran(val key: String, val draw: @Composable (StepTime) -> Unit)

/** Geste du doigt fantôme (positions en dp dans le repère du téléphone). */
sealed interface Geste {
    /** Position où le doigt se trouve à la fin de l'étape (point de départ de l'étape suivante). */
    val fin: Offset?

    /** Pas de doigt (il s'éteint doucement). */
    data object Aucun : Geste { override val fin: Offset? = null }

    /** Le doigt rejoint [at] puis touche à [atMs] (halo de lueur). */
    data class Toucher(val at: Offset, val atMs: Float = 900f) : Geste { override val fin: Offset? = at }

    /** Plusieurs touches successives (clavier, code) : une toutes les [everyMs] à partir de [fromMs]. */
    data class Taper(val points: List<Offset>, val fromMs: Float = 700f, val everyMs: Float = 420f) : Geste {
        override val fin: Offset? = points.lastOrNull()
    }

    /** Appui maintenu en [from], glissé jusqu'à [to] entre [fromMs] et [toMs] (révélation sous le doigt). */
    data class Glisser(val from: Offset, val to: Offset, val fromMs: Float = 900f, val toMs: Float = 2600f) : Geste {
        override val fin: Offset? = to
    }

    /** Pincement à deux doigts autour de [centre] : l'écart passe de [ecartDebut] à [ecartFin] dp entre [fromMs] et [toMs]. */
    data class Pincer(val centre: Offset, val ecartDebut: Float, val ecartFin: Float, val fromMs: Float = 900f, val toMs: Float = 2_800f) : Geste {
        override val fin: Offset? = centre
        fun ecart(t: StepTime): Float = ecartDebut + (ecartFin - ecartDebut) * t.between(fromMs, toMs)
    }

    /** Le doigt se pose et désigne [at] sans toucher (lecture d'une zone). */
    data class Montrer(val at: Offset) : Geste { override val fin: Offset? = at }
}

/** Une étape : écran, geste, zone en lumière (repère du téléphone, dp), texte (sous-titre et TalkBack), durée. */
class Etape(
    val ecran: Ecran,
    @StringRes val texte: Int,
    val dureeMs: Int = 4_500,
    val geste: Geste = Geste.Aucun,
    val lumiere: Rect? = null,
)

/** Un tutoriel : identifiant stable (préférences « vu »), titre, résumé, couverture (illustration), étapes. */
class Tutoriel(
    val id: String,
    @StringRes val titre: Int,
    @StringRes val resume: Int,
    @DrawableRes val couverture: Int,
    val etapes: List<Etape>,
) {
    val dureeMs: Int get() = etapes.sumOf { it.dureeMs }
}

/** Une étape repérée sur la ligne de temps d'un tutoriel. */
class Repere(val index: Int, val debut: Int, val etape: Etape)

/** Ligne de temps : début de chaque étape (ms), recherche de l'étape à un instant donné. */
class LigneDeTemps(val tuto: Tutoriel) {
    val reperes: List<Repere> = run {
        var t = 0
        tuto.etapes.mapIndexed { i, e -> Repere(i, t, e).also { t += e.dureeMs } }
    }
    val duree: Int = tuto.dureeMs

    fun at(ms: Float): Repere {
        val t = ms.coerceIn(0f, duree.toFloat())
        return reperes.lastOrNull { it.debut <= t } ?: reperes.first()
    }

    fun debutEtape(index: Int): Int = reperes[index.coerceIn(0, reperes.lastIndex)].debut
}

/** Rectangle en dp du repère téléphone. */
fun zone(left: Float, top: Float, width: Float, height: Float) = Rect(left, top, left + width, top + height)

/** Point en dp du repère téléphone. */
fun pt(x: Float, y: Float) = Offset(x, y)
