package com.spiritua.tessera.ui.components

import android.content.Context
import android.content.res.Resources
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.spiritua.tessera.R
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

// =====================================================================================================
// « La ville lumière et la luciole » : un seul tableau de Paris (décor peint, éteint), détouré du ciel, et ses
// lumières découpées une à une. Or = Paris (fenêtres, réverbères) ; vert-jaune = la luciole, ce qui est vivant.
// Règle : la fenêtre d'un proche allumée veut dire « un message t'attend », JAMAIS « cette personne est en ligne ».
// La tour Eiffel n'est jamais éclairée (son éclairage de nuit est protégé).
// =====================================================================================================

/** Une lumière du tableau (repère 1080 × 1920) : centre, place dans la planche, place dans le tableau. */
class Lumiere(val x: Int, val y: Int, val sx: Int, val sy: Int, val w: Int, val h: Int, val reverbere: Boolean, val dx: Int, val dy: Int)

/** Géométrie et règles pures du décor (testées en JVM). */
object VilleMath {
    const val W = 1080f
    const val H = 1920f
    /** Première ligne de l'image détourée dans le tableau. */
    const val HAUT = 820f
    const val HORIZON = 1050f

    private val TABLE = intArrayOf(
        205, 1090, 34, 1242, 19, 36, 0, 198, 1074,
        128, 1093, 1138, 904, 23, 43, 0, 118, 1074,
        266, 1160, 948, 904, 23, 58, 0, 257, 1133,
        312, 1157, 1083, 904, 19, 46, 0, 305, 1138,
        269, 1226, 1110, 904, 20, 45, 0, 261, 1208,
        143, 1242, 915, 904, 25, 59, 0, 132, 1216,
        83, 1249, 878, 904, 29, 61, 0, 72, 1220,
        417, 1241, 1169, 904, 23, 42, 0, 405, 1223,
        378, 1244, 61, 1242, 13, 35, 0, 374, 1232,
        556, 1287, 979, 904, 26, 55, 0, 541, 1262,
        808, 1311, 841, 904, 29, 62, 0, 793, 1286,
        417, 1349, 0, 1242, 26, 42, 0, 404, 1331,
        380, 1360, 1013, 904, 27, 54, 0, 367, 1336,
        554, 1386, 801, 904, 32, 63, 0, 537, 1359,
        709, 1412, 756, 904, 37, 70, 0, 691, 1383,
        170, 1408, 1048, 904, 27, 52, 0, 157, 1385,
        1020, 1735, 704, 904, 44, 94, 0, 999, 1693,
        305, 1712, 583, 904, 48, 114, 0, 283, 1665,
        122, 1746, 639, 904, 57, 102, 0, 96, 1701,
        367, 1436, 0, 492, 345, 404, 1, 160, 1220,
        477, 1408, 342, 904, 233, 321, 1, 331, 1246,
        453, 1532, 0, 904, 334, 330, 1, 313, 1377,
        632, 1648, 0, 0, 496, 484, 1, 393, 1413,
        813, 1740, 504, 0, 577, 471, 1, 503, 1449,
        515, 1804, 353, 492, 527, 388, 1, 243, 1532,
    )
    val lumieres: List<Lumiere> = List(TABLE.size / 9) { i ->
        fun v(k: Int) = TABLE[i * 9 + k]
        Lumiere(v(0), v(1), v(2), v(3), v(4), v(5), v(6) == 1, v(7), v(8))
    }

    /** Fenêtres réservées aux proches, les mieux visibles : jamais allumées sans message en attente. */
    val fenetresProches = intArrayOf(10, 4, 14, 15, 9, 17, 13)

    /** Réverbères dans l'ordre où la luciole les allume (du plus proche au plus lointain). */
    val reverberes: List<Int> = lumieres.indices.filter { lumieres[it].reverbere }.sortedByDescending { lumieres[it].y }

    /** Fenêtre d'un proche : stable, d'après son identifiant (deux proches peuvent partager un immeuble). */
    fun fenetreDe(linkId: String): Int = fenetresProches[Math.floorMod(linkId.hashCode() * 31 + 7, fenetresProches.size)]

    /** Échelle et origine du tableau, ancré en bas : il couvre la largeur, et laisse toujours du ciel. */
    fun cadre(w: Float, h: Float): Cadre {
        val k = min(max(w / W, h / H), h / 1420f)
        return Cadre(k, (w - W * k) / 2f, h - H * k)
    }

    /** Part de fenêtres anonymes allumées selon l'heure : la soirée vit, la nuit profonde dort, le jour n'allume rien. */
    fun partAllumee(hour: Float, dusk: Float, dawn: Float, day: Float): Float {
        val nuit = when {
            hour >= 18f || hour < 0.5f -> 0.85f
            hour < 5f -> 0.25f
            else -> 0.5f
        }
        return (nuit * (1f - day) * (1f - 0.45f * dawn) * (1f - 0.25f * dusk)).coerceIn(0f, 1f)
    }

    /** Éclat voulu de chaque lumière (0 à 1), sans tenir compte des proches. */
    fun ambiance(m: SkyMoment): FloatArray {
        val w = SkyMath.weights(m.hour, m.dayOfYear)
        val part = partAllumee(m.hour, w[0], w[1], w[2])
        val r = Random(m.seed xor (m.hour.toInt() / 2).toLong())
        val lampes = 1f - SkyMath.smoothF((w[2] - 0.15f) / 0.45f)
        return FloatArray(lumieres.size) { i ->
            val tirage = r.nextFloat()
            when {
                lumieres[i].reverbere -> lampes
                i in m.attendues -> 1f
                i in fenetresProches -> 0f
                else -> if (tirage < part) 0.9f else 0f
            }
        }
    }
}

class Cadre(val k: Float, val x: Float, val y: Float) {
    fun lumiere(i: Int) = VilleMath.lumieres[i].let { Offset(x + it.x * k, y + it.y * k) }
}

/** Images du décor, décodées une seule fois pour toute l'appli. */
internal object DecorImages {
    @Volatile private var ville: ImageBitmap? = null
    @Volatile private var lumieres: ImageBitmap? = null
    @Volatile private var nuages: ImageBitmap? = null
    fun ville(r: Resources) = ville ?: ImageBitmap.imageResource(r, R.drawable.decor_ville).also { ville = it }
    fun lumieres(r: Resources) = lumieres ?: ImageBitmap.imageResource(r, R.drawable.decor_lumieres).also { lumieres = it }
    fun nuages(r: Resources) = nuages ?: ImageBitmap.imageResource(r, R.drawable.decor_nuages).also { nuages = it }
}

/**
 * État vivant de la ville, partagé par tous les écrans (un seul Paris derrière l'appli). En mémoire seulement :
 * aucune trace de qui a écrit ne part d'ici. Fil principal uniquement.
 */
object VilleLumiere {
    /** Fenêtres des proches dont un message attend. */
    var attendues by mutableStateOf(emptySet<Int>())
    /** Alerte du Guetteur : tout Paris s'éteint. */
    var eteinte by mutableStateOf(false)
        private set
    /** Un appel occupe l'écran : les décors du dessous ne bougent plus. */
    var couverte by mutableStateOf(false)
    /** Fenêtre éclairée quelques secondes par la luciole qui vient d'y porter un message. */
    internal val visites = mutableStateMapOf<Int, Long>()
    internal val niveaux = FloatArray(VilleMath.lumieres.size)
    internal val eclats = FloatArray(VilleMath.lumieres.size)
    internal var dernier = 0L
    /** Dernier cadre dessiné : les vols visent la vraie place des fenêtres, même clavier ouvert. */
    internal var cadre: Cadre? = null

    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val rallumer = Runnable { eteinte = false }

    /** Tout s'éteint d'un coup, puis se rallume une fois le danger passé. */
    fun eteindre(dureeMs: Long = 3_200L) {
        eteinte = true
        main.removeCallbacks(rallumer)
        main.postDelayed(rallumer, dureeMs)
    }

    /** La luciole se pose à la fenêtre [i]. */
    fun visiter(i: Int) {
        eclats[i] = 1f
        visites[i] = SystemClock.uptimeMillis()
        main.postDelayed({ if ((visites[i] ?: 0L) + 4_000L <= SystemClock.uptimeMillis()) visites.remove(i) }, 4_100L)
    }

    // ---------------------------------------------------------------- Première ouverture du jour
    private const val K_JOUR = "allumage"
    @Volatile private var premiere: Boolean? = null
    /** Début de la ronde de la luciole (uptime), 0 si elle n'a pas lieu. */
    internal var ronde = 0L

    /** Vrai toute la durée du premier lancement de la journée ; la journée est notée aussitôt. */
    fun premiereOuverture(context: Context): Boolean = premiere ?: synchronized(this) {
        premiere ?: run {
            val today = EssaimRules.dayIndex(System.currentTimeMillis())
            val p = runCatching { context.applicationContext.getSharedPreferences("ambiance", Context.MODE_PRIVATE) }.getOrNull()
            val r = p != null && p.getLong(K_JOUR, Long.MIN_VALUE) != today
            if (r) p?.edit()?.putLong(K_JOUR, today)?.apply()
            premiere = r
            r
        }
    }

    /** Une seule ronde par jour, au premier écran, et seulement quand les réverbères doivent être allumés. */
    internal fun commencerRonde(context: Context, nuit: Boolean) {
        if (rondeVue) return
        rondeVue = true
        if (nuit && premiereOuverture(context)) ronde = SystemClock.uptimeMillis()
    }
    private var rondeVue = false
}

/** Minutage de la ronde : six réverbères, puis les fenêtres. Rien n'attend la fin : l'écran reste utilisable. */
internal object Ronde {
    const val ENTREE = 650f
    const val PAS = 240f
    const val FENETRES = ENTREE + 6 * PAS
    const val FIN = FENETRES + 900f
    fun arrivee(rang: Int) = ENTREE + rang * PAS
    fun fenetre(i: Int) = FENETRES + (i * 7 % 19) * 45f

    /** Place de la luciole au temps [t], ou null hors de la ronde. */
    fun place(t: Float, c: Cadre, h: Float): Offset? {
        if (t < 0f || t > FIN) return null
        val l = VilleMath.reverberes
        if (t < ENTREE) return arc(Offset(-20f, h * 0.55f), c.lumiere(l[0]), t / ENTREE, 60f)
        val r = ((t - ENTREE) / PAS).toInt()
        if (r < l.size - 1) return arc(c.lumiere(l[r]), c.lumiere(l[r + 1]), (t - arrivee(r)) / PAS, 26f)
        val d = (t - arrivee(l.size - 1)) / (FIN - arrivee(l.size - 1))
        val a = c.lumiere(l.last())
        return arc(a, Offset(a.x + 420f * c.k, a.y - 900f * c.k), d, 120f)
    }

    private fun arc(a: Offset, b: Offset, u0: Float, haut: Float): Offset {
        val u = SkyMath.smoothF(u0)
        return Offset(a.x + (b.x - a.x) * u, a.y + (b.y - a.y) * u - 4 * haut * u * (1 - u))
    }
}

/** Avance les lumières vers leur éclat voulu et renvoie la part de la ville allumée (0 à 1). [fige] : sans animation. */
internal fun VilleLumiere.avancer(cible: FloatArray, proches: Boolean, fige: Boolean): Float {
    val now = SystemClock.uptimeMillis()
    val dt = if (fige) 0f else (now - dernier).coerceIn(0L, 64L).toFloat()
    dernier = now
    val r = if (ronde > 0L && !fige) (now - ronde).toFloat() else Float.MAX_VALUE
    if (r != Float.MAX_VALUE && r > Ronde.FIN) ronde = 0L
    var somme = 0f
    for (i in niveaux.indices) {
        var c = cible[i]
        if (proches && (i in attendues || visites.containsKey(i))) c = 1f
        if (r < Ronde.FIN) {
            val debut = if (VilleMath.lumieres[i].reverbere) Ronde.arrivee(VilleMath.reverberes.indexOf(i)) else Ronde.fenetre(i)
            if (r < debut) c = 0f else if (niveaux[i] < 0.05f && c > 0f) eclats[i] = 1f
        }
        if (eteinte) c = 0f
        val v = if (c < niveaux[i]) 90f else 260f
        niveaux[i] = if (fige) c else niveaux[i] + (c - niveaux[i]) * min(1f, dt / v)
        eclats[i] = if (fige) 0f else max(0f, eclats[i] - dt / 700f)
        somme += niveaux[i]
    }
    return somme / niveaux.size
}

/** Le tableau : la ville teintée par l'heure, puis chaque lumière ajoutée à sa place. */
internal fun DrawScope.drawVille(images: DecorImages, r: Resources, c: Cadre, gain: Color3, t: Long, fige: Boolean) {
    val ville = images.ville(r); val planche = images.lumieres(r)
    val m = ColorMatrix(
        floatArrayOf(
            gain.r, 0f, 0f, 0f, gain.plus,
            0f, gain.g, 0f, 0f, gain.plus,
            0f, 0f, gain.b, 0f, gain.plus,
            0f, 0f, 0f, 1f, 0f,
        ),
    )
    val filtre = ColorFilter.colorMatrix(m)
    // Écran très large (tablette couchée) : le tableau se répète en miroir de chaque côté.
    val cotes = if (c.x > 0f) 1 else 0
    for (n in -cotes..cotes) {
        withTransform({
            translate(c.x + n * VilleMath.W * c.k, c.y)
            scale(c.k, c.k, Offset.Zero)
            if (n != 0) scale(-1f, 1f, Offset(VilleMath.W / 2f, 0f))
        }) {
            drawImage(ville, topLeft = Offset(0f, VilleMath.HAUT), colorFilter = filtre)
            VilleMath.lumieres.forEachIndexed { i, l ->
                val a = VilleLumiere.niveaux[i]
                if (a < 0.01f) return@forEachIndexed
                val vie = if (fige) 1f else if (l.reverbere) 1f - 0.05f * sin(t / 170f + i * 2) - 0.03f * sin(t / 61f + i) else 1f - 0.03f * sin(t / 900f + i)
                drawImage(
                    planche, IntOffset(l.sx, l.sy), IntSize(l.w, l.h), IntOffset(l.dx, l.dy), IntSize(l.w, l.h),
                    alpha = (a * vie).coerceIn(0f, 1f), blendMode = BlendMode.Plus,
                )
                val f = VilleLumiere.eclats[i]
                val halo = if (l.reverbere || i !in VilleMath.fenetresProches) 0f else 0.22f * a
                val g = max(f * 0.6f, halo)
                if (n == 0 && g > 0.01f) {
                    val rad = if (l.reverbere) 95f else 70f + 40f * f
                    drawCircle(Brush.radialGradient(listOf(Color(1f, 0.84f, 0.52f, g), Color(1f, 0.74f, 0.36f, 0f)), Offset(l.x.toFloat(), l.y.toFloat()), rad), rad, Offset(l.x.toFloat(), l.y.toFloat()))
                }
            }
        }
    }
}

/** Gains de couleur de la ville selon l'heure. */
data class Color3(val r: Float, val g: Float, val b: Float, val plus: Float) {
    fun vers(o: Color3, k: Float) = Color3(r + (o.r - r) * k, g + (o.g - g) * k, b + (o.b - b) * k, plus + (o.plus - plus) * k)
}

/** Nuages : une bande sans raccord qui dérive très lentement, teintée par l'heure. */
internal fun DrawScope.drawNuages(img: ImageBitmap, c: Cadre, teinte: Color, alpha: Float, t: Long) {
    if (alpha <= 0.01f) return
    val lw = 1440f * c.k; val lh = 780f * c.k
    val y = c.y + 290f * c.k
    var x = -((t / 1000f * 5f * c.k) % lw)
    val f = ColorFilter.tint(teinte)
    while (x < size.width) {
        drawImage(img, IntOffset.Zero, IntSize(img.width, img.height), IntOffset(x.roundToInt(), y.roundToInt()), IntSize(lw.roundToInt() + 1, lh.roundToInt()), alpha = alpha, colorFilter = f)
        x += lw
    }
}

/** La luciole de la ronde du soir et sa traînée. */
internal fun DrawScope.drawRonde(sprite: ImageBitmap, c: Cadre, dp: Float) {
    val debut = VilleLumiere.ronde
    if (debut <= 0L) return
    val t = (SystemClock.uptimeMillis() - debut).toFloat()
    val p = Ronde.place(t, c, size.height) ?: return
    var av = p
    for (k in 1..16) {
        val q = Ronde.place(t - k * 28f, c, size.height) ?: break
        val a = 1f - k / 17f
        drawLine(Color(0.82f, 0.93f, 0.41f, 0.5f * a * a), av, q, (0.6f + 2.2f * a) * dp, StrokeCap.Round, blendMode = BlendMode.Plus)
        av = q
    }
    val r = 17f * dp * (0.85f + 0.15f * sin(t / 90f))
    val fin = ((Ronde.FIN - t) / 350f).coerceIn(0f, 1f)
    drawImage(sprite, IntOffset.Zero, IntSize(sprite.width, sprite.height), IntOffset((p.x - r).roundToInt(), (p.y - r).roundToInt()), IntSize((2 * r).roundToInt(), (2 * r).roundToInt()), alpha = fin, blendMode = BlendMode.Plus)
}

/** Voile de lecture, plus dense en haut (titres) ; toute la page pour les écrans chargés de texte. */
internal fun DrawScope.drawVoile(force: Float) {
    if (force > 0f) drawRect(Color(0xFF05070D).copy(alpha = force), Offset.Zero, Size(size.width, size.height))
}
