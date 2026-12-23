package com.spiritua.tessera.ui.emoji

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.spiritua.tessera.security.InputRules

/**
 * Texte en cours de saisie. Dans le champ, un emoji maison est UN caractère (zone à usage privé Unicode,
 * U+E000 + rang dans le catalogue) : curseur, sélection et suppression sont donc exacts sans aucun calcul.
 * Ce caractère ne sort jamais du champ : l'envoi et la copie utilisent les jetons « :code: ».
 */
object EmojiDraft {
    private const val BASE = 0xE000
    /** Deux-points suivi d'un début de code : collé à un jeton, il serait lu comme un autre jeton. */
    private val OPEN_TOKEN = Regex(":[a-z0-9~]{1,33}$")

    fun charOf(e: LucioleEmoji): Char = (BASE + e.index).toChar()

    fun emojiOf(c: Char): LucioleEmoji? =
        if (c.code < BASE || !EmojiCatalog.isLoaded) null else EmojiCatalog.all.getOrNull(c.code - BASE)

    fun hasEmoji(text: CharSequence): Boolean = text.any { emojiOf(it) != null }

    /** Jetons « :code: » → caractères du champ. Un code inconnu reste du texte. */
    fun decode(tokens: String): String {
        if (':' !in tokens) return tokens
        val sb = StringBuilder(tokens.length)
        for (s in EmojiTokens.parse(tokens)) when (s) {
            is EmojiTokens.Segment.Text -> sb.append(s.text)
            is EmojiTokens.Segment.Emoji -> if (s.emoji.index >= 0) sb.append(charOf(s.emoji)) else sb.append(s.raw)
        }
        return sb.toString()
    }

    /** Caractères du champ → jetons « :code: » (« 19:30 » collé à un emoji : une espace les sépare). */
    fun encode(text: String): String {
        val sb = StringBuilder(text.length)
        var tokenEnd = 0 // le « : » final d'un jeton déjà écrit ne peut plus en ouvrir un
        for (c in text) {
            val e = emojiOf(c)
            if (e == null) { sb.append(c); continue }
            if (OPEN_TOKEN.containsMatchIn(sb.substring(maxOf(tokenEnd, sb.length - 34)))) sb.append(' ')
            sb.append(e.token)
            tokenEnd = sb.length
        }
        return sb.toString()
    }

    /** Coupe [text] pour que sa forme envoyée tienne en [max] caractères, sans couper un emoji. */
    fun cap(text: String, max: Int): String {
        if (encode(text).length <= max) return text
        var lo = 0
        var hi = text.length
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (encode(text.substring(0, mid)).length <= max) lo = mid else hi = mid - 1
        }
        return InputRules.capChars(text, lo)
    }

    /** Saisie nettoyée (InputRules), jetons collés ou tapés convertis, longueur bornée, curseur à sa place. */
    fun clean(v: TextFieldValue, max: Int, multiline: Boolean): TextFieldValue {
        fun one(s: String) = decode(InputRules.cleanTyping(s, max, multiline))
        val text = cap(one(v.text), max)
        if (text == v.text) return v
        fun at(i: Int) = one(v.text.substring(0, i)).length.coerceAtMost(text.length)
        return TextFieldValue(text, TextRange(at(v.selection.start), at(v.selection.end)))
    }

    /** Insère [e] au curseur (ou à la place de la sélection) ; sans effet si le message est plein. */
    fun insert(v: TextFieldValue, e: LucioleEmoji, max: Int): TextFieldValue {
        val text = v.text.replaceRange(v.selection.min, v.selection.max, charOf(e).toString())
        if (encode(text).length > max) return v
        return TextFieldValue(text, TextRange(v.selection.min + 1))
    }

    /** Lecture d'écran : chaque emoji par son nom. */
    fun spoken(text: String, english: Boolean): String {
        val sb = StringBuilder()
        for (c in text) emojiOf(c)?.let { sb.append(' ').append(it.name(english)).append(' ') } ?: sb.append(c)
        return sb.toString().trim()
    }
}
