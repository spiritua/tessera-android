package com.spiritua.tessera.ui.emoji

import android.content.ClipData
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.em
import com.spiritua.tessera.ui.theme.TColors

/**
 * Chaque emoji du champ (un caractère, voir [EmojiDraft]) réserve sa place avec un tiret cadratin
 * transparent, large d'exactement 1 em dans Inter ; l'emoji est dessiné par-dessus. Un caractère pour
 * un caractère : les positions du texte affiché et du texte saisi sont les mêmes.
 */
private data object EmojiSlots : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        if (!EmojiDraft.hasEmoji(text)) return TransformedText(text, OffsetMapping.Identity)
        val shown = buildAnnotatedString {
            for (c in text) append(if (EmojiDraft.emojiOf(c) != null) '\u2014' else c)
            text.forEachIndexed { i, c -> if (EmojiDraft.emojiOf(c) != null) addStyle(SpanStyle(color = Color.Transparent, fontSize = 1.3.em), i, i + 1) }
        }
        return TransformedText(shown, OffsetMapping.Identity)
    }
}

/** Copier ou couper : les emojis partent en jetons « :code: », lisibles ailleurs et reconnus au collage. */
private class EmojiClipboard(private val base: Clipboard) : Clipboard by base {
    override suspend fun setClipEntry(clipEntry: ClipEntry?) {
        val text = clipEntry?.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text
        if (text != null && EmojiDraft.hasEmoji(text)) base.setClipEntry(ClipEntry(ClipData.newPlainText(null, EmojiDraft.encode(text.toString()))))
        else base.setClipEntry(clipEntry)
    }
}

/**
 * Champ de message où les emojis maison sont dessinés : jamais de « :code: » à l'écran. [value] contient
 * la forme du champ ([EmojiDraft]) ; [maxLength] borne la forme envoyée. Le défilement au-delà de
 * [maxLines] est géré ici, pour que les emojis défilent avec le texte.
 */
@Composable
fun EmojiTextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    textStyle: TextStyle,
    maxLength: Int,
    modifier: Modifier = Modifier,
    multiline: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    interactionSource: MutableInteractionSource? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    decorationBox: @Composable (@Composable () -> Unit) -> Unit = { it() },
) {
    rememberEmojiCatalog()
    val base = LocalClipboard.current
    val clipboard = remember(base) { EmojiClipboard(base) }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val en = emojiEnglish()
    val spoken = if (EmojiDraft.hasEmoji(value.text)) EmojiDraft.spoken(value.text, en) else null
    val maxHeight = if (maxLines == Int.MAX_VALUE) Dp.Unspecified else with(LocalDensity.current) { (textStyle.lineHeight.toPx() * maxLines).toDp() }
    CompositionLocalProvider(LocalClipboard provides clipboard) {
        BasicTextField(
            value = value,
            onValueChange = { onValueChange(EmojiDraft.clean(it, maxLength, multiline)) },
            singleLine = !multiline,
            textStyle = textStyle,
            cursorBrush = SolidColor(TColors.Lueur),
            visualTransformation = EmojiSlots,
            onTextLayout = { layout = it },
            interactionSource = interactionSource,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            modifier = modifier.then(if (spoken != null) Modifier.semantics { stateDescription = spoken } else Modifier),
            decorationBox = { inner ->
                decorationBox {
                    Box(if (maxLines == Int.MAX_VALUE) Modifier else Modifier.heightIn(max = maxHeight).verticalScroll(rememberScrollState())) {
                        Box(
                            Modifier.drawWithContent {
                                drawContent()
                                val l = layout ?: return@drawWithContent
                                if (l.layoutInput.text.length != value.text.length) return@drawWithContent
                                drawIntoCanvas { canvas ->
                                    value.text.forEachIndexed { i, c ->
                                        val e = EmojiDraft.emojiOf(c) ?: return@forEachIndexed
                                        val r = l.getBoundingBox(i)
                                        val side = minOf(r.width, r.height)
                                        if (side >= 1f) canvas.nativeCanvas.drawBitmap(EmojiRenderer.bitmap(e, side.toInt()), r.center.x - side / 2, r.center.y - side / 2, null)
                                    }
                                }
                            },
                        ) { inner() }
                    }
                }
            },
        )
    }
}

/** Même champ, pour un appelant qui garde le texte sous sa forme envoyée (jetons « :code: »). */
@Composable
fun EmojiTokenField(
    value: String,
    onValueChange: (String) -> Unit,
    textStyle: TextStyle,
    maxLength: Int,
    modifier: Modifier = Modifier,
    multiline: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    decorationBox: @Composable (@Composable () -> Unit) -> Unit = { it() },
) {
    rememberEmojiCatalog()
    var field by remember { mutableStateOf(TextFieldValue()) }
    val shown = if (EmojiDraft.encode(field.text) == value) field else EmojiDraft.decode(value).let { TextFieldValue(it, TextRange(it.length)) }
    EmojiTextField(
        shown, { field = it; onValueChange(EmojiDraft.encode(it.text)) }, textStyle, maxLength, modifier, multiline,
        interactionSource = interactionSource, keyboardOptions = keyboardOptions, keyboardActions = keyboardActions, decorationBox = decorationBox,
    )
}
