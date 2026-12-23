package com.spiritua.tessera.ui.emoji

import android.content.Context
import android.graphics.drawable.BitmapDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ImageSpan

/**
 * Emojis dans le texte d'un message : « :code: » (catalogue actuel) ou « :N: » (anciens identifiants
 * numériques de l'ancien sélecteur, entourés d'espaces comme il les insérait). Un code inconnu reste
 * du texte : jamais de plantage sur un message ancien ou abîmé.
 */
object EmojiTokens {
    private val TOKEN = Regex(":([a-z]{1,30}(?:~\\d{1,2})?|\\d{1,4}):")

    sealed class Segment {
        data class Text(val text: String) : Segment()
        data class Emoji(val emoji: LucioleEmoji, val raw: String) : Segment()
    }

    /** Emoji désigné par un jeton trouvé à [start]..[end] de [text], ou null. */
    private fun resolve(text: CharSequence, body: String, start: Int, end: Int): LucioleEmoji? {
        if (!EmojiCatalog.isLoaded) return null
        if (body[0].isDigit()) {
            // Ancien identifiant : seulement s'il est isolé (évite « 12:30:45 »).
            val before = start == 0 || text[start - 1].isWhitespace()
            val after = end == text.length || text[end].isWhitespace()
            return if (before && after) body.toIntOrNull()?.let { EmojiCatalog.legacy(it) } else null
        }
        return EmojiCatalog.byCode(body)
    }

    fun parse(text: String): List<Segment> {
        val out = ArrayList<Segment>()
        var last = 0
        var m = TOKEN.find(text)
        while (m != null) {
            val e = resolve(text, m.groupValues[1], m.range.first, m.range.last + 1)
            if (e == null) {
                // Pas un emoji : on repart du deux-points final, qui peut ouvrir le vrai jeton (« 19:30:sourire: »).
                m = TOKEN.find(text, m.range.last)
                continue
            }
            if (m.range.first > last) out += Segment.Text(text.substring(last, m.range.first))
            out += Segment.Emoji(e, m.value)
            last = m.range.last + 1
            m = TOKEN.find(text, last)
        }
        if (last < text.length) out += Segment.Text(text.substring(last))
        return out
    }

    fun containsEmoji(text: String): Boolean = parse(text).any { it is Segment.Emoji }

    /** Texte où chaque jeton est remplacé par l'image fixe de l'emoji (rendu de texte natif). */
    fun spannable(context: Context, text: String, sizePx: Int): CharSequence {
        val sb = SpannableStringBuilder()
        for (s in parse(text)) when (s) {
            is Segment.Text -> sb.append(s.text)
            is Segment.Emoji -> {
                val start = sb.length
                sb.append("\uFFFC")
                val d = BitmapDrawable(context.resources, EmojiRenderer.bitmap(s.emoji, sizePx)).apply { setBounds(0, 0, sizePx, sizePx) }
                sb.setSpan(ImageSpan(d, ImageSpan.ALIGN_BOTTOM), start, start + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        return sb
    }
}
