package com.spiritua.tessera.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.platform.LocalContext
import com.spiritua.tessera.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Animaux des images de profil : un portrait par animal et par tenue (assets/animaux), avec une découpe des yeux
 * pour le clignement. Un portrait est désigné par son code « animal-tenue » ; seul ce code circule, scellé.
 */
object Portraits {
    const val COTE = 341
    val CODE = Regex("[a-z]{2,20}-[a-z]{2,12}")

    /** [effet] : 0 éclats, 1 sommeil, 2 neige, 3 soleil, 4 pluie, 5 confettis, 6 cœurs, 7 effort. Yeux : cadre dans l'image, vide si caché. */
    class Info(val code: String, val effet: Int, val x0: Int, val y0: Int, val x1: Int, val y1: Int) {
        val animal get() = code.substringBefore('-')
        val tenue get() = code.substringAfter('-')
        val cligne get() = x1 > x0
    }

    class Images(val corps: Bitmap, val yeux: Bitmap?)

    @Volatile private var liste: List<Info>? = null

    fun lireIndex(texte: String): List<Info> = texte.lineSequence().mapNotNull { l ->
        val p = l.trim().split(' ')
        if (p.size != 6 || !CODE.matches(p[0])) null
        else runCatching { Info(p[0], p[1].toInt(), p[2].toInt(), p[3].toInt(), p[4].toInt(), p[5].toInt()) }.getOrNull()
    }.toList()

    fun catalogue(context: Context): List<Info> = liste ?: synchronized(this) {
        liste ?: runCatching { lireIndex(context.assets.open("animaux/index.txt").bufferedReader().use { it.readText() }) }.getOrDefault(emptyList()).also { liste = it }
    }

    fun info(context: Context, code: String?): Info? = code?.let { c -> catalogue(context).firstOrNull { it.code == c } }

    private val cache = object : LruCache<String, Images>(14 shl 20) {
        override fun sizeOf(key: String, value: Images) = value.corps.allocationByteCount + (value.yeux?.allocationByteCount ?: 0)
    }

    fun enMemoire(code: String): Images? = cache.get(code)

    fun charger(context: Context, info: Info): Images? = cache.get(info.code) ?: runCatching {
        fun lire(nom: String) = context.assets.open("animaux/$nom.webp").use { BitmapFactory.decodeStream(it) }?.also { it.setHasMipMap(true) }
        Images(lire(info.code)!!, if (info.cligne) lire(info.code + "-y") else null).also { cache.put(info.code, it) }
    }.getOrNull()

    @Volatile private var cadreGrand: Bitmap? = null
    @Volatile private var cadrePetit: Bitmap? = null

    /** Cadre royal peint ; version réduite pour les petites fenêtres (nette et légère). */
    fun cadre(context: Context, grand: Boolean): Bitmap? {
        (if (grand) cadreGrand else cadrePetit)?.let { return it }
        val o = BitmapFactory.Options().apply { inScaled = false }
        val b = runCatching { BitmapFactory.decodeResource(context.resources, if (grand) R.drawable.cadre_royal else R.drawable.cadre_royal_petit, o) }.getOrNull() ?: return null
        b.setHasMipMap(true)
        if (grand) cadreGrand = b else cadrePetit = b
        return b
    }
}

/** Animaux des proches : pseudo (sans @, en minuscules) → code du portrait. */
val LocalPortraits = compositionLocalOf<Map<String, String>> { emptyMap() }

fun clePortrait(nom: String): String = nom.trim().removePrefix("@").lowercase()

/** Images d'un portrait, décodées hors du fil d'affichage ; null le temps du chargement ou si le code est inconnu. */
@Composable
fun rememberPortrait(code: String?): Pair<Portraits.Info, Portraits.Images>? {
    val context = LocalContext.current
    var res by remember(code) {
        val i = Portraits.info(context, code)
        mutableStateOf(if (i == null) null else Portraits.enMemoire(i.code)?.let { i to it })
    }
    LaunchedEffect(code) {
        if (res == null) {
            val i = Portraits.info(context, code) ?: return@LaunchedEffect
            res = withContext(Dispatchers.IO) { Portraits.charger(context, i) }?.let { i to it }
        }
    }
    return res
}

/** Horloge des portraits, en millisecondes : une vingtaine d'images par seconde, à l'arrêt si [actif] est faux. */
@Composable
fun rememberHorlogePortrait(actif: Boolean, pasMs: Long = 45L): () -> Long {
    val t = remember { mutableLongStateOf(0L) }
    LaunchedEffect(actif) {
        if (!actif) return@LaunchedEffect
        var dernier = 0L
        while (true) withFrameMillis { if (it - dernier >= pasMs) { dernier = it; t.longValue = it } }
    }
    return remember { { t.longValue } }
}

/** Mouvement d'un portrait (sans dépendance Android, testé) : respiration, tête, oreilles, gelée, clignement. */
object PortraitMath {
    const val COLS = 8
    const val LIGNES = 10

    private fun lisse(a: Float, b: Float, x: Float): Float { val k = ((x - a) / (b - a)).coerceIn(0f, 1f); return k * k * (3 - 2 * k) }

    /** Décalage propre à chaque portrait : ils ne bougent jamais tous ensemble. */
    fun phase(code: String): Float = ((code.hashCode() and 0xFFFF) % 997) / 997f

    /** 0 : yeux au repos, 1 : l'autre image des yeux (clignement ; œil entrouvert pour les dormeurs). */
    fun clignement(t: Float, phase: Float, dort: Boolean): Float {
        if (dort) {
            val k = (t + phase * 5f) % 6.5f
            return if (k > 4.6f && k < 5.9f) min(1f, min((k - 4.6f) * 5f, (5.9f - k) * 5f)) else 0f
        }
        val k = (t + phase * 4f) % 3.9f
        fun f(x: Float) = max(0f, 1f - abs(x) / 0.10f)
        return min(1f, 1.25f * (f(k - 3.1f) + if (phase > 0.45f) f(k - 3.44f) else 0f))
    }

    /** Gelée : rebond après un toucher ([depuis] secondes), et petit frisson de temps en temps. */
    fun gelee(t: Float, phase: Float, depuis: Float): Float {
        var j = if (depuis in 0f..2.5f) exp(-depuis * 3.4f) * cos(depuis * 15f) else 0f
        val s = (t + phase * 9f) % 7f
        if (s < 1.6f) j += 0.36f * exp(-s * 3.6f) * sin(s * 14f)
        return j
    }

    /** Coordonnée [axe] (0 : x, 1 : y) du point (u, v) de l'image dans un maillage déformé (interpolation bilinéaire). */
    fun surMaillage(sommets: FloatArray, u: Float, v: Float, axe: Int): Float {
        val x = u * COLS
        val y = v * LIGNES
        val c = x.toInt().coerceIn(0, COLS - 1)
        val l = y.toInt().coerceIn(0, LIGNES - 1)
        val a = x - c
        val b = y - l
        val n = COLS + 1
        val p0 = (l * n + c) * 2 + axe
        val p2 = p0 + n * 2
        return (sommets[p0] * (1 - a) + sommets[p0 + 2] * a) * (1 - b) + (sommets[p2] * (1 - a) + sommets[p2 + 2] * a) * b
    }

    /** Position de chaque sommet du maillage, dans le repère de l'image (0..1). [sortie] : 2 × (COLS+1) × (LIGNES+1). */
    fun maillage(t: Float, phase: Float, gelee: Float, mouvement: Float, sortie: FloatArray) {
        val tt = t + phase * 7f
        val resp = sin(tt * 2.1f)
        val angle = -(sin(tt * 1.15f) * 0.05f + sin(tt * 0.47f + 1f) * 0.025f) * mouvement
        var i = 0
        for (l in 0..LIGNES) for (c in 0..COLS) {
            var x = c / COLS.toFloat()
            var y = l / LIGNES.toFloat()
            val tete = lisse(0.86f, 0.62f, y)
            val bord = lisse(0.2f, 0.42f, abs(x - 0.5f)) * lisse(0.62f, 0.3f, y)
            val haut = lisse(0.3f, 0.02f, y)
            val x0 = x
            x = 0.5f + (x - 0.5f) * (1f + resp * 0.014f * (1f - tete) * mouvement) - haut * sin(tt * 2.3f - 0.7f) * 0.012f * mouvement
            y -= (resp * 0.007f * tete + bord * sin(tt * 2.3f + (if (x0 < 0.5f) -0.9f else 0.9f)) * 0.010f) * mouvement
            val a = angle * tete
            val dx = x - 0.5f
            val dy = y - 0.8f
            x = 0.5f + dx * cos(a) - dy * sin(a)
            y = 0.8f + dx * sin(a) + dy * cos(a)
            // Écrasement et étirement depuis le bas
            sortie[i++] = 0.5f + (x - 0.5f) * (1f + gelee * 0.12f)
            sortie[i++] = 1f - (1f - y) * (1f - gelee * 0.16f)
        }
    }
}
