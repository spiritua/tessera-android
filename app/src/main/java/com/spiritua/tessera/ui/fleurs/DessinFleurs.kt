package com.spiritua.tessera.ui.fleurs

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spiritua.tessera.fleurs.ReglesFleurs
import com.spiritua.tessera.ui.components.FenetreRoyale
import com.spiritua.tessera.ui.components.parseSvgPath
import com.spiritua.tessera.ui.theme.InterFamily
import com.spiritua.tessera.ui.theme.TColors
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** Tracé de l'Anneau dans une grille de 340 : 8 pétales, le premier en haut, dans le sens horaire. */
internal object TraceAnneau {
    const val GRILLE = 340f
    private const val R = 160.0
    private const val r = 74.0
    private const val ECART = 3.5

    class P(val trace: Path, val boite: Rect, val centre: Offset, val bord: Offset)

    val petales: List<P> by lazy {
        List(ReglesFleurs.PETALES) { i ->
            val a = (i * 45 - 90) * PI / 180
            val b = a + PI / 4
            fun q(k: Double, t: Double, s: Int) = (170 + k * cos(t + s * ECART / k)) to (170 + k * sin(t + s * ECART / k))
            val p = listOf(q(R, a, 1), q(R, b, -1), q(r, b, -1), q(r, a, 1))
            fun f(x: Pair<Double, Double>) = String.format(Locale.US, "%.2f %.2f", x.first, x.second)
            val m = (a + b) / 2
            fun milieu(k: Double) = Offset((170 + k * cos(m)).toFloat(), (170 + k * sin(m)).toFloat())
            val trace = parseSvgPath("M${f(p[0])}A160 160 0 0 1 ${f(p[1])}L${f(p[2])}A74 74 0 0 0 ${f(p[3])}Z")
            P(trace, trace.getBounds(), milieu(117.0), milieu(148.0))
        }
    }
}

internal val VertPetale = TColors.Lueur
internal val OrPetale = TColors.Or

/** Petit Anneau de l'accueil : un morceau vert par pétale de moi, doré par pétale de l'autre, et son numéro au-dessus. */
@Composable
fun PetitAnneau(numero: Int, petales: List<Boolean>, modifier: Modifier = Modifier, taille: Dp = 38.dp) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("$numero", style = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, lineHeight = 12.sp, color = TColors.Or))
        Canvas(Modifier.size(taille)) {
            val k = size.width / 324f
            scale(k, pivot = Offset.Zero) {
                translate(-8f, -8f) {
                    TraceAnneau.petales.forEachIndexed { i, p ->
                        drawPath(p.trace, when (petales.getOrNull(i)) { true -> VertPetale; false -> OrPetale; null -> Color(0x21D6E0F0) })
                    }
                }
            }
        }
    }
}

/** Ce qu'un grand Anneau montre à chaque place. */
data class PlaceAnneau(val image: ImageBitmap?, val deMoi: Boolean, val nom: String, val animal: String, val description: String, val enAttente: Boolean = false)

/**
 * Grand Anneau. [libre] : prochaine place (signe plus) ; [surligne] : pétale en train d'être montré, les autres
 * s'effacent un peu. Le creux reçoit [centre].
 */
@Composable
fun GrandAnneau(
    places: List<PlaceAnneau>, modifier: Modifier = Modifier, surligne: Int? = null, libre: Int? = null, descriptionLibre: String = "",
    badges: Boolean = true, neuf: Int = -1, eclat: () -> Float = { 1f },
    onPetale: ((Int) -> Unit)? = null, onLibre: (() -> Unit)? = null, centre: @Composable () -> Unit = {},
) {
    BoxWithConstraints(modifier.aspectRatio(1f)) {
        val cote = maxWidth
        Canvas(Modifier.fillMaxSize()) {
            val k = size.width / TraceAnneau.GRILLE
            scale(k, pivot = Offset.Zero) {
                TraceAnneau.petales.forEachIndexed { i, p ->
                    val x = places.getOrNull(i)
                    val opacite = (if (surligne != null && surligne != i) 0.32f else 1f) * (if (x?.enAttente == true) 0.6f else 1f)
                    val e = if (i == neuf) eclat() else 1f
                    scale(e.coerceAtLeast(0.01f), pivot = p.centre) {
                        if (x != null) {
                            if (x.image != null) clipPath(p.trace) { couvrir(x.image, p.boite, opacite) } else drawPath(p.trace, Color(0x24D6E0F0))
                            drawPath(p.trace, (if (x.deMoi) VertPetale else OrPetale).copy(alpha = opacite), style = Stroke(3f))
                        } else if (i == libre) {
                            drawPath(p.trace, VertPetale.copy(alpha = 0.16f)); drawPath(p.trace, VertPetale, style = Stroke(2f))
                            val c = p.centre
                            drawLine(VertPetale, Offset(c.x - 11, c.y), Offset(c.x + 11, c.y), 3f, StrokeCap.Round)
                            drawLine(VertPetale, Offset(c.x, c.y - 11), Offset(c.x, c.y + 11), 3f, StrokeCap.Round)
                        } else {
                            drawPath(p.trace, Color(0x0FFFFFFF)); drawPath(p.trace, Color(0x38D6E0F0), style = Stroke(1f))
                        }
                    }
                }
            }
        }
        val u = cote / TraceAnneau.GRILLE
        TraceAnneau.petales.forEachIndexed { i, p ->
            val x = places.getOrNull(i)
            if (x != null && badges) Box(
                Modifier.offset(u * (p.bord.x - 14f), u * (p.bord.y - 14f)).size(u * 28f).clip(CircleShape).background(Color(0xFF0B1220)),
                contentAlignment = Alignment.Center,
            ) { PortraitFleur(x.nom, x.animal, u * 26f) }
            val action = if (x != null) onPetale?.let { { it(i) } } else if (i == libre) onLibre else null
            if (action != null) Box(
                Modifier.offset(u * (p.centre.x - 42f), u * (p.centre.y - 42f)).size(u * 84f).clip(CircleShape)
                    .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = action)
                    .semantics { contentDescription = x?.description ?: descriptionLibre },
            )
        }
        Box(Modifier.align(Alignment.Center).size(cote * 0.41f).clip(CircleShape).background(Color(0xB8050912)), contentAlignment = Alignment.Center) { centre() }
    }
}

/** Dessine [image] pour couvrir [r] sans la déformer. */
internal fun DrawScope.couvrir(image: ImageBitmap, r: Rect, alpha: Float = 1f) {
    val k = max(r.width / image.width, r.height / image.height)
    val w = (r.width / k).toInt().coerceIn(1, image.width)
    val h = (r.height / k).toInt().coerceIn(1, image.height)
    drawImage(
        image, IntOffset((image.width - w) / 2, (image.height - h) / 2), IntSize(w, h),
        IntOffset(r.left.toInt(), r.top.toInt()), IntSize(r.width.toInt() + 1, r.height.toInt() + 1), alpha = alpha,
    )
}

/** Animal (ou initiale) d'une personne vue dans une fleur, même si elle n'est pas un de mes contacts. */
@Composable
fun PortraitFleur(nom: String, animal: String, hauteur: Dp, modifier: Modifier = Modifier) =
    FenetreRoyale(animal.ifBlank { null }, nom.ifBlank { "?" }, Color(0xFF5B4E80), hauteur, modifier)

private val PETALE_FLEUR by lazy { parseSvgPath("M0 -3C-8.5 -9 -8 -22 0 -28.5C8 -22 8.5 -9 0 -3Z") }
private val TEINTE_FLEUR = Brush.verticalGradient(0f to Color(0xFFD8F277), 0.55f to Color(0xFFC9D45A), 1f to Color(0xFFD9A93F), startY = -28f, endY = -3f)

/** La fleur vert doré ; [ouverture] de 0 (posée) à 1 (éclose, pendant qu'on la tire). */
@Composable
fun FleurDoree(modifier: Modifier = Modifier, ouverture: () -> Float = { 0f }) {
    Canvas(modifier) {
        val o = ouverture().coerceIn(0f, 1f)
        drawCircle(Brush.radialGradient(listOf(Color(0x59D0EC68), Color(0x00D0EC68)), center, size.minDimension * 0.62f), size.minDimension * 0.62f)
        translate(size.width / 2, size.height / 2) {
            scale(size.minDimension / 64f, pivot = Offset.Zero) {
                for (i in 0 until 8) rotate(i * 45f + o * 50f, pivot = Offset.Zero) {
                    scale(0.92f + o * 0.4f, pivot = Offset.Zero) {
                        drawPath(PETALE_FLEUR, TEINTE_FLEUR)
                        drawPath(PETALE_FLEUR, Color(0xFF53611B), style = Stroke(0.7f))
                    }
                }
                drawCircle(Color(0xFFF3D98B), 5.5f, Offset.Zero)
                drawCircle(Color(0xFF8A6A1E), 5.5f, Offset.Zero, style = Stroke(1f))
            }
        }
    }
}

private object L {
    val ailes by lazy { parseSvgPath("M15 13C9 5 3 7 4 11c1 4 7 5 11 4M17 13c6-8 12-6 11-2c-1 4-7 5-11 4") }
    val antennes by lazy { parseSvgPath("M14 6.5L12.5 4M18 6.5L19.5 4") }
    val corps by lazy { parseSvgPath("M13 13h6c1.5 4 .5 10-3 13c-3.5-3-4.5-9-3-13z") }
}

/** Luciole posée ([allumee]) ou à poser. */
@Composable
fun IconeLuciole(allumee: Boolean, modifier: Modifier = Modifier, teinte: Color = TColors.Texte) {
    Canvas(modifier) {
        scale(size.width / 32f, pivot = Offset.Zero) {
            val c = if (allumee) TColors.Ivoire else teinte
            if (allumee) drawCircle(Brush.radialGradient(listOf(Color(0xA6D0EC68), Color(0x00D0EC68)), Offset(16f, 20f), 15f), 15f, Offset(16f, 20f))
            drawPath(L.ailes, Color(0x24FFFFFF)); drawPath(L.ailes, c, style = Stroke(1.5f, join = StrokeJoin.Round))
            drawPath(L.antennes, c, style = Stroke(1.3f, cap = StrokeCap.Round))
            drawCircle(c, 2.6f, Offset(16f, 9f))
            if (allumee) drawPath(L.corps, TColors.Lueur)
            drawPath(L.corps, if (allumee) TColors.Coeur else c, style = Stroke(1.6f))
        }
    }
}
