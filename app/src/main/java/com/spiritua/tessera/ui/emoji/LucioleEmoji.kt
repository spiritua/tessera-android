package com.spiritua.tessera.ui.emoji

import android.content.Context
import android.graphics.Matrix
import android.graphics.Path
import android.graphics.RectF
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.PathParser
import org.json.JSONArray
import org.json.JSONObject

/**
 * Emojis maison Luzelle : les 1 004 dessins de pe/emoji (TE2 : 12 spéciaux + 74 visages × 12 couleurs ;
 * TE3 : 11 gestes × 6 teintes + 38 objets), convertis par tools/emoji/convert.py depuis la démo
 * (assets/emoji/luciole_emoji.json) et rendus sur Canvas par [EmojiRenderer] avec les mêmes animations.
 * Les emojis et les réactions ne sont JAMAIS chiffrés ni brouillés.
 */
class LucioleEmoji internal constructor(
    /** Rang dans le catalogue (ordre du sélecteur). -1 pour un ancien identifiant. */
    val index: Int,
    /** Code stable écrit dans les messages : « :code: » (ex. « sourire », « sourire~3 », « pouceleve~2 »). */
    val code: String,
    val nameFr: String,
    val nameEn: String,
    /** Clé de catégorie (voir [EmojiCatalog.categories]). */
    val category: String,
    internal val root: Int,
) {
    val token: String get() = ":$code:"
    /** Nom dans la langue de l'appli. */
    fun name(english: Boolean): String = if (english) nameEn else nameFr
    override fun toString() = token
}

class EmojiCategory(val key: String, val nameFr: String, val nameEn: String) {
    fun name(english: Boolean) = if (english) nameEn else nameFr
}

internal class EmojiPaint(
    val fill: Int?, val stroke: Int?, val strokeWidth: Float, val cap: Int, val join: Int,
    val evenOdd: Boolean, val opacity: Float, val miter: Float,
)

/** Courbe CSS : cubic-bezier(x1,y1,x2,y2) ou steps(n, end|start). */
internal class Timing(private val steps: Int, private val jumpStart: Boolean, private val x1: Float, private val y1: Float, private val x2: Float, private val y2: Float) {
    fun ease(u: Float): Float {
        if (steps > 0) {
            val v = if (jumpStart) kotlin.math.ceil(u * steps) else kotlin.math.floor(u * steps)
            return (v / steps).coerceIn(0f, 1f)
        }
        if (x1 == y1 && x2 == y2) return u // linéaire
        // x(t) = u par Newton puis dichotomie, y(t) en sortie (mêmes formules que les navigateurs).
        var t = u
        repeat(8) {
            val x = bez(t, x1, x2) - u
            if (kotlin.math.abs(x) < 1e-5f) return bez(t, y1, y2)
            val d = bezD(t, x1, x2)
            if (kotlin.math.abs(d) < 1e-6f) return@repeat
            t -= x / d
        }
        var lo = 0f; var hi = 1f; t = u
        repeat(30) {
            val x = bez(t, x1, x2)
            if (kotlin.math.abs(x - u) < 1e-5f) return bez(t, y1, y2)
            if (x < u) lo = t else hi = t
            t = (lo + hi) / 2f
        }
        return bez(t, y1, y2)
    }
    private fun bez(t: Float, a: Float, b: Float): Float { val m = 1 - t; return 3 * m * m * t * a + 3 * m * t * t * b + t * t * t }
    private fun bezD(t: Float, a: Float, b: Float): Float { val m = 1 - t; return 3 * m * m * a + 6 * m * t * (b - a) + 3 * t * t * (1 - b) }
}

/**
 * Animation CSS (@keyframes de la démo) : pistes indépendantes transformation [tx, ty, rot, sx, sy],
 * opacité et luminosité ; chaque segment entre deux images-clés suit la courbe [timing].
 */
internal class EmojiAnim(val name: String, val durationMs: Int, val timing: Timing, val transform: Array<FloatArray>, val opacity: Array<FloatArray>, val brightness: Array<FloatArray>) {
    /** Écrit dans [out] la valeur de [track] à la phase [p] (0..1) ; false si la piste est vide. */
    fun sample(track: Array<FloatArray>, p: Float, out: FloatArray): Boolean {
        if (track.isEmpty()) return false
        var i = 0
        while (i < track.size - 2 && p >= track[i + 1][0]) i++
        val a = track[i]
        val b = track[minOf(i + 1, track.size - 1)]
        val span = b[0] - a[0]
        val u = if (span <= 0f) 1f else ((p - a[0]) / span).coerceIn(0f, 1f)
        val e = timing.ease(u)
        for (k in out.indices) out[k] = a[k + 1] + (b[k + 1] - a[k + 1]) * e
        return true
    }
}

internal sealed class EmojiNode(val matrix: Matrix?)
internal class GroupNode(matrix: Matrix?, val anim: EmojiAnim?, val delayMs: Int, val ox: Float, val oy: Float, val opacity: Float, val children: IntArray) : EmojiNode(matrix) {
    /** Vrai si plusieurs formes se recouvrent dessous : l'opacité de groupe passe alors par un calque. */
    var multiLeaf = false
}
internal class ShapeNode(matrix: Matrix?, val path: Path, val paint: EmojiPaint) : EmojiNode(matrix)

object EmojiCatalog {
    const val ASSET = "emoji/luciole_emoji.json"

    @Volatile private var data: Data? = null

    internal class Data(
        val categories: List<EmojiCategory>,
        val all: List<LucioleEmoji>,
        val byCode: Map<String, LucioleEmoji>,
        val legacy: List<LucioleEmoji>,
        val quick: List<LucioleEmoji>,
        val nodes: Array<EmojiNode>,
    )

    /** Charge le catalogue (une seule fois ; à appeler hors du fil principal au démarrage si possible). */
    fun init(context: Context) {
        if (data != null) return
        synchronized(this) {
            if (data != null) return
            val text = context.applicationContext.assets.open(ASSET).use { it.readBytes().toString(Charsets.UTF_8) }
            data = parse(JSONObject(text))
        }
    }

    internal fun data(): Data = data ?: error("EmojiCatalog.init(context) non appelé")
    val isLoaded: Boolean get() = data != null

    val categories: List<EmojiCategory> get() = data().categories
    /** Les 1 004 emojis, dans l'ordre du sélecteur. */
    val all: List<LucioleEmoji> get() = data().all
    /** Réactions rapides (même liste que la démo). */
    val quick: List<LucioleEmoji> get() = data().quick

    fun byCode(code: String): LucioleEmoji? = data?.byCode?.get(code)

    /**
     * Ancien identifiant numérique « :N: » (ancien sélecteur, avant le portage) : redessiné avec les
     * vraies parties de l'atelier (même couleur, mêmes yeux, même bouche, même accessoire). Null si inconnu.
     */
    fun legacy(n: Int): LucioleEmoji? = data?.legacy?.getOrNull(n)

    fun inCategory(key: String): List<LucioleEmoji> = all.filter { it.category == key }

    /** Recherche par nom (français et anglais, sans accents ni casse) ou par code. */
    fun search(query: String): List<LucioleEmoji> {
        val q = fold(query.trim())
        if (q.isEmpty()) return all
        val words = q.split(' ').filter { it.isNotEmpty() }
        return all.filter { e ->
            val hay = fold(e.nameFr) + " " + fold(e.nameEn) + " " + e.code
            words.all { w -> hay.contains(w) }
        }
    }

    internal fun fold(s: String): String =
        java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "").replace("œ", "oe").replace("æ", "ae")
            .replace(Regex("[^a-z0-9~ ]"), " ").replace(Regex(" +"), " ")

    // ------------------------------------------------------------------ lecture du JSON

    private fun f(a: JSONArray, i: Int): Float = a.getDouble(i).toFloat()

    private fun matrix(a: JSONArray, i: Int): Matrix? {
        if (a.isNull(i)) return null
        val m = a.getJSONArray(i)
        // SVG (a b c d e f) -> android.graphics.Matrix [a c e ; b d f ; 0 0 1]
        return Matrix().apply { setValues(floatArrayOf(f(m, 0), f(m, 2), f(m, 4), f(m, 1), f(m, 3), f(m, 5), 0f, 0f, 1f)) }
    }

    private fun color(a: JSONArray, i: Int): Int? = if (a.isNull(i)) null else a.getLong(i).toInt()

    private fun track(a: JSONArray, width: Int, base: FloatArray): Array<FloatArray> {
        val list = ArrayList<FloatArray>(a.length() + 2)
        for (k in 0 until a.length()) {
            val e = a.getJSONArray(k)
            list += FloatArray(width + 1) { f(e, it) }
        }
        if (list.isEmpty()) return emptyArray()
        // Images-clés 0 % et 100 % absentes : valeur de base de l'élément (règle CSS).
        if (list.first()[0] > 0f) list.add(0, floatArrayOf(0f) + base)
        if (list.last()[0] < 1f) list += floatArrayOf(1f) + base
        return list.toTypedArray()
    }

    internal fun parse(o: JSONObject): Data {
        val cats = o.getJSONArray("cats").let { a -> (0 until a.length()).map { val c = a.getJSONArray(it); EmojiCategory(c.getString(0), c.getString(1), c.getString(2)) } }
        val paints = o.getJSONArray("paints").let { a ->
            Array(a.length()) { i ->
                val p = a.getJSONArray(i)
                EmojiPaint(color(p, 0), color(p, 1), f(p, 2), p.getInt(3), p.getInt(4), p.getInt(5) == 1, f(p, 6), f(p, 7))
            }
        }
        val anims = o.getJSONArray("anims").let { a ->
            Array(a.length()) { i ->
                val e = a.getJSONArray(i)
                val tf = e.getJSONArray(2)
                val timing = if (tf.getInt(0) == 1) Timing(tf.getInt(1), tf.getInt(2) == 1, 0f, 0f, 1f, 1f)
                else Timing(0, false, f(tf, 1), f(tf, 2), f(tf, 3), f(tf, 4))
                EmojiAnim(
                    e.getString(0), e.getInt(1), timing,
                    track(e.getJSONArray(3), 5, floatArrayOf(0f, 0f, 0f, 1f, 1f)),
                    track(e.getJSONArray(4), 1, floatArrayOf(1f)),
                    track(e.getJSONArray(5), 1, floatArrayOf(1f)),
                )
            }
        }
        val parser = PathParser()
        val pathCache = HashMap<String, Path>()
        fun svgPath(d: String): Path = pathCache.getOrPut(d) { parser.clear(); parser.parsePathString(d).toPath(androidx.compose.ui.graphics.Path()).asAndroidPath() }
        val na = o.getJSONArray("nodes")
        val nodes = arrayOfNulls<EmojiNode>(na.length())
        for (i in 0 until na.length()) {
            val n = na.getJSONArray(i)
            val m = matrix(n, 1)
            nodes[i] = when (n.getString(0)) {
                "g" -> {
                    val ai = n.getInt(2)
                    val ch = n.getJSONArray(7)
                    GroupNode(m, if (ai >= 0) anims[ai] else null, n.getInt(3), f(n, 4), f(n, 5), f(n, 6), IntArray(ch.length()) { ch.getInt(it) })
                }
                "p" -> ShapeNode(m, svgPath(n.getString(2)), paints[n.getInt(3)]).also { s -> if (s.paint.evenOdd) s.path.fillType = Path.FillType.EVEN_ODD }
                "c" -> ShapeNode(m, Path().apply { addCircle(f(n, 2), f(n, 3), f(n, 4), Path.Direction.CW) }, paints[n.getInt(5)])
                "e" -> ShapeNode(m, Path().apply { addOval(RectF(f(n, 2) - f(n, 4), f(n, 3) - f(n, 5), f(n, 2) + f(n, 4), f(n, 3) + f(n, 5)), Path.Direction.CW) }, paints[n.getInt(6)])
                "r" -> {
                    val x = f(n, 2); val y = f(n, 3); val w = f(n, 4); val h = f(n, 5)
                    val rx = minOf(f(n, 6), w / 2); val ry = minOf(f(n, 7), h / 2)
                    ShapeNode(m, Path().apply { if (rx > 0 || ry > 0) addRoundRect(RectF(x, y, x + w, y + h), rx, ry, Path.Direction.CW) else addRect(x, y, x + w, y + h, Path.Direction.CW) }, paints[n.getInt(8)])
                }
                else -> error("nœud inconnu")
            }
        }
        @Suppress("UNCHECKED_CAST") val nn = nodes as Array<EmojiNode>
        fun leaves(i: Int): Int = when (val n = nn[i]) { is ShapeNode -> 1; is GroupNode -> n.children.sumOf { leaves(it) } }
        for (n in nn) if (n is GroupNode) n.multiLeaf = n.children.sumOf { leaves(it) } > 1

        val ea = o.getJSONArray("emojis")
        val all = (0 until ea.length()).map { i ->
            val e = ea.getJSONArray(i)
            LucioleEmoji(i, e.getString(0), e.getString(1), e.getString(2), e.getString(3), e.getInt(4))
        }
        val byCode = all.associateBy { it.code }
        val la = o.getJSONArray("legacy")
        val legacy = (0 until la.length()).map { i -> LucioleEmoji(-1, i.toString(), "Emoji $i", "Emoji $i", "legacy", la.getInt(i)) }
        val qa = o.getJSONArray("quick")
        val quick = (0 until qa.length()).mapNotNull { byCode[qa.getString(it)] }
        return Data(cats, all, byCode, legacy, quick, nn)
    }
}
