package com.spiritua.tessera.guetteur

enum class Raison { TELEPHONE, VISAGE }

enum class Sensibilite(val telephone: Float, val visage: Float) {
    BASSE(0.60f, 0.70f), MOYENNE(0.45f, 0.55f), HAUTE(0.30f, 0.45f);

    companion object { fun de(cle: String?): Sensibilite = entries.firstOrNull { it.name == cle } ?: HAUTE }
}

/** Ce que la caméra a vu sur une image. */
class Vue(val visages: List<Float>, val telephone: Float, val infrarouge: Boolean)

/**
 * Décision, image par image. Un téléphone OU un deuxième visage, vu deux images de suite, rebrouille.
 * L'infrarouge seul ne rebrouille jamais : il rend les deux autres plus sensibles et supprime l'attente.
 */
class Vigie {
    private var tel = 0
    private var vis = 0
    private var dernier = Long.MIN_VALUE / 2
    var alerte: Raison? = null
        private set

    fun voir(v: Vue, s: Sensibilite, t: Long): Raison? {
        val aide = if (v.infrarouge) 0.12f else 0f
        val attente = if (v.infrarouge) 1 else 2
        tel = if (v.telephone >= s.telephone - aide) tel + 1 else 0
        vis = if (v.visages.count { it >= s.visage - aide } >= 2) vis + 1 else 0
        val r = when { tel >= attente -> Raison.TELEPHONE; vis >= attente -> Raison.VISAGE; else -> null }
        if (r != null) { alerte = r; dernier = t } else if (t - dernier > CALME_MS) alerte = null
        return alerte
    }

    companion object { /** Durée sans menace avant de proposer de relire. */ const val CALME_MS = 2500L }
}

/**
 * Point infrarouge d'une mise au point laser : une tache minuscule, très claire, sur fond sombre, qui
 * CLIGNOTE d'une image à l'autre. Expérimental : une lampe fixe ne clignote pas, un reflet peut tromper.
 */
class Infrarouge(private val cols: Int = 40, private val rows: Int = 30) {
    private val passe = ArrayDeque<BooleanArray>()

    /** [lum] : luminance 0..255 de l'image, ligne par ligne. */
    fun voir(lum: IntArray, w: Int, h: Int): Boolean {
        val somme = LongArray(cols * rows); val nb = IntArray(cols * rows); val clairs = IntArray(cols * rows)
        for (y in 0 until h) { val r = y * rows / h
            for (x in 0 until w) { val i = r * cols + x * cols / w; val l = lum[y * w + x]; somme[i] += l.toLong(); nb[i]++; if (l >= 238) clairs[i]++ } }
        val spots = BooleanArray(cols * rows)
        for (r in 1 until rows - 1) for (c in 1 until cols - 1) {
            val i = r * cols + c
            if (clairs[i] == 0) continue
            var voisins = 0L; var n = 0; var taille = 0
            for (dr in -1..1) for (dc in -1..1) { val j = i + dr * cols + dc; taille += clairs[j]; if (j != i) { voisins += somme[j]; n += nb[j] } }
            if (taille * 700 <= w * h && voisins / maxOf(1, n) < 110) spots[i] = true
        }
        passe.addLast(spots); if (passe.size > 10) passe.removeFirst()
        if (passe.size < 6) return false
        for (r in 1 until rows - 1) for (c in 1 until cols - 1) {
            var avant = false; var bascules = 0; var allumes = 0
            passe.forEachIndexed { k, s ->
                var on = false
                for (dr in -1..1) for (dc in -1..1) if (s[(r + dr) * cols + c + dc]) on = true
                if (on) allumes++
                if (k > 0 && on != avant) bascules++
                avant = on
            }
            if (allumes >= 2 && bascules >= 3) return true
        }
        return false
    }
    fun oublier() = passe.clear()
}
