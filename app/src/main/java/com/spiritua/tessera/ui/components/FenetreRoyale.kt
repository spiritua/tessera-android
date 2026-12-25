package com.spiritua.tessera.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spiritua.tessera.ui.theme.SerifFamily
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.motionAllowed
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin
import androidx.compose.ui.graphics.lerp as melange

/** Repère du cadre peint (cadre_royal.webp) : 624 × 665, ouverture en plein cintre de 412 de large. */
private const val CL = 624f
private const val CH = 665f
const val RATIO_FENETRE = CL / CH

/** Fonds bonbon, clair au centre et profond au bord ; choisis d'après l'animal pour bien le détacher. */
private val FONDS = listOf(
    0xFFFFC74D to 0xFFD9521F, 0xFFFF80B8 to 0xFF9E1F73, 0xFF6BADFF to 0xFF1F2E8C, 0xFFC28CFF to 0xFF522499, 0xFF9EF280 to 0xFF147359, 0xFF73F2F2 to 0xFF0D618C, 0xFFFF856B to 0xFF9E1433,
)
private val FOND_EFFET = intArrayOf(4, 3, 2, 5, 5, 1, 2, 5)

/** Dessin de la fenêtre : fond, rideaux, cadre, animal, balcon, effets. Une instance par fenêtre (peintures réutilisées). */
internal class PeintreFenetre {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val image = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val calque = Paint()
    private val arche = Path().apply {
        moveTo(104f, 662f); lineTo(104f, 352f); arcTo(RectF(104f, 150f, 520f, 554f), 180f, 180f); lineTo(520f, 662f); close()
    }
    private val rideau = Path()
    private val forme = Path()
    private val sommets = FloatArray(2 * (PortraitMath.COLS + 1) * (PortraitMath.LIGNES + 1))
    private val yeux = FloatArray(2 * 3 * 3)
    private val zone = RectF()
    private val decoupe = Rect()
    private val velours = LinearGradient(0f, 0f, 17f, 0f, intArrayOf(0xFF5E0512.toInt(), 0xFFC81E38.toInt(), 0xFF7A0A1C.toInt()), null, Shader.TileMode.MIRROR)
    private val barre = LinearGradient(-70f, 0f, 70f, 40f, intArrayOf(0x00FFF7E0, 0x66FFF7E0, 0x00FFF7E0), null, Shader.TileMode.CLAMP)
    private val haloLampe = RadialGradient(312f, 352f, 400f, intArrayOf(0x00F0B651, 0x80F0B651.toInt(), 0x26F0B651, 0x00F0B651), floatArrayOf(0.60f, 0.70f, 0.85f, 1f), Shader.TileMode.CLAMP)
    private var fondCle = 0L
    private var fond: Shader? = null
    private var filtreLum = -1f
    private var filtreAnimal: ColorMatrixColorFilter? = null
    private var filtreCadre: ColorMatrixColorFilter? = null

    private fun h(n: Float): Float { val v = sin(n * 91.7f) * 4375.5f; return v - floor(v) }

    private fun filtres(lum: Float) {
        if (abs(lum - filtreLum) < 0.01f) return
        filtreLum = lum
        fun f(k: Float) = if (k > 0.99f) null else ColorMatrixColorFilter(ColorMatrix().apply { setScale(k * 0.98f, k, k * 1.04f, 1f) })
        filtreAnimal = f(0.82f + 0.18f * lum)
        filtreCadre = f(0.72f + 0.28f * lum)
    }

    /**
     * [lum] : 0 éteinte, 1 allumée (un message attend). [ouverture] : rideaux, 0 fermés, 1 ouverts. [grand] : effets et
     * balcon devant l'animal ; en petit, l'animal passe devant pour rester lisible.
     */
    fun peindre(
        c: Canvas, largeur: Float, cadre: Bitmap?, info: Portraits.Info?, img: Portraits.Images?, couleur: Int,
        t: Float, depuis: Float, lum: Float, ouverture: Float, grand: Boolean, mouvement: Float,
    ) {
        val k = largeur / CL
        val ph = PortraitMath.phase(info?.code ?: "luzelle")
        filtres(lum)
        val racine = c.save()
        c.scale(k, k)
        if (lum > 0.01f) {
            p.shader = haloLampe; p.alpha = (255 * lum).toInt()
            c.drawCircle(312f, 352f, 400f, p); p.alpha = 255
        }
        // Intérieur
        val s1 = c.save()
        c.clipPath(arche)
        val (clair, sombre) = if (info != null) FONDS[FOND_EFFET[info.effet.coerceIn(0, 7)].let { if (info.animal == "renard" && it == 0) 4 else it }].let { it.first.toInt() to it.second.toInt() }
        else melange(Color(couleur), Color(0xFFFFE0A0), 0.55f * lum).toArgb() to melange(Color(couleur), TColors.Nuit3, 0.55f * (1f - lum)).toArgb()
        val f = 0.40f + 0.62f * lum
        val cle = (clair.toLong() shl 32) xor (sombre.toLong() and 0xFFFFFFFFL) xor ((lum * 24).toLong() shl 20)
        if (fond == null || cle != fondCle) {
            fondCle = cle
            fun a(x: Int) = Color(x).let { Color((it.red * f).coerceAtMost(1f), (it.green * f).coerceAtMost(1f), (it.blue * f + 0.06f * (1 - lum)).coerceAtMost(1f)) }.toArgb()
            fond = RadialGradient(312f, 400f, 330f, a(clair), a(sombre), Shader.TileMode.CLAMP)
        }
        p.shader = fond
        c.drawRect(100f, 140f, 524f, 664f, p)
        p.shader = null
        if (grand) for (i in 0 until 6) {
            val n = i + ph * 13f
            val y = h(n + 3f) - t * (0.02f + 0.03f * h(n + 5f))
            p.color = 0x22FFFFFF
            c.drawCircle(110f + 400f * h(n), 150f + 510f * (y - floor(y)), 8f + 20f * h(n + 7f), p)
        }
        if (info != null && ouverture > 0.98f) rideaux(c, t, 1f, lum)
        c.restoreToCount(s1)
        // Cadre (tout sauf le balcon quand il passe devant)
        val r = RectF(0f, 0f, CL, CH)
        image.colorFilter = filtreCadre
        if (cadre != null) c.drawBitmap(cadre, null, r, image)
        // Animal
        if (info != null && img != null) {
            val cote = if (grand) 500f else 570f
            val x0 = 312f - cote / 2
            val y0 = 660f - cote
            image.colorFilter = null
            PortraitMath.maillage(t, ph, PortraitMath.gelee(t, ph, depuis) * mouvement, mouvement, sommets)
            for (i in sommets.indices step 2) { sommets[i] = x0 + sommets[i] * cote; sommets[i + 1] = y0 + sommets[i + 1] * cote }
            val fermes = ouverture <= 0.98f
            val s2 = if (fermes) c.save().also { c.clipPath(arche) } else -1
            val couche = grand && mouvement > 0f
            // Le filtre porte sur le calque : appliqué au maillage lui-même, l'animal peut ne pas être dessiné.
            calque.colorFilter = filtreAnimal
            val s3 = if (couche || filtreAnimal != null) c.saveLayer(0f, 0f, CL, CH, calque) else -1
            c.drawBitmapMesh(img.corps, PortraitMath.COLS, PortraitMath.LIGNES, sommets, 0, null, 0, image)
            val cl = if (mouvement > 0f) PortraitMath.clignement(t, ph, info.effet == 1) else 0f
            if (cl > 0.02f && img.yeux != null) {
                image.alpha = (255 * cl).toInt()
                for (l in 0..2) for (q in 0..2) {
                    point((info.x0 + (info.x1 - info.x0) * q / 2f) / Portraits.COTE, (info.y0 + (info.y1 - info.y0) * l / 2f) / Portraits.COTE)
                    yeux[(l * 3 + q) * 2] = px; yeux[(l * 3 + q) * 2 + 1] = py
                }
                c.drawBitmapMesh(img.yeux, 2, 2, yeux, 0, null, 0, image)
                image.alpha = 255
            }
            if (couche) {
                // Reflet de sucre qui traverse l'animal
                val b = (t * 0.19f + ph).let { it - floor(it) } * 2200f - 700f
                if (b in -100f..760f) {
                    p.shader = barre; p.xfermode = SUR
                    val s4 = c.save(); c.translate(b, 0f); c.rotate(24f); c.drawRect(-70f, -400f, 70f, 1100f, p); c.restoreToCount(s4)
                    p.shader = null; p.xfermode = null
                }
            }
            if (s3 != -1) c.restoreToCount(s3)
            if (fermes) { rideaux(c, t, ouverture, lum); c.restoreToCount(s2) }
            if (grand && cadre != null) {
                // Balcon devant l'animal
                image.colorFilter = filtreCadre
                val e = cadre.width / CL
                decoupe.set((80 * e).toInt(), (577 * e).toInt(), (544 * e).toInt(), cadre.height)
                zone.set(80f, 577f, 544f, CH)
                c.drawBitmap(cadre, decoupe, zone, image)
            }
            if (grand && !fermes && mouvement > 0f) { val s5 = c.save(); c.clipPath(arche); effets(c, info.effet, t); c.restoreToCount(s5); eclats(c, t, ph) }
        }
        image.colorFilter = null
        c.restoreToCount(racine)
    }

    private var px = 0f
    private var py = 0f

    /** Position d'un point de l'image dans le maillage déformé (interpolation bilinéaire). */
    private fun point(u: Float, v: Float) {
        val x = u * PortraitMath.COLS; val y = v * PortraitMath.LIGNES
        val c = x.toInt().coerceAtMost(PortraitMath.COLS - 1); val l = y.toInt().coerceAtMost(PortraitMath.LIGNES - 1)
        val a = x - c; val b = y - l; val n = PortraitMath.COLS + 1
        fun m(i: Int): Float {
            val p0 = (l * n + c) * 2 + i; val p1 = p0 + 2; val p2 = p0 + n * 2; val p3 = p2 + 2
            return (sommets[p0] * (1 - a) + sommets[p1] * a) * (1 - b) + (sommets[p2] * (1 - a) + sommets[p3] * a) * b
        }
        px = m(0); py = m(1)
    }

    private fun rideaux(c: Canvas, t: Float, ouverture: Float, lum: Float) {
        for (sens in intArrayOf(-1, 1)) {
            rideau.rewind()
            for (i in 0..14) {
                val y = 140f + 524f * i / 14f
                val hy = ((y - 140f) / 430f).coerceIn(0f, 1f)
                val ouvert = 0.60f + 0.34f * (hy / 0.62f).coerceIn(0f, 1f).pow(1.4f) - 0.10f * ((hy - 0.62f) / 0.38f).coerceIn(0f, 1f) + 0.012f * sin(t * 1.3f + hy * 5f)
                val x = 312f + sens * 206f * (-0.02f + (ouvert + 0.02f) * ouverture)
                if (i == 0) rideau.moveTo(x, y) else rideau.lineTo(x, y)
            }
            forme.set(rideau); forme.lineTo(312f + sens * 216f, 664f); forme.lineTo(312f + sens * 216f, 140f); forme.close()
            p.shader = velours; p.alpha = (255 * (0.62f + 0.38f * lum)).toInt()
            p.style = Paint.Style.FILL
            if (lum < 0.99f) { p.shader = null; p.color = 0xFF3A0610.toInt(); c.drawPath(forme, p); p.shader = velours; p.alpha = (255 * (0.55f + 0.45f * lum)).toInt() }
            c.drawPath(forme, p)
            p.shader = null; p.style = Paint.Style.STROKE; p.strokeWidth = 7f; p.color = 0xFFF2C660.toInt(); p.alpha = (255 * (0.6f + 0.4f * lum)).toInt()
            c.drawPath(rideau, p)
            p.style = Paint.Style.FILL; p.alpha = 255
        }
    }

    private fun eclats(c: Canvas, t: Float, ph: Float) {
        for (i in 0 until 4) {
            val n = i * 3f + ph * 17f
            val cy = t * 0.55f + h(n); val e = floor(cy)
            val a = sin((cy - e) * PI.toFloat())
            val x = 90f + 440f * h(n + e); val y = 130f + 440f * h(n + e * 2 + 1); val s = 26f * a
            forme.rewind()
            for (q in 0 until 8) {
                val g = q * PI.toFloat() / 4; val d = if (q % 2 == 0) s else s * 0.17f
                if (q == 0) forme.moveTo(x + d, y) else forme.lineTo(x + d * cos(g), y + d * sin(g))
            }
            forme.close()
            p.color = 0xFFFFFBE0.toInt(); p.alpha = (235 * a).toInt().coerceIn(0, 255)
            c.drawPath(forme, p)
        }
        p.alpha = 255
    }

    private fun effets(c: Canvas, effet: Int, t: Float) {
        when (effet) {
            1 -> for (i in 0 until 3) {
                val k = (t * 0.28f + i / 3f).let { it - floor(it) }
                p.color = 0xFFFFFFFF.toInt(); p.alpha = (230 * sin(k * PI.toFloat())).toInt(); p.style = Paint.Style.STROKE; p.strokeWidth = 7f + 3f * k
                p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND
                val x = 440f + 36f * k + 10f * sin(k * 9f); val y = 360f - 170f * k; val s = 12f + 16f * k
                forme.rewind(); forme.moveTo(x - s, y - s); forme.lineTo(x + s, y - s); forme.lineTo(x - s, y + s); forme.lineTo(x + s, y + s)
                c.drawPath(forme, p); p.style = Paint.Style.FILL; p.alpha = 255
            }
            2 -> for (i in 0 until 14) {
                val n = i + 2f; val y = (h(n + 4f) + t * (0.07f + 0.08f * h(n + 1f))).let { it - floor(it) }
                p.color = 0xE6FFFFFF.toInt(); c.drawCircle(110f + 400f * h(n) + 14f * sin(t * 1.4f + n), 145f + 520f * y, 4f + 6f * h(n + 2f), p)
            }
            3 -> {
                p.color = 0xFFFFE259.toInt(); c.drawCircle(440f, 236f, 30f, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = 8f; p.strokeCap = Paint.Cap.ROUND
                for (i in 0 until 9) { val g = i * 2 * PI.toFloat() / 9 + t * 0.15f; val d = 44f + 4f * sin(t * 3f); c.drawLine(440f + d * cos(g), 236f + d * sin(g), 440f + (d + 13f) * cos(g), 236f + (d + 13f) * sin(g), p) }
                p.style = Paint.Style.FILL
            }
            4 -> { p.strokeWidth = 5f; p.strokeCap = Paint.Cap.ROUND; p.color = 0xBFDDF4FF.toInt()
                for (i in 0 until 14) { val n = i + 9f; val y = (h(n + 4f) + t * (0.75f + 0.3f * h(n + 1f))).let { it - floor(it) } * 1.2f - 0.1f; val x = 110f + 400f * h(n); c.drawLine(x, 145f + 520f * y, x, 145f + 520f * y + 24f, p) } }
            5 -> for (i in 0 until 16) {
                val n = i + 21f; val y = (h(n + 4f) + t * (0.13f + 0.12f * h(n + 1f))).let { it - floor(it) } * 1.1f - 0.05f
                val s = c.save(); c.translate(110f + 400f * h(n) + 18f * sin(t * 2f + n), 145f + 520f * y); c.rotate((t * 170f * (h(n) - 0.5f) + n * 57f) % 360f)
                p.color = CONFETTIS[i % CONFETTIS.size]; c.drawRect(-9f, -4.5f * abs(cos(t * 4f + n)) - 1f, 9f, 4.5f * abs(cos(t * 4f + n)) + 1f, p); c.restoreToCount(s)
            }
            6 -> for (i in 0 until 3) {
                val k = (t * 0.26f + i / 3f).let { it - floor(it) }; val s = 13f + 11f * sin(k * PI.toFloat())
                val x = 462f + 22f * sin(k * 7f + i * 2f); val y = 590f - 370f * k
                forme.rewind(); forme.moveTo(x, y + s); forme.cubicTo(x - 2f * s, y - 0.2f * s, x - s, y - 1.5f * s, x, y - 0.5f * s); forme.cubicTo(x + s, y - 1.5f * s, x + 2f * s, y - 0.2f * s, x, y + s); forme.close()
                p.color = 0xFFFF4070.toInt(); p.alpha = (255 * sin(k * PI.toFloat())).toInt(); c.drawPath(forme, p); p.alpha = 255
            }
            7 -> for (i in 0..1) {
                val k = (t * 0.7f + i * 0.5f).let { it - floor(it) }; val x = 312f + (i * 2 - 1) * (165f + 34f * k); val y = 320f + 100f * k * k
                forme.rewind(); forme.moveTo(x, y - 16f); forme.quadTo(x + 12f, y + 2f, x, y + 9f); forme.quadTo(x - 12f, y + 2f, x, y - 16f); forme.close()
                p.color = 0xFFDDF6FF.toInt(); p.alpha = (255 * sin(k * PI.toFloat())).toInt(); c.drawPath(forme, p); p.alpha = 255
            }
        }
    }

    private companion object {
        val SUR = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
        val CONFETTIS = intArrayOf(0xFFFF6FA8.toInt(), 0xFFFFD35A.toInt(), 0xFF7FE8FF.toInt(), 0xFFB58CFF.toInt(), 0xFFA8F07A.toInt())
    }
}

/** Vrai dans l'écran d'appel de groupe : ses fenêtres restent animées alors que le décor du dessous est arrêté. */
val LocalFenetresDAppel = compositionLocalOf { false }

/**
 * Fenêtre royale, de hauteur [hauteur] : l'animal [code], ou l'initiale de [nom] à défaut. [allumee] : un message attend,
 * jamais « en ligne ». [toucher] : instant du dernier toucher (horloge d'animation, ms), fait rebondir l'animal.
 */
@Composable
fun FenetreRoyale(
    code: String?, nom: String, couleur: Color, hauteur: Dp, modifier: Modifier = Modifier,
    allumee: Boolean = false, rideaux: Boolean = false, toucher: () -> Long = { 0L }, instantFige: Float? = null,
) {
    val context = LocalContext.current
    val mouvement = motionAllowed()
    val lum by animateFloatAsState(if (allumee) 1f else 0f, if (mouvement) tween(700) else snap(), label = "fenetre")
    val portrait = rememberPortrait(code)
    val grand = hauteur >= 120.dp
    val cadre = remember(grand) { Portraits.cadre(context, grand) }
    val peintre = remember { PeintreFenetre() }
    val anime = mouvement && portrait != null && (LocalFenetresDAppel.current || !VilleLumiere.couverte) && instantFige == null
    val horloge = rememberHorlogePortrait(anime, if (grand) 30L else 60L)
    val debut = remember(portrait != null) { longArrayOf(0L) }
    Box(modifier.size(hauteur * RATIO_FENETRE, hauteur), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(hauteur * RATIO_FENETRE, hauteur)) {
            val ms = horloge()
            if (debut[0] == 0L && ms > 0L) debut[0] = ms
            val t = instantFige ?: ((ms % 3_600_000L) / 1000f)
            val ouv = if (!rideaux || !anime) 1f else (1f - (1f - ((ms - debut[0]) / 1100f).coerceIn(0f, 1f)).pow(3))
            val tap = toucher()
            drawIntoCanvas {
                peintre.peindre(
                    it.nativeCanvas, size.width, cadre, portrait?.first, portrait?.second, couleur.toArgb(), t,
                    if (tap > 0L && anime) (ms - tap) / 1000f else 99f, lum, ouv, grand, if (anime) 1f else 0f,
                )
            }
        }
        if (portrait == null) {
            Text(
                nom.trim().removePrefix("@").take(1).uppercase(),
                Modifier.align(androidx.compose.ui.BiasAlignment(0f, 0.30f)),
                style = TextStyle(fontFamily = SerifFamily, fontWeight = FontWeight.SemiBold, fontSize = (hauteur.value * 0.40f).sp, color = melange(TColors.Ivoire, Color(0xFF3E2406), lum)),
            )
        }
    }
}
