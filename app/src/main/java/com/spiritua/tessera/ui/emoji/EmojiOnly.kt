package com.spiritua.tessera.ui.emoji

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.spiritua.tessera.data.SealedMedia
import com.spiritua.tessera.domain.ReadMode
import com.spiritua.tessera.ui.theme.motionAllowed

/**
 * « Emojis jamais brouillés » : règle d'affichage, après déchiffrement local. Le message reste chiffré
 * de bout en bout et au repos comme les autres.
 */
object EmojiOnly {
    /** Emojis d'un message qui ne contient rien d'autre, ou null (texte, message mixte, code inconnu). */
    fun of(media: SealedMedia?): List<LucioleEmoji>? {
        val plain = runCatching { media?.open() }.getOrNull() ?: return null
        return try {
            // Examen sur les octets : un message ordinaire n'est jamais transformé en texte ici.
            if (isCandidate(plain)) of(String(plain, Charsets.UTF_8)) else null
        } finally {
            plain.fill(0)
        }
    }

    fun of(text: String): List<LucioleEmoji>? {
        val segments = EmojiTokens.parse(text)
        if (segments.any { it is EmojiTokens.Segment.Text && it.text.isNotBlank() }) return null
        return segments.filterIsInstance<EmojiTokens.Segment.Emoji>().map { it.emoji }.ifEmpty { null }
    }

    /** Vrai si [b] n'est fait que de « :code: » et de blancs (sans vérifier que les codes existent). */
    internal fun isCandidate(b: ByteArray): Boolean {
        var tokens = 0
        var i = 0
        while (i < b.size) {
            when (b[i].toInt().toChar()) {
                ' ', '\n' -> i++
                ':' -> {
                    val start = ++i
                    while (i < b.size && b[i].toInt().toChar().let { it in 'a'..'z' || it in '0'..'9' || it == '~' }) i++
                    if (i == start || i >= b.size || b[i].toInt().toChar() != ':') return false
                    i++
                    tokens++
                }
                else -> return false
            }
        }
        return tokens > 0
    }

    /** Éclair reçu : montré à la première vue et pendant celle-ci ([flashing]), plus jamais ensuite. */
    fun visible(fromMe: Boolean, mode: ReadMode, opened: Boolean, flashing: Boolean): Boolean =
        fromMe || !mode.singleView || !opened || flashing
}

/** Emojis d'un message, en grand s'ils sont peu nombreux ; au-delà de 12, images fixes. */
@Composable
fun EmojiOnlyView(emojis: List<LucioleEmoji>, modifier: Modifier = Modifier) {
    val n = emojis.size
    if (n == 0) return
    val (cell, perRow) = when { n <= 3 -> 52.dp to 3; n <= 12 -> 38.dp to 6; else -> 28.dp to 8 }
    val cols = minOf(n, perRow)
    val rows = (n + cols - 1) / cols
    val motion = n <= 12 && motionAllowed()
    val en = emojiEnglish()
    val label = remember(emojis, en) { emojis.take(12).joinToString(", ") { it.name(en) } + if (n > 12) "…" else "" }
    val clock = remember { mutableLongStateOf(0L) }
    if (motion) LaunchedEffect(emojis) {
        val start = withFrameMillis { it }
        while (true) withFrameMillis { clock.longValue = it - start }
    }
    Canvas(modifier.size(cell * cols, cell * rows).semantics { contentDescription = label }) {
        val px = size.width / cols
        val side = px * 0.92f
        val t = if (motion) clock.longValue else null
        drawIntoCanvas {
            val c = it.nativeCanvas
            emojis.forEachIndexed { i, e ->
                val x = (i % cols) * px + (px - side) / 2
                val y = (i / cols) * px + (px - side) / 2
                if (t == null) c.drawBitmap(EmojiRenderer.bitmap(e, side.toInt()), x, y, null)
                else {
                    val save = c.save()
                    c.translate(x, y)
                    EmojiRenderer.draw(c, e, side, t)
                    c.restoreToCount(save)
                }
            }
        }
    }
}
