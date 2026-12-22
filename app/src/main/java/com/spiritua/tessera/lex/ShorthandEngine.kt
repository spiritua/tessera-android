package com.spiritua.tessera.lex

/**
 * Écriture abrégée (style sténo) : « bjr » + espace → « bonjour ».
 *
 * Le dictionnaire est fixe (~20 000 raccourcis : [std] = usages courants prioritaires, [gen] = lexique
 * général) et seulement consultable : pas de raccourcis personnels. Code pur (testé en JVM).
 */
class ShorthandEngine(
    private val std: Map<String, String>,
    private val gen: Map<String, String>,
) {
    val size: Int get() = std.size + gen.size

    /** Expansion d'un mot isolé (insensible à la casse ; la majuscule initiale est conservée). */
    fun expand(word: String): String? {
        if (word.isEmpty()) return null
        val key = word.lowercase()
        val hit = std[key] ?: gen[key] ?: return null
        return if (word[0].isUpperCase()) hit.replaceFirstChar { it.titlecase() } else hit
    }

    /**
     * Appelé à chaque frappe. Si le texte vient de recevoir un séparateur (espace ou ponctuation)
     * juste après un raccourci connu, renvoie le texte avec le raccourci remplacé ; sinon `null`.
     */
    fun onTextChanged(old: String, new: String): String? {
        if (new.length != old.length + 1 || !new.startsWith(old)) return null
        val sep = new.last()
        if (!isSeparator(sep)) return null
        val body = new.dropLast(1)
        var start = body.length
        while (start > 0 && isWordChar(body[start - 1])) start--
        if (start == body.length) return null
        val word = body.substring(start)
        val expanded = expand(word) ?: return null
        return body.substring(0, start) + expanded + sep
    }

    data class Entry(val shortcut: String, val full: String, val common: Boolean)

    /** Recherche consultative (par raccourci ou par mot complet), résultats limités. */
    fun search(query: String, limit: Int = 50): List<Entry> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return std.entries.take(limit).map { Entry(it.key, it.value, true) }
        val out = ArrayList<Entry>(limit)
        fun scan(map: Map<String, String>, common: Boolean, exact: Boolean) {
            for ((k, v) in map) {
                if (out.size >= limit) return
                val match = if (exact) k == q || v.lowercase() == q
                            else (k.startsWith(q) || v.lowercase().startsWith(q)) && k != q && v.lowercase() != q
                if (match && out.none { it.shortcut == k }) out += Entry(k, v, common)
            }
        }
        scan(std, true, true); scan(gen, false, true)
        scan(std, true, false); scan(gen, false, false)
        return out
    }

    companion object {
        fun isSeparator(c: Char): Boolean = c == ' ' || c == '\n' || c in ".,;:!?…"
        fun isWordChar(c: Char): Boolean = c.isLetterOrDigit()
    }
}
