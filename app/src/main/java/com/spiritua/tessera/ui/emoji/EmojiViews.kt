package com.spiritua.tessera.ui.emoji

import android.content.Context
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.spiritua.tessera.R
import com.spiritua.tessera.ui.components.TIcon
import com.spiritua.tessera.ui.components.TIcons
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import com.spiritua.tessera.ui.theme.motionAllowed
import kotlinx.coroutines.launch

/** Catalogue prêt à l'emploi dans une composition (chargé une fois depuis les assets). */
@Composable
fun rememberEmojiCatalog(): Boolean {
    val context = LocalContext.current
    return remember { runCatching { EmojiCatalog.init(context) }.isSuccess }
}

/** Langue des noms d'emojis (fr par défaut). */
@Composable
fun emojiEnglish(): Boolean = stringResource(R.string.emoji_lang) == "en"

/**
 * Un emoji Luzelle. Animé (mêmes animations que la démo) seulement si [animated] et si les animations
 * sont permises (réglage « Supprimer les animations », mouvement réduit du système) ; sinon image fixe
 * mise en cache. Dans une grille paresseuse, seuls les emojis visibles sont composés, donc animés.
 */
@Composable
fun EmojiGlyph(emoji: LucioleEmoji, size: Dp = 40.dp, modifier: Modifier = Modifier, animated: Boolean = true) {
    val motion = animated && motionAllowed()
    val label = emoji.name(emojiEnglish())
    val clock = remember { mutableLongStateOf(0L) }
    if (motion) {
        LaunchedEffect(emoji.root) {
            val start = SystemClock.uptimeMillis()
            while (true) withFrameMillis { clock.longValue = SystemClock.uptimeMillis() - start }
        }
    }
    Canvas(modifier.size(size).semantics { contentDescription = label }) {
        val px = this.size.minDimension
        if (motion) {
            val t = clock.longValue // lu au dessin : redessine sans recomposer
            drawIntoCanvas { EmojiRenderer.draw(it.nativeCanvas, emoji, px, t) }
        } else {
            val b = EmojiRenderer.bitmap(emoji, px.toInt())
            drawImage(b.asImageBitmap(), topLeft = androidx.compose.ui.geometry.Offset.Zero)
        }
    }
}

/** Passage mis en valeur (mention). */
internal val AccentTexte = androidx.compose.ui.text.SpanStyle(color = TColors.Lueur, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)

/** Texte avec emojis en ligne (jetons « :code: » et anciens « :N: ») ; [accents] : passages de [text] mis en valeur. */
@Composable
fun EmojiText(text: String, style: TextStyle, modifier: Modifier = Modifier, emojiSize: Dp = 22.dp, accents: List<IntRange> = emptyList()) {
    val loaded = rememberEmojiCatalog()
    val segments = remember(text, loaded) { if (loaded) EmojiTokens.parse(text) else listOf(EmojiTokens.Segment.Text(text)) }
    if (accents.isEmpty() && segments.none { it is EmojiTokens.Segment.Emoji }) { Text(text, style = style, modifier = modifier); return }
    val inline = HashMap<String, InlineTextContent>()
    val annotated: AnnotatedString = buildAnnotatedString {
        var pos = 0 // position dans [text]
        segments.forEachIndexed { i, s ->
            when (s) {
                is EmojiTokens.Segment.Text -> {
                    val debut = length
                    append(s.text)
                    for (a in accents) {
                        val de = maxOf(a.first, pos) - pos
                        val a2 = minOf(a.last + 1, pos + s.text.length) - pos
                        if (de < a2) addStyle(AccentTexte, debut + de, debut + a2)
                    }
                    pos += s.text.length
                }
                is EmojiTokens.Segment.Emoji -> {
                    pos += s.raw.length
                    val id = "e$i"
                    appendInlineContent(id, s.raw)
                    inline[id] = InlineTextContent(Placeholder(1.4.em, 1.4.em, PlaceholderVerticalAlign.TextCenter)) { EmojiGlyph(s.emoji, emojiSize) }
                }
            }
        }
    }
    Text(annotated, style = style, modifier = modifier, inlineContent = inline)
}

// ---------------------------------------------------------------------- récents

/** Derniers emojis choisis (sur ce téléphone seulement), réactions rapides de la démo par défaut. */
object EmojiRecents {
    private const val FILE = "emoji_recents"
    private const val MAX = 32

    fun load(context: Context): List<LucioleEmoji> {
        val raw = runCatching { context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString("codes", null) }.getOrNull()
        val list = raw?.split(',')?.mapNotNull { EmojiCatalog.byCode(it) }.orEmpty()
        return list.ifEmpty { EmojiCatalog.quick }
    }

    fun add(context: Context, e: LucioleEmoji) {
        if (e.index < 0) return
        val cur = runCatching { context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString("codes", null) }.getOrNull()
            ?.split(',')?.filter { it.isNotEmpty() }.orEmpty()
        val next = (listOf(e.code) + cur.filter { it != e.code }).take(MAX)
        runCatching { context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString("codes", next.joinToString(",")).apply() }
    }
}

// ---------------------------------------------------------------------- sélecteur

private sealed class Cell {
    data class Header(val key: String, val title: String) : Cell()
    data class Item(val emoji: LucioleEmoji, val section: String) : Cell()
}

private const val RECENTS = "recents"

/**
 * Sélecteur complet « Nuit de Paris » : recherche (fr + en), onglets par catégorie (Récents d'abord),
 * grille paresseuse d'environ 1 000 emojis. Pendant un défilement, les emojis passent en image fixe
 * (cache) pour garder un défilement fluide ; à l'arrêt, seuls les emojis visibles s'animent.
 */
@Composable
fun EmojiPicker(
    onPick: (LucioleEmoji) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 300.dp,
    showSearch: Boolean = true,
    gridState: LazyGridState = rememberLazyGridState(),
) {
    if (!rememberEmojiCatalog()) return
    val context = LocalContext.current
    val en = emojiEnglish()
    var query by remember { mutableStateOf("") }
    var recents by remember { mutableStateOf(EmojiRecents.load(context)) }
    val scope = rememberCoroutineScope()
    val recentsTitle = stringResource(R.string.emoji_recents)
    val cells: List<Cell> = remember(query, recents, en) {
        if (query.isNotBlank()) EmojiCatalog.search(query).map { Cell.Item(it, "search") }
        else buildList {
            add(Cell.Header(RECENTS, recentsTitle))
            recents.forEach { add(Cell.Item(it, RECENTS)) }
            for (c in EmojiCatalog.categories) {
                add(Cell.Header(c.key, c.name(en)))
                EmojiCatalog.inCategory(c.key).forEach { add(Cell.Item(it, c.key)) }
            }
        }
    }
    val headerIndex = remember(cells) { cells.withIndex().filter { it.value is Cell.Header }.associate { (it.value as Cell.Header).key to it.index } }
    val currentSection by remember(cells) {
        derivedStateOf {
            val first = gridState.firstVisibleItemIndex
            when (val c = cells.getOrNull(first)) { is Cell.Header -> c.key; is Cell.Item -> c.section; null -> RECENTS }
        }
    }
    val scrolling by remember { derivedStateOf { gridState.isScrollInProgress } }
    val shape = RoundedCornerShape(26.dp)

    Column(
        modifier.fillMaxWidth().height(height).clip(shape).background(Color(0xE60A0F1C)).border(1.dp, TColors.FiletVerre, shape),
    ) {
        if (showSearch) {
            EmojiSearchField(query, { query = it }, Modifier.padding(start = 13.dp, end = 13.dp, top = 13.dp))
        }
        if (query.isBlank()) {
            val tabs = listOf(RECENTS to (recents.firstOrNull() ?: EmojiCatalog.quick.first())) +
                EmojiCatalog.categories.map { c -> c.key to EmojiCatalog.all.first { it.category == c.key } }
            LazyRow(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                contentPadding = PaddingValues(horizontal = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                itemsIndexed(tabs, key = { _, t -> t.first }) { _, (key, icon) ->
                    val selected = key == currentSection
                    val title = if (key == RECENTS) recentsTitle else EmojiCatalog.categories.first { it.key == key }.name(en)
                    Box(
                        Modifier.size(40.dp).clip(RoundedCornerShape(13.dp))
                            .background(if (selected) Color(0x26D0EC68) else Color.Transparent)
                            .border(1.dp, if (selected) TColors.Lueur.copy(alpha = 0.55f) else Color.Transparent, RoundedCornerShape(13.dp))
                            .semantics { contentDescription = title; this.selected = selected }
                            .clickable(role = Role.Tab) { headerIndex[key]?.let { scope.launch { gridState.scrollToItem(it) } } },
                        contentAlignment = Alignment.Center,
                    ) { EmojiGlyph(icon, 28.dp, animated = false) }
                }
            }
        }
        if (cells.isEmpty()) {
            Text(stringResource(R.string.emoji_aucun_resultat), style = TType.T13, modifier = Modifier.padding(21.dp))
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(48.dp),
            state = gridState,
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 13.dp),
        ) {
            items(
                count = cells.size,
                key = { i -> when (val c = cells[i]) { is Cell.Header -> "h:" + c.key; is Cell.Item -> c.section + ":" + c.emoji.code } },
                span = { i -> if (cells[i] is Cell.Header) GridItemSpan(maxLineSpan) else GridItemSpan(1) },
                contentType = { i -> if (cells[i] is Cell.Header) 0 else 1 },
            ) { i ->
                when (val c = cells[i]) {
                    is Cell.Header -> Text(
                        c.title.uppercase(), style = TType.T11.copy(color = TColors.Or2),
                        modifier = Modifier.padding(start = 6.dp, top = 10.dp, bottom = 4.dp),
                    )
                    is Cell.Item -> Box(
                        Modifier.size(48.dp).clip(RoundedCornerShape(13.dp)).clickable(role = Role.Button) {
                            EmojiRecents.add(context, c.emoji)
                            onPick(c.emoji)
                        },
                        contentAlignment = Alignment.Center,
                    ) { EmojiGlyph(c.emoji, 38.dp, animated = !scrolling) }
                }
            }
        }
    }
    // Les récents sont relus quand le sélecteur se rouvre (pas pendant l'usage : la grille ne saute pas).
    LaunchedEffect(Unit) { recents = EmojiRecents.load(context) }
}

@Composable
private fun EmojiSearchField(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(22.dp)
    val label = stringResource(R.string.emoji_chercher)
    BasicTextField(
        value = value,
        onValueChange = { onChange(it.take(40).replace('\n', ' ')) },
        singleLine = true,
        textStyle = TType.T16.copy(color = TColors.Texte),
        cursorBrush = SolidColor(TColors.Lueur),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        modifier = modifier.fillMaxWidth().semantics { contentDescription = label },
        decorationBox = { inner ->
            Row(
                Modifier.fillMaxWidth().height(44.dp).clip(shape).background(Color(0x99101728)).border(1.dp, TColors.FiletChamp, shape).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TIcon(TIcons.Search, tint = TColors.Texte3, size = 17.dp, stroke = 1.7f)
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Text(label, style = TType.T16.copy(color = TColors.Placeholder), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    inner()
                }
            }
        },
    )
}
