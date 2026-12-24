package com.spiritua.tessera.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.spiritua.tessera.ui.emoji.EmojiText
import com.spiritua.tessera.ui.emoji.EmojiTokens
import com.spiritua.tessera.ui.emoji.rememberEmojiCatalog
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.motionAllowed
import java.text.BreakIterator
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * Messages texte : lettres mélangées, avec des lettres en trop. À l'ouverture, les fausses s'éteignent et
 * les vraies volent à leur place (« le tri »).
 *
 * Sécurité : tant que le message est scellé, TOUTES les lettres viennent du CHIFFRÉ ; aucune ne vient du
 * message, et leur nombre suit des paliers (la longueur du message n'est pas montrée).
 */
object TriLettres {
    const val DUREE_MS = 2300f
    /** Le retour au mélange va plus vite que l'ouverture. */
    const val VITESSE_RETOUR = 1.7f
    const val FERMETURE_MS = 1450L
    /** Au-delà, les lettres apparaissent à leur place sans voler (messages très longs). */
    const val MAX_VOL = 700
    private const val ABC = "abcdefghijklmnopqrstuvwxyzéèàabcdeilmnorstu"

    fun palier(tailleChiffre: Int): Int = when { tailleChiffre <= 200 -> 72; tailleChiffre <= 520 -> 110; else -> 150 }

    /** Faux texte du message scellé : dérivé du chiffré seul. */
    fun scelle(cipher: ByteArray): String {
        val r = Random(cipher.contentHashCode())
        var reste = palier(cipher.size)
        val sb = StringBuilder()
        while (reste > 0) {
            val k = minOf(reste, 2 + r.nextInt(8))
            repeat(k) { sb.append(ABC[r.nextInt(ABC.length)]) }
            reste -= k
            if (reste > 0) sb.append(' ')
        }
        return sb.toString()
    }

    /** Lettre de passage pendant qu'une fausse lettre devient vraie. */
    fun passage(i: Int, pas: Int): String = ABC[(i * 7 + pas * 13) % ABC.length].toString()

    /** Bornes de chaque caractère visible (accents composés et emojis standard gardés entiers). */
    fun bornes(texte: String): List<IntRange> {
        val it = BreakIterator.getCharacterInstance()
        it.setText(texte)
        val out = ArrayList<IntRange>()
        var a = it.first()
        var b = it.next()
        while (b != BreakIterator.DONE) {
            if (!texte.substring(a, b).isBlank()) out += a until b
            a = b
            b = it.next()
        }
        return out
    }

    /**
     * Place de départ de chaque vraie lettre parmi [faux] emplacements. Au moins un tiers des emplacements
     * reste aux lettres en trop ; s'il y a plus de vraies lettres que de places, plusieurs partent du même endroit.
     */
    fun departs(vrais: Int, faux: Int, seed: Int): IntArray {
        val r = Random(seed)
        val places = (0 until faux).shuffled(r).take(maxOf(1, faux * 2 / 3))
        return IntArray(vrais) { places[it % places.size] }
    }
}

private class Lettre(
    val faux: String?, val fx: Float, val fy: Float,
    val vrai: String?, val vx: Float, val vy: Float, val delai: Float,
)

private fun borne(x: Float) = x.coerceIn(0f, 1f)
private fun doux(t: Float) = t * t * t * (t * (t * 6 - 15) + 10)

/** Mesure un caractère une seule fois. */
private class Glyphes(private val mesureur: TextMeasurer, private val style: TextStyle) {
    private val cache = HashMap<String, TextLayoutResult>()
    operator fun get(c: String): TextLayoutResult = cache.getOrPut(c) { mesureur.measure(c, style, softWrap = false) }
}

/**
 * [clair] null : message scellé (lettres du [cipher]). Non nul : les lettres se trient, puis le texte reste
 * affiché. Repasser à null les remélange ; la dernière référence au clair est alors lâchée.
 * [etapeMs] fixe l'instant de l'animation (captures, tutoriels).
 */
@Composable
fun TriTexte(cipher: ByteArray, clair: String?, modifier: Modifier = Modifier, style: TextStyle, etapeMs: Float? = null, accents: List<IntRange> = emptyList()) {
    val cle = remember(cipher) { cipher.contentHashCode() }
    val motion = motionAllowed()
    val catalogue = rememberEmojiCatalog()
    // Déjà ouvert à la première composition (retour dans la liste) : pas de nouvelle animation.
    val ms = remember(cle) { Animatable(if (clair != null) etapeMs ?: TriLettres.DUREE_MS else 0f) }
    var texte by remember(cle) { mutableStateOf(clair) }
    if (etapeMs == null) LaunchedEffect(cle, clair, motion) {
        if (clair != null) {
            texte = clair
            if (motion) ms.animateTo(TriLettres.DUREE_MS, tween((TriLettres.DUREE_MS - ms.value).toInt(), easing = LinearEasing))
            else ms.snapTo(TriLettres.DUREE_MS)
        } else if (texte != null) {
            if (motion) ms.animateTo(0f, tween((ms.value / TriLettres.VITESSE_RETOUR).toInt(), easing = LinearEasing)) else ms.snapTo(0f)
            texte = null
        }
    }
    BoxWithConstraints(modifier) {
        val largeur = constraints.maxWidth
        val mesureur = rememberTextMeasurer()
        val glyphes = remember(mesureur, style) { Glyphes(mesureur, style) }
        val faux = remember(cle) { TriLettres.scelle(cipher) }
        val mf = remember(cle, largeur, style, mesureur) { mesureur.measure(faux, style, constraints = Constraints(maxWidth = largeur)) }
        val fige by rememberUpdatedState(etapeMs)
        val t = if (etapeMs != null) clair else texte
        val ouvert by remember(cle) { derivedStateOf { (fige ?: ms.value) >= TriLettres.DUREE_MS } }
        if (t != null && ouvert) {
            EmojiText(t, style.copy(color = TColors.Texte), Modifier.fillMaxWidth(), accents = accents)
            return@BoxWithConstraints
        }
        val scene = remember(cle, t, largeur, style, mesureur, catalogue) { t?.let { composer(it, faux, mf, mesureur, glyphes, style, largeur, cle) } }
        val hFaux = mf.size.height
        val hVrai = scene?.hauteur ?: hFaux
        Canvas(
            Modifier.fillMaxWidth().layout { m, c ->
                // Un message plus court ne se resserre qu'une fois les lettres arrivées ; un plus long s'ouvre avant.
                val debut = if (hVrai > hFaux) 200f else 1500f
                val k = doux(borne(((fige ?: ms.value) - debut) / 700f))
                val h = (hFaux + (hVrai - hFaux) * k).toInt()
                val p = m.measure(Constraints.fixed(c.maxWidth, h))
                layout(p.width, h) { p.place(0, 0) }
            },
        ) {
            val e = fige ?: ms.value
            if (scene == null || e <= 0f) {
                drawText(mf, color = Eteinte)
                return@Canvas
            }
            scene.lettres.forEachIndexed { i, l ->
                if (l.vrai == null) {
                    val u = borne((e - 300f - l.delai * 900f) / 480f)
                    if (u >= 1f || l.faux == null) return@forEachIndexed
                    val g = glyphes[l.faux]
                    val alpha = if (u <= 0f) Eteinte.alpha else if (u < 0.3f) Eteinte.alpha + u * 0.6f else 0.96f * (1f - (u - 0.3f) / 0.7f)
                    val o = Offset(l.fx, l.fy - g.firstBaseline - 14.dp.toPx() * u * u)
                    scale(1f - 0.45f * u, pivot = Offset(o.x + g.size.width / 2f, o.y + g.size.height / 2f)) {
                        drawText(g, color = (if (u > 0f) TColors.Lueur else Eteinte).copy(alpha = alpha.coerceIn(0f, 1f)), topLeft = o)
                    }
                } else {
                    val q = borne((e - l.delai * 350f) / 300f)
                    val u = doux(borne((e - 650f - l.delai * 750f) / 900f))
                    // Lettre sans emplacement à elle : elle naît pendant le tri.
                    val c = when { q <= 0f -> l.faux ?: return@forEachIndexed; q >= 1f -> l.vrai; else -> TriLettres.passage(i, (q * 5).toInt()) }
                    val g = glyphes[c]
                    val x = l.fx + (l.vx - l.fx) * u
                    val y = l.fy + (l.vy - l.fy) * u - sin(u * PI.toFloat()) * 10.dp.toPx()
                    val base = if (u > 0f && u < 1f) TColors.Ivoire else lerp(Eteinte.copy(alpha = 1f), TColors.Texte, q)
                    val alpha = if (l.faux == null) q else Eteinte.alpha + (1f - Eteinte.alpha) * maxOf(q * 0.6f, u)
                    drawText(g, color = base.copy(alpha = alpha), topLeft = Offset(x, y - g.firstBaseline))
                }
            }
        }
    }
}

private val Eteinte = Color(0xC7B3BCCB)

private class Scene(val lettres: List<Lettre>, val hauteur: Int)

private fun composer(
    texte: String, faux: String, mf: TextLayoutResult, mesureur: TextMeasurer, glyphes: Glyphes,
    style: TextStyle, largeur: Int, seed: Int,
): Scene {
    // Emojis maison : leur place est réservée ; ils apparaissent quand les lettres sont arrivées.
    val reserves = ArrayList<IntRange>()
    var pos = 0
    for (s in EmojiTokens.parse(texte)) when (s) {
        is EmojiTokens.Segment.Text -> pos += s.text.length
        is EmojiTokens.Segment.Emoji -> { reserves += pos until pos + s.raw.length; pos += s.raw.length }
    }
    val mv = mesureur.measure(
        AnnotatedString(texte), style, constraints = Constraints(maxWidth = largeur),
        placeholders = reserves.map { AnnotatedString.Range(Placeholder(1.4.em, 1.4.em, PlaceholderVerticalAlign.TextCenter), it.first, it.last + 1) },
    )
    fun place(m: TextLayoutResult, i: Int) = Offset(m.getBoundingBox(i).left, m.getLineBaseline(m.getLineForOffset(i)))
    val f = TriLettres.bornes(faux)
    val v = TriLettres.bornes(texte).filter { b -> reserves.none { b.first in it } }
    val departs = TriLettres.departs(v.size, f.size, seed)
    val pris = BooleanArray(f.size)
    val out = ArrayList<Lettre>(f.size + v.size)
    v.forEachIndexed { i, b ->
        val slot = departs[i]
        val premier = !pris[slot]
        pris[slot] = true
        val arrivee = place(mv, b.first)
        val depart = if (i < TriLettres.MAX_VOL) place(mf, f[slot].first) else arrivee
        out += Lettre(if (premier) faux.substring(f[slot].first, f[slot].last + 1) else null, depart.x, depart.y, texte.substring(b.first, b.last + 1), arrivee.x, arrivee.y, i / v.size.toFloat())
    }
    val r = Random(seed)
    f.forEachIndexed { i, b ->
        if (!pris[i]) { val o = place(mf, b.first); out += Lettre(faux.substring(b.first, b.last + 1), o.x, o.y, null, 0f, 0f, r.nextFloat()) }
    }
    return Scene(out, mv.size.height)
}
