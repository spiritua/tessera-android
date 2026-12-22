package com.spiritua.tessera.ui.emoji

import androidx.annotation.StringRes
import com.spiritua.tessera.R
import com.spiritua.tessera.i18n.Tr
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.spiritua.tessera.ui.components.parseSvgPath
import kotlin.math.sin

/**
 * Emojis maison Tessera (portage de la structure de pe/emoji : couleur × yeux × bouche × accessoire,
 * chacun animé). Corps = pièce de puzzle. Les emojis et réactions ne sont JAMAIS chiffrés ni brouillés.
 */
enum class EyeStyle(@StringRes val labelRes: Int) { POINTS(R.string.points), JOIE(R.string.joyeux), DODO(R.string.endormis), CLIN(R.string.clin_d_oeil), COEURS(R.string.coeurs), GRANDS(R.string.grands_yeux), CROIX(R.string.croix), FACHE(R.string.faches);
    val label: String get() = Tr.s(labelRes) }
enum class MouthStyle(@StringRes val labelRes: Int) { SOURIRE(R.string.sourire), RIRE(R.string.rire), LANGUE(R.string.rire_langue), NEUTRE(R.string.neutre), TRISTE(R.string.triste), OH(R.string.oh), VAGUE(R.string.ondulee), DENTS(R.string.dents_serrees);
    val label: String get() = Tr.s(labelRes) }
enum class Extra(@StringRes val labelRes: Int) { AUCUN(R.string.aucun), LARMES(R.string.larmes), JOUES(R.string.joues_roses), AUREOLE(R.string.aureole), COEURS(R.string.petits_coeurs);
    val label: String get() = Tr.s(labelRes) }
enum class Anim { BOB, SHAKE, WOBBLE, ANGRY, BREATHE }

data class TesseraEmoji(val id: Int, @StringRes val colorRes: Int, val color: Color, val eyes: EyeStyle, val mouth: MouthStyle, val extra: Extra) {
    val colorName: String get() = Tr.s(colorRes)
    val label: String get() = "$colorName · ${eyes.label} · ${mouth.label}" + if (extra != Extra.AUCUN) " · ${extra.label}" else ""
    /** Même règle que la démo : fâché/dents = colère, rire/langue = secousse, endormi = respiration. */
    val anim: Anim get() = when {
        eyes == EyeStyle.FACHE || mouth == MouthStyle.DENTS -> Anim.ANGRY
        mouth == MouthStyle.RIRE || mouth == MouthStyle.LANGUE -> Anim.SHAKE
        eyes == EyeStyle.DODO -> Anim.BREATHE
        eyes == EyeStyle.CROIX -> Anim.WOBBLE
        else -> Anim.BOB
    }
}

object EmojiCatalog {
    val COLORS = listOf(
        R.string.soleil to Color(0xFFFFB36B), R.string.corail to Color(0xFFFF6B4A), R.string.menthe to Color(0xFF7FE0C4), R.string.violet to Color(0xFF6A5CFF),
        R.string.rose to Color(0xFFE2557A), R.string.citron to Color(0xFFFFD84A), R.string.ciel to Color(0xFF4FC3FF), R.string.pomme to Color(0xFF9BE36B),
        R.string.lilas to Color(0xFFC78BFF), R.string.sable to Color(0xFFF5C99B), R.string.cacao to Color(0xFF8A5A3C), R.string.bonbon to Color(0xFFFF9EC7),
    )

    /** Catalogue déterministe : toutes les combinaisons couleur × yeux × bouche, puis variantes à accessoire. */
    val all: List<TesseraEmoji> by lazy {
        val out = ArrayList<TesseraEmoji>(1004)
        var id = 0
        for ((cn, c) in COLORS) for (e in EyeStyle.entries) for (m in MouthStyle.entries) out += TesseraEmoji(id++, cn, c, e, m, Extra.AUCUN)
        val extras = Extra.entries.drop(1)
        var i = 0
        while (out.size < 1004) {
            val (cn, c) = COLORS[i % COLORS.size]
            out += TesseraEmoji(id++, cn, c, EyeStyle.entries[(i / 3) % EyeStyle.entries.size], MouthStyle.entries[(i / 7) % MouthStyle.entries.size], extras[i % extras.size])
            i++
        }
        out
    }

    /** Sélection mise en avant (réactions rapides). */
    val quick: List<TesseraEmoji> by lazy { listOf(0, 9, 13, 36, 100, 203, 330, 461).map { all[it % all.size] } }
}

private const val PIECE = "M20 22h18c0-13 24-13 24 0h18v18c13 0 13 24 0 24v16h-18c0-11-24-11-24 0H20V64c11 0 11-24 0-24z"
private val INK = Color(0xFF120F33)

@Composable
fun EmojiGlyph(emoji: TesseraEmoji, size: Dp = 40.dp, modifier: Modifier = Modifier, animated: Boolean = true) {
    val body: Path = remember { parseSvgPath(PIECE) }
    val transition = rememberInfiniteTransition(label = "emoji")
    val t by transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(if (emoji.anim == Anim.ANGRY) 360 else 2400, easing = LinearEasing), RepeatMode.Restart),
        label = "t",
    )
    val phase = if (animated) t else 0f
    Canvas(modifier.size(size)) {
        val k = this.size.width / 100f
        scale(k, pivot = Offset.Zero) {
            val wave = sin(phase * 2 * Math.PI).toFloat()
            val dy = if (emoji.anim == Anim.BOB) -4f * (0.5f - 0.5f * kotlin.math.cos(phase * 2 * Math.PI).toFloat()) else 0f
            val dx = if (emoji.anim == Anim.ANGRY) 2f * wave else 0f
            val rot = when (emoji.anim) { Anim.SHAKE -> 7f * wave; Anim.WOBBLE -> 5f * wave; else -> 0f }
            val breathe = if (emoji.anim == Anim.BREATHE) 1f + 0.04f * wave else 1f
            translate(dx, dy) {
                rotate(rot, pivot = Offset(50f, 50f)) {
                    scale(breathe, pivot = Offset(50f, 50f)) {
                        translate(0f, 3f) { drawPath(body, Color.Black.copy(alpha = 0.28f)) }
                        drawPath(body, emoji.color)
                        drawPath(body, Color.White.copy(alpha = 0.35f), style = Stroke(width = 2.5f))
                        drawPath(body, INK.copy(alpha = 0.3f), style = Stroke(width = 2f))
                        drawEyes(emoji.eyes, phase)
                        drawMouth(emoji.mouth)
                        drawExtra(emoji.extra, phase)
                    }
                }
            }
        }
    }
}

private val inkStroke = Stroke(width = 4f, cap = StrokeCap.Round, join = StrokeJoin.Round)
private val pathCache = HashMap<String, Path>()
private fun p(d: String): Path = pathCache.getOrPut(d) { parseSvgPath(d) }

private fun DrawScope.drawEyes(style: EyeStyle, phase: Float) {
    val blinkClosed = (phase % 1f) in 0.90f..0.96f
    when (style) {
        EyeStyle.POINTS -> if (blinkClosed) drawPath(p("M37 48h8M55 48h8"), INK, style = inkStroke) else {
            drawCircle(INK, 4f, Offset(41f, 48f)); drawCircle(INK, 4f, Offset(59f, 48f))
        }
        EyeStyle.JOIE -> drawPath(p("M35 50l6-5 6 5M53 50l6-5 6 5"), INK, style = inkStroke)
        EyeStyle.DODO -> drawPath(p("M35 48q6 4 12 0M53 48q6 4 12 0"), INK, style = inkStroke)
        EyeStyle.CLIN -> { drawCircle(INK, 4f, Offset(41f, 48f)); drawPath(p("M55 48h9"), INK, style = inkStroke) }
        EyeStyle.COEURS -> {
            val s = 1f + 0.2f * sin(phase * 4 * Math.PI).toFloat()
            for (x in listOf(34f, 52f)) translate(x, 42f) { scale(s, pivot = Offset(7f, 5f)) { drawPath(p("M0 3C0-2 7-3 7 2c0-5 7-4 7 1 0 5-7 9-7 9S0 8 0 3z"), Color(0xFFFF4D6D)) } }
        }
        EyeStyle.GRANDS -> {
            drawCircle(Color.White, 8f, Offset(40f, 48f)); drawCircle(Color.White, 8f, Offset(60f, 48f))
            val look = 3f * sin(phase * 2 * Math.PI).toFloat()
            drawCircle(INK, 4f, Offset(42f + look, 49f)); drawCircle(INK, 4f, Offset(62f + look, 49f))
        }
        EyeStyle.CROIX -> drawPath(p("M36 43l9 9M45 43l-9 9M55 43l9 9M64 43l-9 9"), INK, style = inkStroke)
        EyeStyle.FACHE -> {
            drawCircle(INK, 4f, Offset(41f, 49f)); drawCircle(INK, 4f, Offset(59f, 49f))
            drawPath(p("M34 40l11 5M66 40l-11 5"), INK, style = inkStroke)
        }
    }
}

private fun DrawScope.drawMouth(style: MouthStyle) {
    when (style) {
        MouthStyle.SOURIRE -> drawPath(p("M39 58q11 10 22 0"), INK, style = inkStroke)
        MouthStyle.RIRE -> drawPath(p("M38 57h24q0 13-12 13t-12-13z"), INK)
        MouthStyle.LANGUE -> { drawPath(p("M38 57h24q0 13-12 13t-12-13z"), INK); drawPath(p("M44 65q6-5 12 0q0 5-6 5t-6-5z"), Color(0xFFFF7A9A)) }
        MouthStyle.NEUTRE -> drawPath(p("M41 62h18"), INK, style = inkStroke)
        MouthStyle.TRISTE -> drawPath(p("M40 65q10-8 20 0"), INK, style = inkStroke)
        MouthStyle.OH -> drawOval(INK, Offset(45f, 57f), Size(10f, 12f))
        MouthStyle.VAGUE -> drawPath(p("M38 63q3-4 6 0t6 0 6 0 6 0"), INK, style = Stroke(width = 2.5f, cap = StrokeCap.Round))
        MouthStyle.DENTS -> {
            drawRoundRect(Color.White, Offset(37f, 57f), Size(26f, 11f), androidx.compose.ui.geometry.CornerRadius(3f, 3f))
            drawPath(p("M37 62.5h26M43.5 57v11M50 57v11M56.5 57v11"), INK, style = Stroke(width = 1.8f))
        }
    }
}

private fun DrawScope.drawExtra(extra: Extra, phase: Float) {
    when (extra) {
        Extra.AUCUN -> Unit
        Extra.LARMES -> {
            val d = (phase * 18f) % 18f - 4f
            translate(0f, d) {
                drawPath(p("M30 52q-4 7 0 10q4-3 0-10z"), Color(0xFF8FD6FF))
                drawPath(p("M70 52q-4 7 0 10q4-3 0-10z"), Color(0xFF8FD6FF))
            }
        }
        Extra.JOUES -> {
            drawOval(Color(0x8CFF4D6D), Offset(28f, 55f), Size(10f, 6f))
            drawOval(Color(0x8CFF4D6D), Offset(62f, 55f), Size(10f, 6f))
        }
        Extra.AUREOLE -> drawOval(Color(0xFFFFD84A), Offset(34f, 5.5f - 2f * sin(phase * 2 * Math.PI).toFloat()), Size(32f, 9f), style = Stroke(width = 3.5f))
        Extra.COEURS -> translate(70f, 30f - phase * 16f) { scale(0.8f, pivot = Offset.Zero) { drawPath(p("M0 3C0-2 7-3 7 2c0-5 7-4 7 1 0 5-7 9-7 9S0 8 0 3z"), Color(0xFFFF4D6D).copy(alpha = 1f - phase)) } }
    }
}
