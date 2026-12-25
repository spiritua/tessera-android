package com.spiritua.tessera.ui.components

import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Dp
import com.spiritua.tessera.ui.theme.motionAllowed

/** L'animal seul, sans fenêtre : même mouvement que les portraits (respiration, tête, oreilles, clignement, rebond). */
internal class PeintreAutocollant {
    private val image = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val sommets = FloatArray(2 * (PortraitMath.COLS + 1) * (PortraitMath.LIGNES + 1))
    private val yeux = FloatArray(2 * 3 * 3)

    fun peindre(c: Canvas, cote: Float, info: Portraits.Info, img: Portraits.Images, t: Float, depuis: Float, mouvement: Float) {
        val ph = PortraitMath.phase(info.code)
        PortraitMath.maillage(t, ph, PortraitMath.gelee(t, ph, depuis) * mouvement, mouvement, sommets)
        for (i in sommets.indices) sommets[i] *= cote
        c.drawBitmapMesh(img.corps, PortraitMath.COLS, PortraitMath.LIGNES, sommets, 0, null, 0, image)
        val ferme = if (mouvement > 0f) PortraitMath.clignement(t, ph, info.effet == 1) else 0f
        if (ferme <= 0.02f || img.yeux == null) return
        for (l in 0..2) for (q in 0..2) {
            val u = (info.x0 + (info.x1 - info.x0) * q / 2f) / Portraits.COTE
            val v = (info.y0 + (info.y1 - info.y0) * l / 2f) / Portraits.COTE
            for (axe in 0..1) yeux[(l * 3 + q) * 2 + axe] = PortraitMath.surMaillage(sommets, u, v, axe)
        }
        image.alpha = (255 * ferme).toInt()
        c.drawBitmapMesh(img.yeux, 2, 2, yeux, 0, null, 0, image)
        image.alpha = 255
    }
}

/**
 * Autocollant animé. Il ne bouge que s'il est vraiment à l'écran (jamais sous un appel, ni si les animations sont
 * supprimées). [horloge] : horloge commune d'un panneau ; sinon la sienne. [toucher] : instant du dernier toucher.
 */
@Composable
fun AutocollantAnime(code: String, taille: Dp, modifier: Modifier = Modifier, horloge: (() -> Long)? = null, toucher: () -> Long = { 0L }) {
    val portrait = rememberPortrait(code)
    var visible by remember { mutableStateOf(false) }
    val anime = motionAllowed() && portrait != null && !VilleLumiere.couverte
    val sienne = rememberHorlogePortrait(anime && visible && horloge == null)
    val heure = horloge ?: sienne
    val peintre = remember { PeintreAutocollant() }
    Canvas(modifier.size(taille).onGloballyPositioned { visible = !it.boundsInWindow().isEmpty }) {
        val (info, img) = portrait ?: return@Canvas
        val ms = if (anime) heure() else 0L
        val tap = toucher()
        drawIntoCanvas {
            peintre.peindre(it.nativeCanvas, size.width, info, img, (ms % 3_600_000L) / 1000f, if (tap > 0L && anime) (ms - tap) / 1000f else 99f, if (anime) 1f else 0f)
        }
    }
}
