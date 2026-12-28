@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.spiritua.tessera.ui.screens

import androidx.compose.ui.text.input.TextFieldValue
import com.spiritua.tessera.ui.emoji.EmojiDraft
import com.spiritua.tessera.ui.emoji.EmojiOnlyView
import com.spiritua.tessera.ui.emoji.rememberEmojiCatalog
import com.spiritua.tessera.ui.emoji.EmojiTextField
import com.spiritua.tessera.ui.emoji.LucioleEmoji
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.isImeVisible
import com.spiritua.tessera.ui.components.navBarBottom
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.spiritua.tessera.R
import com.spiritua.tessera.data.ChatMessage
import com.spiritua.tessera.data.Forme
import com.spiritua.tessera.data.Kind
import com.spiritua.tessera.data.Retract
import com.spiritua.tessera.domain.ReadMode
import com.spiritua.tessera.domain.RetractionRule
import com.spiritua.tessera.media.MediaPrep
import com.spiritua.tessera.messaging.ContenuTexte
import com.spiritua.tessera.puzzle.NoiseFactory
import com.spiritua.tessera.security.InputRules
import com.spiritua.tessera.ui.components.Avatar
import com.spiritua.tessera.ui.components.DangerButton
import com.spiritua.tessera.ui.components.GlassCard
import com.spiritua.tessera.ui.components.LinkButton
import com.spiritua.tessera.ui.components.LuciolePoint
import com.spiritua.tessera.ui.components.RoundIconButton
import com.spiritua.tessera.ui.components.Sceau
import com.spiritua.tessera.ui.components.Separateur
import com.spiritua.tessera.ui.components.TIcon
import com.spiritua.tessera.ui.components.TIcons
import com.spiritua.tessera.ui.components.TriTexte
import com.spiritua.tessera.ui.components.parseSvgPath
import com.spiritua.tessera.ui.theme.InterFamily
import com.spiritua.tessera.ui.theme.SerifFamily
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import com.spiritua.tessera.ui.theme.motionAllowed
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ceil

// =====================================================================================================
// « Nuit de Paris » B1 : liste des conversations (planche 06), conversation (07) et retrait d'un message (08).
// Vues sans état (captures JVM) ; la logique reste dans ConversationScreen et HomeScreen.
// =====================================================================================================

internal fun b1hhmm(t: Long): String = SimpleDateFormat("HH:mm", Locale.FRANCE).format(Date(t))

internal val MetaStyle = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 14.sp, color = TColors.Texte3)
internal val BulleTexte = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 23.sp)

/** Icônes propres à ces écrans (traits de la planche). */
internal object B1Icons {
    const val Reply = "M10 7 4 12l6 5M4 12h10a6 6 0 0 1 6 6"
    const val Mic = "M12 3a3 3 0 0 1 3 3v5a3 3 0 0 1-6 0V6a3 3 0 0 1 3-3zM6 11a6 6 0 0 0 12 0M12 17v3"
    const val Phone = "M6.5 3.8 9 4.4l1.2 3.9-1.8 1.6a12 12 0 0 0 5.7 5.7l1.6-1.8 3.9 1.2.6 2.5c-.3 1.4-1.6 2.5-3 2.5C10.3 20 4 13.7 4 6.8c0-1.4 1.1-2.7 2.5-3z"
    const val Video = "M6 6.5h6.5a3 3 0 0 1 3 3v5a3 3 0 0 1-3 3H6a3 3 0 0 1-3-3v-5a3 3 0 0 1 3-3zM15.5 10.5l5-3v9l-5-3"
    const val Search = "M11 4.5a6.5 6.5 0 1 0 0 13a6.5 6.5 0 1 0 0-13zM16 16l4 4"
}

/** Pièce de puzzle de la planche (tuile de 14) : le motif des contenus scellés. */
private val PIECE by lazy { parseSvgPath("M0 0h5a2 2 0 1 1 4 0h5v5a2 2 0 1 0 0 4v5H9a2 2 0 1 0-4 0H0V9a2 2 0 1 1 0-4Z") }

/** Fond d'un fichier encore scellé. */
internal fun Modifier.fichierScelle(cipher: ByteArray, moi: Boolean): Modifier = puzzleSeal(cipher, if (moi) BrouilleMoi else BrouilleLui, 0.4f)

/** Fond « brouillé en puzzle » : pièces de 14 dp dont l'éclat vient du CHIFFRÉ (jamais du clair). */
private fun Modifier.puzzleSeal(cipher: ByteArray, base: Brush, baseAlpha: Float = 0.5f): Modifier = drawBehind {
    drawRect(base, alpha = baseAlpha)
    val cell = 14.dp.toPx()
    val k = cell / 14f
    val cols = ceil(size.width / cell).toInt()
    val rows = ceil(size.height / cell).toInt()
    val stroke = Stroke(0.7f)
    var i = 0
    for (r in 0 until rows) for (c in 0 until cols) {
        val b = if (cipher.isEmpty()) 128 else cipher[(i * 7 + 3) % cipher.size].toInt() and 0xFF
        i++
        translate(c * cell, r * cell) {
            if (b > 170) drawRect(TColors.Ivoire.copy(alpha = 0.035f * (b - 170) / 85f), size = androidx.compose.ui.geometry.Size(cell, cell))
            scale(k, pivot = Offset.Zero) { drawPath(PIECE, TColors.Ivoire.copy(alpha = 0.15f + 0.12f * b / 255f), style = stroke) }
        }
    }
}

private val BrouilleLui = Brush.horizontalGradient(listOf(Color(0xFF2A3550), Color(0xFF3B3A4E), Color(0xFF273248)))
private val BrouilleMoi = Brush.horizontalGradient(listOf(Color(0xFF4A4436), Color(0xFF5A4E3A), Color(0xFF3E3A33)))
private val BrouillePhoto = Brush.linearGradient(0f to Color(0xFF3B4560), 0.6f to Color(0xFF6A5A4A), 1f to Color(0xFF2B3248))

// ------------------------------------------------------------------------------------------------- Modèles d'affichage

/** Message tel qu'affiché (aucun clair : seul le chiffré sert aux motifs). */
class MessageUi(
    val id: String,
    val fromMe: Boolean,
    val kind: Kind,
    val mode: ReadMode,
    val sentAt: Long,
    val opened: Boolean = false,
    val openedByPeer: Boolean = false,
    val retracted: Boolean = false,
    val retractState: Int = Retract.NONE,
    val cipher: ByteArray = ByteArray(0),
    val size: Long = 0L,
    val canOpen: Boolean = false,
    /** Message fait uniquement d'emojis : dessinés directement (null : message scellé ordinaire). */
    val emojis: List<LucioleEmoji>? = null,
    /** Texte ouvert sur place (déchiffré en mémoire, le temps de la lecture), sinon null. */
    val clair: String? = null,
    /** Secondes avant le rebrouillage, quand le texte est ouvert. */
    val secondes: Int = 0,
    /** Fige « le tri » à cet instant (captures et tutoriels). */
    val etapeTri: Float? = null,
    /** Mode simple : photo affichée dans la bulle. */
    val photo: PhotoClaire? = null,
    /** Mode simple : actions du message (partager, signaler) dépliées. */
    val actions: Boolean = false,
    /** Message auquel celui-ci répond. */
    val citation: Citation? = null,
    val maReaction: String? = null,
    val saReaction: String? = null,
    /** Nombre de modifications ; > 0 : mention « modifié ». */
    val revision: Int = 0,
    val modifieApresLecture: Boolean = false,
    /** Encore modifiable par moi maintenant. */
    val modifiable: Boolean = false,
    /** Autocollant, montré directement et sans bulle. */
    val autocollant: ContenuTexte.Autocollant? = null,
    val position: Boolean = false,
    /** Transfert vérifié : mention de l'accord de l'auteur. */
    val partage: String? = null,
) {
    /** Lisible sans compte à rebours (mode simple). */
    val permanent: Boolean get() = photo != null || (clair != null && secondes < 0)
}

/** [emojis] : emojis à montrer directement (déjà filtrés par EmojiOnly.visible), ou null. */
fun ChatMessage.toUi(emojis: List<LucioleEmoji>? = null, ouvert: TexteOuvert? = null, photo: PhotoClaire? = null, actions: Boolean = false, citation: Citation? = null, autocollant: ContenuTexte.Autocollant? = null, modifiable: Boolean = false): MessageUi = MessageUi(
    id, fromMe, kind, mode, sentAt, opened, openedByPeer, retracted, retractState,
    cipher = ouvert?.cipher ?: media?.ciphertext ?: ByteArray(0), size = size,
    // Mes propres textes se relisent aussi sur place (jamais un Éclair : une seule vue, pour le destinataire).
    canOpen = emojis == null && autocollant == null && !retracted && media != null &&
        (if (fromMe) kind == Kind.TEXT && forme != Forme.POSITION && !mode.singleView else !(opened && mode.singleView)),
    emojis = emojis, clair = ouvert?.clair, secondes = ouvert?.secondes ?: 0,
    photo = photo, actions = actions, citation = citation, maReaction = maReaction, saReaction = saReaction,
    revision = revision, modifieApresLecture = modifieApresLecture, modifiable = modifiable, autocollant = autocollant, position = kind == Kind.TEXT && forme == Forme.POSITION, partage = partage,
)

/**
 * Texte en cours de lecture dans la conversation. [clair] null : il se remélange. [secondes] < 0 : mode simple, sans fin.
 * [revision] : version montrée ; l'écran relit le message si elle est dépassée.
 */
class TexteOuvert(val cipher: ByteArray, val clair: String?, val secondes: Int, val revision: Int = 0)

/** Ce que montre l'aperçu d'une conversation. */
enum class PreviewKind { Scelle, Vocal, Retire, Simple }

class ConvRowUi(
    val id: String,
    val name: String,
    val color: Color,
    val preview: String,
    val kind: PreviewKind,
    val time: String,
    val unread: Boolean,
    val muted: Boolean = false,
    val alert: Boolean = false,
    /** Anneau en cours avec ce contact ; null : rien à droite de la ligne. */
    val anneau: com.spiritua.tessera.fleurs.AnneauVu? = null,
)

class ProcheUi(val id: String, val name: String, val color: Color, val unread: Boolean)

class SwarmUi(val name: String, val count: Int)

/** Recherche insensible à la casse et aux accents. */
fun matchesQuery(name: String, query: String): Boolean {
    if (query.isBlank()) return true
    fun norm(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase(Locale.ROOT)
    return norm(name).contains(norm(query.trim()))
}

// ------------------------------------------------------------------------------------------------- Liste (planche 06)

@Composable
fun ConversationListView(
    greeting: String,
    dateLine: String,
    meInitial: String,
    query: String,
    onQuery: (String) -> Unit,
    proches: List<ProcheUi>,
    showAdd: Boolean,
    onAdd: () -> Unit,
    onProche: (String) -> Unit,
    rows: List<ConvRowUi>,
    onRow: (String) -> Unit,
    onProfile: () -> Unit,
    endLine: String,
    swarm: SwarmUi?,
    modifier: Modifier = Modifier,
    top: (@Composable ColumnScope.() -> Unit)? = null,
    onFenetre: ((String, Offset) -> Unit)? = null,
    onAnneau: (String, androidx.compose.ui.geometry.Rect?) -> Unit = { _, _ -> },
    empty: (@Composable ColumnScope.() -> Unit)? = null,
    bottom: (@Composable ColumnScope.() -> Unit)? = null,
) {
    Column(Modifier.fillMaxSize().then(modifier).statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 13.dp).padding(bottom = 21.dp).navBarBottom()) {
        // En-tête : salutation, date et Lune, profil (à gauche de la Lune du ciel)
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 21.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(greeting, style = TType.T33, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(3.dp))
                Text(dateLine, style = TType.T13)
            }
            val profil = stringResource(R.string.b1_profil)
            Box(Modifier.padding(end = 55.dp).clickable(role = Role.Button, onClick = onProfile).semantics { contentDescription = profil }) {
                Avatar(meInitial, Color(0xFF5B4E80), size = 48.dp)
            }
        }
        top?.let { t -> Column(Modifier.padding(horizontal = 8.dp)) { t(this) } }
        SearchField(query, onQuery, Modifier.padding(start = 8.dp, end = 8.dp, top = 21.dp))
        // Proches
        if (proches.isNotEmpty() || showAdd) {
            Row(Modifier.fillMaxWidth().padding(start = 13.dp, end = 13.dp, top = 21.dp, bottom = 13.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                proches.take(if (showAdd) 4 else 5).forEach { p -> ProcheItem(p.name, onClick = { onProche(p.id) }) { ProcheAvatar(p) } }
                if (showAdd) ProcheItem(stringResource(R.string.b1_ajouter), onClick = onAdd) { AddCircle() }
            }
        }
        if (rows.isEmpty()) {
            empty?.invoke(this)
        } else {
            GlassCard(Modifier.fillMaxWidth(), padding = 0.dp) {
                Column(Modifier.padding(vertical = 5.dp)) {
                    rows.forEachIndexed { i, r ->
                        if (i > 0) Separateur()
                        val anneau = r.anneau
                        if (anneau == null) ConvRow(r, onFenetre) { onRow(r.id) }
                        else Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) { ConvRow(r, onFenetre) { onRow(r.id) } }
                            AnneauDeLigne(anneau) { onAnneau(r.id, it) }
                        }
                    }
                }
            }
        }
        bottom?.invoke(this)
        // Posé sur un verre : jamais de texte à même les façades.
        Text(
            endLine, style = TType.T13.copy(color = TColors.Texte2), textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 13.dp).clip(RoundedCornerShape(21.dp)).background(Color(0xC70B1120)).padding(horizontal = 13.dp, vertical = 8.dp),
        )
        if (swarm != null && swarm.count > 0) SwarmCard(swarm, Modifier.padding(start = 8.dp, end = 8.dp, top = 21.dp))
    }
}

@Composable
private fun SearchField(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(24.dp)
    val label = stringResource(R.string.b1_chercher)
    BasicTextField(
        value = value,
        onValueChange = { onChange(InputRules.cleanTyping(it, 64, multiline = false)) },
        singleLine = true,
        textStyle = TType.T16.copy(color = TColors.Texte),
        cursorBrush = SolidColor(TColors.Lueur),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
        modifier = modifier.fillMaxWidth().semantics { contentDescription = label },
        decorationBox = { inner ->
            Row(
                Modifier.fillMaxWidth().height(48.dp).clip(shape).background(Color(0x99101728)).border(1.dp, TColors.FiletChamp, shape).padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(13.dp),
            ) {
                TIcon(B1Icons.Search, tint = TColors.Texte3, size = 18.dp, stroke = 1.7f)
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Text(label, style = TType.T16.copy(color = TColors.Placeholder), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    inner()
                }
            }
        },
    )
}

@Composable
private fun ProcheItem(label: String, onClick: () -> Unit, avatar: @Composable () -> Unit) {
    Column(
        Modifier.width(55.dp).clickable(role = Role.Button, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        avatar()
        Text(label, style = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 14.sp, color = TColors.Texte2), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ProcheAvatar(p: ProcheUi) {
    Box(Modifier.size(55.dp)) {
        Avatar(p.name, p.color, size = 55.dp, allumee = p.unread)
        if (p.unread) LuciolePoint(Modifier.align(Alignment.BottomEnd).offset(x = (-1).dp, y = (-1).dp), size = 7.dp)
    }
}

@Composable
private fun AddCircle() {
    Box(
        Modifier.size(55.dp).drawBehind {
            drawCircle(TColors.Lueur.copy(alpha = 0.45f), size.minDimension / 2 - 0.5.dp.toPx(), style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()))))
        },
        contentAlignment = Alignment.Center,
    ) { TIcon(TIcons.Plus, tint = TColors.Lueur, size = 20.dp, stroke = 1.6f) }
}

@Composable
private fun ConvRow(r: ConvRowUi, onFenetre: ((String, Offset) -> Unit)? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 68.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 13.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(13.dp),
    ) {
        Box(Modifier.then(if (onFenetre != null) Modifier.onGloballyPositioned { onFenetre(r.id, it.boundsInRoot().center) } else Modifier)) {
            Avatar(r.name, r.color, size = 48.dp, allumee = r.unread)
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(r.name, style = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 19.sp, color = TColors.Texte), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (r.alert) { Spacer(Modifier.width(6.dp)); TIcon(TIcons.Alert, tint = TColors.Or, size = 14.dp) }
                if (r.muted) { Spacer(Modifier.width(6.dp)); TIcon(TIcons.BellOff, tint = TColors.Texte3, size = 13.dp) }
            }
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                val base = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 18.sp, color = TColors.Texte3)
                when (r.kind) {
                    PreviewKind.Scelle -> TIcon(TIcons.Lock2, tint = TColors.Or, size = 13.dp, stroke = 1.8f)
                    PreviewKind.Vocal -> TIcon(B1Icons.Mic, tint = TColors.Texte3, size = 14.dp, stroke = 1.8f)
                    else -> Unit
                }
                Text(
                    r.preview,
                    style = when (r.kind) {
                        PreviewKind.Scelle -> base.copy(color = TColors.LueurClaire)
                        PreviewKind.Retire -> base.copy(fontStyle = FontStyle.Italic)
                        else -> base
                    },
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (r.unread) {
            val nonLu = stringResource(R.string.b1_non_lu)
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(r.time, style = MetaStyle)
                // Un non-lu est une lueur, jamais un chiffre.
                Box(Modifier.size(13.dp).semantics { contentDescription = nonLu }, contentAlignment = Alignment.Center) { LuciolePoint(size = 6.dp, breathe = true) }
            }
        } else {
            Text(r.time, style = MetaStyle, modifier = Modifier.align(Alignment.Top).padding(top = 13.dp))
        }
    }
}

/** Petit Anneau tout à droite d'un contact : le toucher l'agrandit au milieu de l'écran (ui/fleurs). */
@Composable
private fun AnneauDeLigne(a: com.spiritua.tessera.fleurs.AnneauVu, onOuvrir: (androidx.compose.ui.geometry.Rect?) -> Unit) {
    var place by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    val dire = pluralStringResource(R.plurals.fl_anneau_avec, a.petales.size, a.numero, a.nom, a.petales.size)
    Box(
        Modifier.width(58.dp).heightIn(min = 68.dp).clickable(role = Role.Button) { onOuvrir(place) }
            .semantics(mergeDescendants = true) { contentDescription = dire }.padding(end = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        com.spiritua.tessera.ui.fleurs.PetitAnneau(a.numero, a.petales.map { it.deMoi }, Modifier.onGloballyPositioned { place = it.boundsInRoot() })
    }
}

/** « Une luciole de plus avec Léa » : l'essaim d'un proche (il grandit, il ne s'éteint jamais, ne se compare pas). */
@Composable
private fun SwarmCard(s: SwarmUi, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(21.dp)
    Row(
        modifier.fillMaxWidth().clip(shape).background(Color(0xD10B1120))
            .background(Brush.radialGradient(listOf(TColors.Or.copy(alpha = 0.10f), TColors.Or.copy(alpha = 0f)), center = Offset(0f, 110f), radius = 520f))
            .border(1.dp, TColors.Or.copy(alpha = 0.18f), shape)
            .padding(horizontal = 13.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(13.dp),
    ) {
        SwarmGlyph(s.count, Modifier.width(68.dp).height(46.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.b1_essaim_titre, s.name), style = TextStyle(fontFamily = SerifFamily, fontWeight = FontWeight.Medium, fontSize = 18.sp, lineHeight = 22.sp, color = TColors.Ivoire))
            Text(pluralStringResource(R.plurals.b1_essaim_compte, s.count, s.count), style = TType.T13.copy(color = TColors.Texte2))
        }
    }
}

private val SWARM_PATH by lazy { parseSvgPath("M6 32C14 28 15 20 22 19s10 8 17 6 6-13 13-14 9 6 11 8") }
private val SWARM_DOTS = arrayOf(floatArrayOf(6f, 32f, 5f, 1.4f), floatArrayOf(22f, 19f, 6f, 1.6f), floatArrayOf(39f, 25f, 5f, 1.3f), floatArrayOf(52f, 11f, 6f, 1.6f), floatArrayOf(62f, 20f, 9f, 2.4f))

@Composable
private fun SwarmGlyph(count: Int, modifier: Modifier) {
    Canvas(modifier) {
        val k = size.width / 68f
        scale(k, pivot = Offset.Zero) {
            drawPath(SWARM_PATH, TColors.Lueur.copy(alpha = 0.25f), style = Stroke(0.8f, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(1.5f, 3f))))
            val n = count.coerceIn(1, SWARM_DOTS.size)
            // La plus récente (la plus grosse) est toujours dessinée en dernier, au bout du chemin.
            val dots = SWARM_DOTS.copyOfRange(0, n - 1) + SWARM_DOTS.last()
            for (d in dots) {
                val c = Offset(d[0], d[1])
                drawCircle(Brush.radialGradient(listOf(TColors.Halo.copy(alpha = 0.55f), TColors.HaloVert.copy(alpha = 0f)), c, d[2]), d[2], c)
                drawCircle(TColors.Coeur, d[3], c)
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------- Conversation (planche 07)

@Composable
fun ConversationHeader(
    title: String,
    color: Color,
    sealed: Boolean,
    alert: String?,
    hint: String?,
    onBack: () -> Unit,
    onContact: () -> Unit,
    onCall: (Boolean) -> Unit,
    onChallenge: (() -> Unit)?,
    /** Le proche m'écrit (réglage réciproque) ; [phaseEcrit] fige les points dans les captures. */
    ecrit: Boolean = false,
    phaseEcrit: Float? = null,
) {
    Row(
        Modifier.fillMaxWidth()
            .background(Brush.verticalGradient(0f to Color(0xF2080C18), 0.7f to Color(0xB3080C18), 1f to Color(0x00080C18)))
            .statusBarsPadding().padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RoundIconButton(TIcons.Back, stringResource(R.string.retour), onClick = onBack)
        val fiche = stringResource(R.string.b1_fiche)
        Row(
            Modifier.weight(1f).clip(RoundedCornerShape(21.dp)).clickable(role = Role.Button, onClick = onContact).semantics { contentDescription = fiche },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Avatar(title.removePrefix("@"), color, size = 42.dp)
            Column(Modifier.weight(1f)) {
                Text(title, style = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 19.sp, color = TColors.Texte), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(3.dp))
                if (alert != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        TIcon(TIcons.Alert, tint = TColors.Or, size = 13.dp, stroke = 1.8f)
                        Text(alert, style = MetaStyle.copy(color = TColors.Or), maxLines = 1)
                    }
                } else if (ecrit) {
                    PoliceBornee(1.35f) { EcritIndicateur(title, phase = phaseEcrit) }
                } else if (sealed) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        // Trois boutons à droite ou grande police : le sceau court, jamais un texte coupé.
                        val court = onChallenge != null || LocalDensity.current.fontScale > 1.15f
                        PoliceBornee(1f) { Sceau(stringResource(if (court) R.string.b1_scelle_court else R.string.b1_scelle_bout)) }
                        if (hint != null) Text(hint, style = MetaStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        RoundIconButton(B1Icons.Phone, stringResource(R.string.b1_appel_audio), tint = TColors.Or2, iconSize = 22.dp) { onCall(false) }
        RoundIconButton(B1Icons.Video, stringResource(R.string.b1_appel_video), tint = TColors.Or2, iconSize = 22.dp) { onCall(true) }
        if (onChallenge != null) RoundIconButton(TIcons.Piece, stringResource(R.string.b1_defi), tint = TColors.Or2, iconSize = 21.dp, onClick = onChallenge)
    }
}

/** Ligne du jour : « Ce soir · tout s'efface demain à 22:41 » (heure du dernier effacement). */
@Composable
fun dayLine(messages: List<MessageUi>, now: Long): String = dayLine(messages.maxOfOrNull { it.sentAt }, now)

/** [last] : heure du dernier message, null s'il n'y en a aucun. */
@Composable
fun dayLine(last: Long?, now: Long): String {
    val cal = java.util.Calendar.getInstance().apply { timeInMillis = now }
    val label = if (cal.get(java.util.Calendar.HOUR_OF_DAY) >= 18) stringResource(R.string.b1_ce_soir) else stringResource(R.string.today)
    if (last == null) return stringResource(R.string.b1_efface_24h)
    val end = last + com.spiritua.tessera.domain.Expiry.LIFETIME_MS
    val endCal = java.util.Calendar.getInstance().apply { timeInMillis = end }
    val tomorrow = endCal.get(java.util.Calendar.DAY_OF_YEAR) != cal.get(java.util.Calendar.DAY_OF_YEAR)
    return stringResource(if (tomorrow) R.string.b1_efface_demain else R.string.b1_efface_aujourdhui, label, b1hhmm(end))
}

/**
 * Où se place la liste, sans jamais déranger la lecture :
 *  - première ouverture, ou message que j'envoie : tout en bas ;
 *  - nouveau message reçu, clavier, photo qui s'agrandit : reste en bas SEULEMENT si on y était déjà ;
 *  - remonté dans les anciens messages, ou retour d'une photo : la position ne bouge pas.
 */
@Composable
internal fun SuivreLeBas(nombre: Int, dernierDeMoi: Boolean, listState: LazyListState) {
    var enBas by rememberSaveable { mutableStateOf(true) }
    var vus by rememberSaveable { mutableIntStateOf(-1) }
    val dernier by rememberUpdatedState(nombre)
    val motion = motionAllowed()
    val clavier = LocalSoftwareKeyboardController.current
    val parDoigt = remember { booleanArrayOf(false) }
    // Seul un défilement change l'intention : on est « en bas » ou on lit plus haut.
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress to listState.canScrollForward }.collect { (defile, reste) ->
            // Les défilements lancés par l'appli elle-même ne comptent pas comme une envie de lire plus haut.
            if (!reste) enBas = true else if (defile && parDoigt[0]) enBas = false
            if (!defile) parDoigt[0] = false
        }
    }
    // Le doigt qui fait défiler range le clavier.
    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect { if (it is DragInteraction.Start) { parDoigt[0] = true; clavier?.hide() } }
    }
    LaunchedEffect(nombre) {
        val avant = vus
        vus = nombre
        if (nombre == 0) return@LaunchedEffect
        if (avant < 0) { listState.scrollToItem(nombre); return@LaunchedEffect }
        if (nombre > avant && (enBas || dernierDeMoi)) {
            enBas = true
            if (motion) listState.animateScrollToItem(nombre) else listState.scrollToItem(nombre)
        }
    }
    // Contenu ou clavier qui change la hauteur : recoller au bas, si on y était et qu'aucun doigt ne défile.
    LaunchedEffect(listState) {
        snapshotFlow { listState.canScrollForward && !listState.isScrollInProgress && enBas }.collect { recoller ->
            if (recoller && vus >= 0) listState.scrollToItem(dernier)
        }
    }
}

@Composable
fun ConversationView(
    header: @Composable () -> Unit,
    banner: (@Composable ColumnScope.() -> Unit)?,
    dayLine: String,
    messages: List<MessageUi>,
    now: Long,
    readVisible: Boolean,
    sealingId: String?,
    listState: LazyListState,
    onOpen: (String) -> Unit,
    onSentTap: (String) -> Unit,
    onBubbleBounds: (String, Rect) -> Unit,
    blurred: Boolean,
    hiddenId: String? = null,
    onShareText: ((String) -> Unit)? = null,
    onReportText: ((String) -> Unit)? = null,
    onRepondre: ((String) -> Unit)? = null,
    onVoirCite: ((String) -> Unit)? = null,
    /** Réagir : (message, code d'emoji ou null pour retirer) ; [onPlusReactions] ouvre tous les emojis. */
    onReagir: ((String, String?) -> Unit)? = null,
    onPlusReactions: ((String) -> Unit)? = null,
    onModifier: ((String) -> Unit)? = null,
    bottom: @Composable ColumnScope.() -> Unit,
) {
    SuivreLeBas(messages.size, messages.lastOrNull()?.fromMe == true, listState)
    var menu by remember { mutableStateOf<String?>(null) }
    androidx.activity.compose.BackHandler(menu != null) { menu = null }
    Column(Modifier.fillMaxSize().then(if (blurred) Modifier.blur(2.dp) else Modifier)) {
        header()
        banner?.let { b -> Column(Modifier.padding(horizontal = 13.dp)) { b(this) } }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            state = listState,
            contentPadding = PaddingValues(start = 13.dp, end = 13.dp, top = 8.dp, bottom = 13.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "jour") {
                Text(
                    dayLine,
                    style = TType.T11.copy(letterSpacing = 0.06.em, fontWeight = FontWeight.Medium),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 5.dp),
                )
            }
            items(messages, key = { it.id }) { m ->
                // La bulle choisie pour un retrait est montrée au-dessus du voile (RetractOverlay) : ici, sa place reste vide.
                Box(Modifier.graphicsLayer { alpha = if (m.id == hiddenId) 0f else 1f }) {
                    GlisserPourRepondre(onRepondre != null && !m.retracted, { onRepondre?.invoke(m.id) }) {
                    val basculer: (() -> Unit)? = if (onReagir != null && !m.retracted) ({ menu = if (menu == m.id) null else m.id }) else null
                    CompositionLocalProvider(LocalAppuiLong provides basculer) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (m.fromMe) Alignment.End else Alignment.Start) {
                    if (menu == m.id && onReagir != null) {
                        BarreReactions(
                            m.maReaction, { code -> menu = null; onReagir(m.id, code) }, { menu = null; onPlusReactions?.invoke(m.id) },
                            onRepondre?.let { f -> { menu = null; f(m.id) } },
                            onModifier?.takeIf { m.modifiable }?.let { f -> { menu = null; f(m.id) } },
                        )
                        Spacer(Modifier.height(5.dp))
                    }
                    MessageItem(m, now, readVisible, onVoirCite = onVoirCite, onRepondre = onRepondre?.let { f -> { f(m.id) } }, sealing = m.id == sealingId, onOpen = { onOpen(m.id) }, onSentTap = { onSentTap(m.id) }, onBounds = { onBubbleBounds(m.id, it) }, onShare = onShareText?.let { f -> { f(m.id) } }, onReport = onReportText?.let { f -> { f(m.id) } })
                    }
                    }
                    }
                }
            }
        }
        bottom()
    }
}

private fun bulleShape(moi: Boolean) =
    if (moi) RoundedCornerShape(topStart = 21.dp, topEnd = 21.dp, bottomEnd = 8.dp, bottomStart = 21.dp)
    else RoundedCornerShape(topStart = 21.dp, topEnd = 21.dp, bottomEnd = 21.dp, bottomStart = 8.dp)

/**
 * Bulle de verre fumé (reçue) ou ivoire doré (envoyée). [seal] 0..1 : la bulle se scelle d'or (filet or, halo de lueur).
 */
@Composable
fun Bulle(
    moi: Boolean,
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 13.dp),
    seal: Float = 0f,
    onClick: (() -> Unit)? = null,
    clickLabel: String? = null,
    /** Verre plus couvrant de mes bulles : textes fins et sondages lisibles devant les façades. */
    dense: Boolean = false,
    /** Ce que TalkBack annonce pour l'appui long (« Réagir » par défaut). */
    longLabel: String? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = bulleShape(moi)
    val long = LocalAppuiLong.current
    val edge = when {
        seal > 0f -> androidx.compose.ui.graphics.lerp(Color(0x38E8C77E), TColors.Or.copy(alpha = 0.85f), seal)
        moi -> Color(0x38E8C77E)
        else -> Color(0x17D6E0F0)
    }
    Box(
        modifier
            .then(if (seal > 0f) Modifier.shadow((21 * seal).dp, shape, clip = false, ambientColor = TColors.Lueur.copy(alpha = 0.5f), spotColor = TColors.Lueur.copy(alpha = 0.5f)) else Modifier)
            .clip(shape)
            .background(if (moi) (if (dense) Color(0xD12C2417) else Color(0x40282828)) else Color(0xCC161E32))
            .background(
                if (moi) Brush.linearGradient(listOf(Color(0x29F6EEC8), Color(0x12E8C77E)), start = Offset(0f, 0f), end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY))
                else Brush.linearGradient(listOf(Color(0x0FFFFFFF), Color(0x04FFFFFF)), start = Offset(0f, 0f), end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)),
            )
            .border(BorderStroke(1.dp, edge), shape)
            .then(
                if (onClick != null || long != null) Modifier.combinedClickable(
                    role = Role.Button, onClickLabel = clickLabel.takeIf { onClick != null },
                    onLongClickLabel = if (long != null) longLabel ?: com.spiritua.tessera.i18n.Tr.s(R.string.rea_reagir) else null, onLongClick = long, onClick = onClick ?: {},
                ) else Modifier,
            )
            .padding(padding),
        content = content,
    )
}

/** Largeur du texte d'une bulle (scellé ou ouvert : la même, pour que les lettres se trient sur place). */
private val LargeurTexte = 252.dp

/** Texte : lettres mélangées venues du chiffré, puis « le tri » quand le message est ouvert. */
@Composable
private fun SealedText(m: MessageUi) {
    TriTexte(m.cipher, m.clair, Modifier.width(LargeurTexte), BulleTexte, m.etapeTri)
}

@Composable
private fun SealedPhoto(m: MessageUi, label: String) {
    Box(Modifier.width(180.dp).height(120.dp).clip(RoundedCornerShape(16.dp)).background(BrouillePhoto).puzzleSeal(m.cipher, BrouillePhoto, 0f)) {
        Sceau(label, Modifier.align(Alignment.BottomStart).padding(8.dp))
    }
}

@Composable
internal fun VoiceBars(cipher: ByteArray, modifier: Modifier = Modifier.width(130.dp), lu: Float = 0f) {
    // Barres du bruit dérivé du chiffré, étirées sur toute la hauteur (le vocal reste brouillé jusqu'à l'écoute).
    val bars = remember(cipher) {
        val b = NoiseFactory.waveBars(cipher, 21)
        val lo = b.minOrNull() ?: 0f
        val hi = b.maxOrNull() ?: 1f
        FloatArray(b.size) { i -> if (hi - lo < 1e-3f) 0.4f else 0.1f + 0.9f * ((b[i] - lo) / (hi - lo)).let { it * it } }
    }
    Canvas(modifier.height(28.dp)) {
        val step = size.width / 21f
        for (i in 0 until 21) {
            val v = if (cipher.isEmpty()) 0.4f else bars[i]
            val h = (2.dp.toPx() + v * (size.height - 4.dp.toPx())).coerceAtMost(size.height)
            val x = step * i + step / 2
            drawLine(if (i / 21f < lu) TColors.Lueur else TColors.Texte3, Offset(x, (size.height - h) / 2), Offset(x, (size.height + h) / 2), 2.2.dp.toPx(), cap = StrokeCap.Round)
        }
    }
}

/** Durée d'un vocal PCM 16 bits à 16 kHz, si la taille est connue. */
internal fun voiceSeconds(size: Long): Int? = if (size > 0) (size / 32_000L).toInt().coerceAtLeast(1) else null

@Composable
private fun MessageItem(m: MessageUi, now: Long, readVisible: Boolean, sealing: Boolean, onOpen: () -> Unit, onSentTap: () -> Unit, onBounds: (Rect) -> Unit, onShare: (() -> Unit)? = null, onReport: (() -> Unit)? = null, onVoirCite: ((String) -> Unit)? = null, onRepondre: (() -> Unit)? = null) {
    val motion = motionAllowed()
    val seal = remember(m.id) { Animatable(0f) }
    LaunchedEffect(sealing) {
        if (sealing) {
            if (motion) {
                seal.snapTo(0f)
                seal.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.55f, stiffness = 420f))
            } else seal.snapTo(1f)
        } else if (motion) seal.animateTo(0f, tween(600)) else seal.snapTo(0f)
    }
    val verdict = if (m.fromMe) RetractionRule.senderCheck(m.sentAt, now, senderHidesReadStatus = !readVisible) else null
    val retractable = m.fromMe && !m.retracted && !m.openedByPeer && m.retractState == Retract.NONE && verdict == RetractionRule.Verdict.ALLOWED
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (m.fromMe) Alignment.End else Alignment.Start, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        val click: (() -> Unit)? = when {
            m.clair != null && !m.permanent -> onOpen // remélanger tout de suite
            m.fromMe && retractable -> onSentTap
            m.fromMe && m.permanent -> null
            m.canOpen -> onOpen
            else -> null
        }
        val clickLabel = if (m.position && m.canOpen) stringResource(R.string.position_ouvrir) else if (m.clair != null && !m.permanent) stringResource(R.string.rebrouiller) else if (m.permanent && !m.fromMe) stringResource(R.string.mode_simple_actions) else if (m.fromMe && retractable) stringResource(R.string.b1_toucher_retirer) else stringResource(R.string.b1_toucher_reveler)
        m.citation?.let { c -> CitationView(c, Modifier.widthIn(max = 284.dp), onClick = if (c.id != null && onVoirCite != null) ({ onVoirCite(c.id) }) else null) }
        if (!m.retracted) m.partage?.let { p ->
            Row(Modifier.widthIn(max = 284.dp).padding(horizontal = 5.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TIcon(TIcons.Shield, tint = TColors.Or, size = 14.dp)
                Text(p, style = MetaStyle.copy(color = TColors.Or))
            }
        }
        val s = seal.value
        val scale = if (sealing && motion) 1f + 0.04f * (1f - s).coerceIn(0f, 1f) else 1f
        Box(
            Modifier.scale(scale).onGloballyPositioned { if (m.fromMe) onBounds(it.boundsInRoot()) },
        ) {
            BubbleContent(m, s, click, clickLabel)
        }
        val reactions = if (m.retracted) emptyList() else listOfNotNull(m.saReaction, m.maReaction)
        if (reactions.isNotEmpty()) PastilleReactions(reactions, LocalAppuiLong.current)
        if (m.permanent && !m.fromMe) {
            Text(b1hhmm(m.sentAt), style = MetaStyle, modifier = Modifier.padding(start = 5.dp))
            if (m.actions) ActionsTexte(onShare, onReport, onRepondre)
        } else if (m.clair != null && !m.permanent) {
            Text("${b1hhmm(m.sentAt)} · ${stringResource(R.string.tri_rebrouillage_dans, m.secondes)}", style = MetaStyle.copy(color = TColors.Texte2), modifier = Modifier.padding(horizontal = 5.dp))
            if (!m.fromMe) ActionsTexte(onShare, onReport, onRepondre)
        } else MessageMeta(m, now, verdict, retractable, sealing)
    }
}

@Composable
private fun ActionsTexte(onShare: (() -> Unit)?, onReport: (() -> Unit)?, onRepondre: (() -> Unit)? = null) {
    if (onShare == null && onReport == null && onRepondre == null) return
    Row(Modifier.padding(horizontal = 5.dp), horizontalArrangement = Arrangement.spacedBy(21.dp)) {
        if (onRepondre != null) LinkButton(stringResource(R.string.b1_repondre), onClick = onRepondre)
        if (onShare != null) LinkButton(stringResource(R.string.demander_partager), onClick = onShare)
        if (onReport != null) LinkButton(stringResource(R.string.tri_signaler), color = TColors.DangerVif, onClick = onReport)
    }
}

@Composable
private fun BubbleContent(m: MessageUi, seal: Float, click: (() -> Unit)?, clickLabel: String?) {
    val pair = LocalPair.current
    val moi = m.fromMe
    when {
        m.retracted -> Bulle(moi, Modifier.widthIn(max = 280.dp)) {
            Text(stringResource(R.string.message_retire), style = BulleTexte.copy(color = TColors.Texte3, fontStyle = FontStyle.Italic))
        }
        m.autocollant != null ->
            if (m.autocollant.connu) AutocollantMessage(m.autocollant.code, click, clickLabel)
            else Bulle(moi, seal = seal, onClick = click, clickLabel = clickLabel) { AutocollantInconnu() }
        m.position -> Bulle(moi, seal = seal, onClick = click, clickLabel = clickLabel) {
            CartePosition(moi, pair, ouvrable = m.canOpen, epuisee = m.opened && m.mode.singleView)
        }
        m.emojis != null -> Bulle(moi, seal = seal, onClick = click, clickLabel = clickLabel) {
            Column { EmojiOnlyView(m.emojis); if (m.revision > 0) MentionModifie(m.modifieApresLecture) }
        }
        m.photo != null -> Bulle(moi, padding = PaddingValues(5.dp), seal = seal, onClick = click, clickLabel = clickLabel) { PhotoOuverte(m.photo, m.cipher) }
        m.kind == Kind.IMAGE || m.kind == Kind.VIDEO -> {
            val what = if (m.kind == Kind.IMAGE) R.string.b1_photo_mode else R.string.b1_video_mode
            val label = stringResource(what, m.mode.b1Label)
            Bulle(moi, padding = PaddingValues(5.dp), seal = seal, onClick = click, clickLabel = clickLabel) { SealedPhoto(m, label) }
        }
        m.kind == Kind.VOICE -> Bulle(moi, padding = PaddingValues(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 8.dp), seal = seal, onClick = click, clickLabel = clickLabel) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                val listen = stringResource(R.string.b1_ecouter)
                Box(
                    Modifier.size(44.dp).clip(CircleShape).background(Color(0xB3111829))
                        .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.07f), Color.White.copy(alpha = 0.02f))))
                        .border(1.dp, Color(0x24D6E0F0), CircleShape)
                        .then(if (click != null) Modifier.clickable(role = Role.Button, onClick = click) else Modifier)
                        .semantics { contentDescription = listen },
                    contentAlignment = Alignment.Center,
                ) { TIcon(TIcons.Play, tint = TColors.Ivoire, size = 16.dp, filled = true) }
                VoiceBars(m.cipher)
                voiceSeconds(m.size)?.let { Text(RetractionRule.formatCountdown(it), style = MetaStyle) }
            }
        }
        m.kind == Kind.FILE -> Bulle(moi, seal = seal, onClick = click, clickLabel = clickLabel) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                TIcon(TIcons.File, tint = TColors.Or2, size = 22.dp)
                Box(Modifier.width(150.dp).height(34.dp).clip(RoundedCornerShape(8.dp)).puzzleSeal(m.cipher, if (moi) BrouilleMoi else BrouilleLui, 0.4f))
                if (m.size > 0) Text(MediaPrep.humanSize(m.size), style = MetaStyle)
            }
        }
        else -> Bulle(moi, seal = seal, onClick = click, clickLabel = clickLabel) {
            Column { SealedText(m); if (m.revision > 0) MentionModifie(m.modifieApresLecture, Modifier.padding(top = 2.dp)) }
        }
    }
}

/** Nom du proche, pour les bulles qui le citent. */
internal val LocalPair = androidx.compose.runtime.compositionLocalOf { "" }

/** Libellé court du mode de lecture : « Murmure 30 s », « Éclair, 1 vue ». */
val ReadMode.b1Label: String
    get() = if (singleView) com.spiritua.tessera.i18n.Tr.s(R.string.b1_mode_unique, localLabel) else "$localLabel $localDetail"

@Composable
private fun MessageMeta(m: MessageUi, now: Long, verdict: RetractionRule.Verdict?, retractable: Boolean, sealing: Boolean) {
    val pad = if (m.fromMe) Modifier.padding(end = 5.dp) else Modifier.padding(start = 5.dp)
    val time = b1hhmm(m.sentAt)
    if (sealing) {
        Row(pad, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            TIcon(TIcons.Lock2, tint = TColors.Or, size = 12.dp, stroke = 2f)
            Text(stringResource(R.string.b1_scelle_emporte), style = MetaStyle.copy(color = TColors.LueurClaire))
        }
        return
    }
    if (m.fromMe) {
        val (text, color) = when {
            m.retracted -> "$time" to TColors.Texte3
            m.retractState == Retract.PENDING -> stringResource(R.string.retrait_demande_telephone_contact_decide) to TColors.Or
            m.retractState == Retract.REFUSED -> stringResource(R.string.retrait_refuse_deja_ouvert) to TColors.Or
            m.openedByPeer -> "$time · ${stringResource(R.string.b1_lu)}" to TColors.Texte3
            retractable -> "$time · ${stringResource(R.string.b1_pas_ouvert)}" to TColors.Texte2
            verdict == RetractionRule.Verdict.READ_STATUS_HIDDEN -> "$time · ${stringResource(R.string.b1_envoye)} · ${stringResource(R.string.retrait_impossible_statut_lu_est)}" to TColors.Texte3
            else -> "$time · ${stringResource(R.string.b1_envoye)}" to TColors.Texte3
        }
        Row(pad, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            if (retractable) RetractMiniRing(RetractionRule.secondsLeft(m.sentAt, now))
            Text(text, style = MetaStyle.copy(color = color), textAlign = TextAlign.End)
        }
        return
    }
    if (m.emojis != null || m.autocollant != null || (m.position && !m.retracted)) {
        // Rien à révéler ; en Éclair, l'unique vue est en cours.
        Text(if (m.mode.singleView) "$time · ${m.mode.b1Label}" else time, style = MetaStyle, modifier = pad)
        return
    }
    val annotated = buildAnnotatedString {
        append(time)
        append(" · ")
        when {
            m.retracted -> Unit
            m.kind == Kind.VOICE && m.canOpen -> append(stringResource(R.string.b1_vocal_brouille))
            m.opened && m.mode.singleView -> append(stringResource(R.string.eclair_deja_vu))
            m.opened -> {
                append(stringResource(R.string.b1_lu_rebrouille))
                append(" · ")
                withStyle(SpanStyle(color = TColors.Lueur)) { append(stringResource(R.string.b1_toucher_relire)) }
            }
            else -> {
                withStyle(SpanStyle(color = TColors.Lueur)) { append(stringResource(R.string.b1_toucher_reveler)) }
                append(" · ")
                append(m.mode.b1Label)
            }
        }
        if (m.kind == Kind.FILE && m.size > 0 && !m.retracted) { append(" · "); append(MediaPrep.humanSize(m.size)) }
    }
    Text(annotated, style = MetaStyle, modifier = pad)
}

/** Petit anneau or : temps restant pour retirer (5 min). */
@Composable
private fun RetractMiniRing(seconds: Int) {
    Canvas(Modifier.size(12.dp)) {
        val w = 2.dp.toPx()
        drawCircle(TColors.Zinc2.copy(alpha = 0.25f), size.minDimension / 2 - w / 2, style = Stroke(w))
        drawArc(TColors.Or, -90f, 360f * seconds / (RetractionRule.WINDOW_MS / 1000f), false, style = Stroke(w, cap = StrokeCap.Round))
    }
}

// ------------------------------------------------------------------------------------------------- Composeur

/** Rond lumière (action principale) : même construction Cornsweet que le bouton lumière. */
@Composable
private fun LueurRond(size: Dp, description: String, enabled: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Box(
        Modifier.size(size)
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .shadow(if (enabled) 18.dp else 0.dp, CircleShape, clip = false, ambientColor = TColors.Lueur.copy(alpha = 0.5f), spotColor = TColors.Lueur.copy(alpha = 0.6f))
            .clip(CircleShape)
            .background(Brush.verticalGradient(0f to Color(0xFFE6F69A), 0.52f to TColors.Lueur, 1f to TColors.LueurSombre))
            .drawBehind {
                drawRect(Brush.radialGradient(listOf(TColors.Coeur.copy(alpha = 0.7f), TColors.Coeur.copy(alpha = 0f)), Offset(this.size.width / 2, -this.size.height * 0.2f), this.size.height * 0.85f))
            }
            .border(1.dp, TColors.Coeur.copy(alpha = 0.55f), CircleShape)
            .clickable(interactionSource = source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
internal fun VerreRond(size: Dp, description: String, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.size(size)
            .shadow(8.dp, CircleShape, clip = false, ambientColor = Color.Black.copy(alpha = 0.35f), spotColor = Color.Black.copy(alpha = 0.35f))
            .clip(CircleShape)
            .background(Color(0xB3111829))
            .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.07f), Color.White.copy(alpha = 0.02f))))
            .border(1.dp, Color(0x24D6E0F0), CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** Composeur sans état de curseur (écrans de démonstration et captures) : [draft] avec ses jetons « :code: ». */
@Composable
fun ComposerBar(
    draft: String,
    onDraft: (String) -> Unit,
    placeholder: String,
    onAttach: () -> Unit,
    onEmoji: () -> Unit,
    ready: Boolean,
    onSend: () -> Unit,
    micEnabled: Boolean,
    onMic: () -> Unit,
    modeLabel: String,
    onMode: () -> Unit,
    onFieldFocus: () -> Unit = {},
) {
    rememberEmojiCatalog()
    ComposerBar(
        TextFieldValue(EmojiDraft.decode(draft)), { onDraft(EmojiDraft.encode(it.text)) }, placeholder, onAttach, onEmoji,
        ready, onSend, micEnabled, onMic, modeLabel, onMode, onFieldFocus,
    )
}

/**
 * Composeur de la planche 07 : « + » (pièces jointes), champ « Message scellé… » avec emoji, rond lumière
 * (micro quand le champ est vide, envoi sinon). Au-dessus : la durée de lecture choisie (Murmure, Souffle, Éclair).
 */
@Composable
fun ComposerBar(
    draft: TextFieldValue,
    onDraft: (TextFieldValue) -> Unit,
    placeholder: String,
    onAttach: () -> Unit,
    onEmoji: () -> Unit,
    ready: Boolean,
    onSend: () -> Unit,
    micEnabled: Boolean,
    onMic: () -> Unit,
    modeLabel: String,
    onMode: () -> Unit,
    onFieldFocus: () -> Unit = {},
    /** Ce que lit TalkBack sur le « + ». */
    joindre: String = stringResource(R.string.b1_joindre),
    /** Boutons Autocollants et Position (null : absents). Ils s'effacent dès qu'on écrit, ou si la place manque ; « + » les garde. */
    onAutocollants: (() -> Unit)? = null,
    onPosition: (() -> Unit)? = null,
    focus: FocusRequester? = null,
) {
    // Clavier ouvert : marge basse réduite (l'inset de navigation est déjà absorbé par le clavier).
    val imeOpen = WindowInsets.isImeVisible
    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 8.dp, end = 8.dp, bottom = if (imeOpen) 8.dp else 21.dp)) {
        val modeDesc = stringResource(R.string.b1_lecture_mode, modeLabel)
        Row(
            Modifier.padding(start = 60.dp, bottom = 8.dp).height(26.dp).clip(RoundedCornerShape(13.dp)).background(Color(0x80101728))
                .border(1.dp, TColors.FiletVerre, RoundedCornerShape(13.dp)).clickable(role = Role.Button, onClick = onMode)
                .semantics { contentDescription = modeDesc }.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TIcon(TIcons.Hourglass, tint = TColors.Or2, size = 13.dp, stroke = 1.6f)
            Text(modeLabel, style = MetaStyle.copy(color = TColors.Texte2, fontSize = 12.sp))
        }
        val largeur = LocalWindowInfo.current.containerSize.width / LocalDensity.current.density
        val place = if (draft.text.isNotEmpty() || LocalDensity.current.fontScale > 1.15f || largeur < 340f) 0 else if (largeur < 400f) 1 else 2
        val raccourcis = place > 0 && (onAutocollants != null || onPosition != null)
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(if (raccourcis) 5.dp else 8.dp)) {
            VerreRond(if (raccourcis) 48.dp else 52.dp, joindre, onAttach) { TIcon(TIcons.Plus, tint = TColors.Or2, size = 22.dp, stroke = 1.7f) }
            if (raccourcis) {
                if (onAutocollants != null) VerreRond(48.dp, stringResource(R.string.autocollants), onAutocollants) { TIcon(MsgIcons.Autocollant, tint = TColors.Or2, size = 21.dp, stroke = 1.7f) }
                if (onPosition != null && place > 1) VerreRond(48.dp, stringResource(R.string.position_bouton), onPosition) { TIcon(MsgIcons.Lieu, tint = TColors.Or2, size = 21.dp, stroke = 1.7f) }
            }
            val shape = RoundedCornerShape(26.dp)
            EmojiTextField(
                value = draft,
                onValueChange = onDraft,
                textStyle = TType.T16.copy(color = TColors.Texte),
                maxLength = InputRules.MESSAGE_MAX,
                maxLines = 5,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.weight(1f).then(if (focus != null) Modifier.focusRequester(focus) else Modifier).onFocusChanged { if (it.isFocused) onFieldFocus() }.semantics { contentDescription = placeholder },
                decorationBox = { inner ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(shape).background(Color(0xCC101728)).border(1.dp, TColors.FiletChamp, shape)
                            .padding(start = if (raccourcis) 13.dp else 21.dp, end = if (raccourcis) 0.dp else 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f).padding(vertical = 14.dp)) {
                            if (draft.text.isEmpty()) Text(if (raccourcis) placeholder.removeSuffix("…") else placeholder, style = TType.T16.copy(color = TColors.Placeholder), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            inner()
                        }
                        RoundIconButton(TIcons.Smile, stringResource(R.string.b1_emojis), tint = TColors.Texte3, iconSize = 20.dp, modifier = Modifier.size(if (raccourcis) 36.dp else 40.dp), onClick = onEmoji)
                    }
                },
            )
            if (draft.text.isNotBlank()) {
                LueurRond(52.dp, stringResource(R.string.b1_envoyer), enabled = ready, onClick = onSend) { TIcon(TIcons.Send, tint = TColors.Encre, size = 21.dp, stroke = 1.8f) }
            } else {
                LueurRond(52.dp, stringResource(R.string.b1_vocal_enregistrer), enabled = micEnabled, onClick = onMic) { TIcon(B1Icons.Mic, tint = TColors.Encre, size = 22.dp, stroke = 1.8f) }
            }
        }
    }
}

/** Enregistrement d'un vocal en cours : lanterne qui suit le niveau, durée, rond lumière pour arrêter et envoyer. */
private const val CORBEILLE = "M5 7h14M10 7V5h4v2M7 7l1 12h8l1-12M10.5 10.5v5.5M13.5 10.5v5.5"

@Composable
fun RecordingBar(level: Float, label: String, onCancel: () -> Unit = {}, onStop: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 8.dp, end = 8.dp, bottom = 21.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(13.dp),
    ) {
        // Renoncer au vocal : effacé de la mémoire, rien n'est envoyé.
        VerreRond(52.dp, stringResource(R.string.voc_annuler), onCancel) { TIcon(CORBEILLE, tint = TColors.DangerVif, size = 21.dp, stroke = 1.8f) }
        LuciolePoint(size = (6f + 6f * level.coerceIn(0f, 1f)).dp)
        Text(label, style = TType.T13, modifier = Modifier.weight(1f))
        LueurRond(52.dp, stringResource(R.string.b1_envoyer), enabled = true, onClick = onStop) { TIcon(TIcons.Send, tint = TColors.Encre, size = 21.dp, stroke = 1.8f) }
    }
}

// ------------------------------------------------------------------------------------------------- Retrait (planche 08)

private val Decelere = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)

/**
 * Retrait d'un message : voile sur la conversation floutée, la bulle choisie en avant (à sa place), et la feuille :
 * anneau du temps restant, règle, effet, Répondre, Ajouter un emoji (au brouillon), bouton danger, « Garder le message ».
 */
@Composable
fun RetractOverlay(
    message: MessageUi,
    bounds: Rect?,
    now: Long,
    peerName: String,
    onReply: () -> Unit,
    onReact: () -> Unit,
    onRetract: () -> Unit,
    onKeep: () -> Unit,
    onModifier: (() -> Unit)? = null,
) {
    val motion = motionAllowed()
    val enter = remember(message.id) { Animatable(if (motion) 1f else 0f) }
    LaunchedEffect(message.id) { if (motion) enter.animateTo(0f, tween(340, easing = Decelere)) }
    val secondsLeft = RetractionRule.secondsLeft(message.sentAt, now)
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - enter.value }.background(if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) Color(0x9E03050A) else Color(0xB803050A)).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onKeep))
        if (bounds != null) {
            val d = LocalDensity.current
            Column(
                Modifier.offset { IntOffset(bounds.left.toInt(), bounds.top.toInt()) }.width(with(d) { bounds.width.toDp() }),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Box(Modifier.scale(1.03f).shadow(21.dp, bulleShape(true), clip = false, ambientColor = Color.Black.copy(alpha = 0.6f), spotColor = Color.Black.copy(alpha = 0.6f))) {
                    BubbleContent(message, 0f, null, null)
                    if (message.autocollant == null) Box(Modifier.matchParentSize().border(1.dp, TColors.Or.copy(alpha = 0.35f), bulleShape(true)))
                }
                Text("${b1hhmm(message.sentAt)} · ${stringResource(R.string.b1_pas_ouvert)}", style = MetaStyle.copy(color = TColors.Texte2), modifier = Modifier.padding(end = 5.dp))
            }
        }
        RetractSheet(
            peerName, secondsLeft, onReply, onReact, onRetract, onKeep,
            Modifier.align(Alignment.BottomCenter).graphicsLayer { translationY = enter.value * size.height }, onModifier,
        )
    }
}

@Composable
fun RetractSheet(peerName: String, secondsLeft: Int, onReply: () -> Unit, onReact: () -> Unit, onRetract: () -> Unit, onKeep: () -> Unit, modifier: Modifier = Modifier, onModifier: (() -> Unit)? = null) {
    val shape = RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp)
    Column(
        modifier.fillMaxWidth()
            .shadow(34.dp, shape, clip = false, ambientColor = Color.Black.copy(alpha = 0.6f), spotColor = Color.Black.copy(alpha = 0.6f))
            .clip(shape)
            .background(Color(0xFF0D1322))
            .background(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.06f), 0.3f to Color.White.copy(alpha = 0f)))
            .drawBehind { drawLine(Color(0x1FD6E0F0), Offset(34.dp.toPx(), 0.5.dp.toPx()), Offset(size.width - 34.dp.toPx(), 0.5.dp.toPx()), 1.dp.toPx()) }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(start = 21.dp, end = 21.dp, top = 13.dp, bottom = 34.dp),
    ) {
        Box(Modifier.align(Alignment.CenterHorizontally).width(34.dp).height(5.dp).clip(RoundedCornerShape(5.dp)).background(TColors.Zinc2.copy(alpha = 0.35f)))
        Spacer(Modifier.height(21.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
            TimeRing(secondsLeft)
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.b1_retirer_titre), style = TType.T26)
                Spacer(Modifier.height(3.dp))
                Text(stringResource(R.string.b1_retirer_regle, peerName), style = TType.T13)
            }
        }
        Text(
            stringResource(R.string.b1_retirer_effet, peerName),
            style = TType.T13.copy(color = TColors.Texte2),
            modifier = Modifier.padding(top = 21.dp).fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(Color(0x99060912)).padding(horizontal = 16.dp, vertical = 13.dp),
        )
        Spacer(Modifier.height(13.dp))
        if (onModifier != null) {
            SheetAction(MsgIcons.Crayon, stringResource(R.string.modifier_message), onModifier)
            FiletFeuille()
        }
        SheetAction(B1Icons.Reply, stringResource(R.string.b1_repondre), onReply)
        FiletFeuille()
        SheetAction(TIcons.Smile, stringResource(R.string.b1_ajouter_emoji), onReact)
        Spacer(Modifier.height(13.dp))
        DangerButton(stringResource(R.string.b1_retirer_deux), Modifier.fillMaxWidth(), onClick = onRetract)
        Spacer(Modifier.height(5.dp))
        LinkButton(stringResource(R.string.b1_garder), Modifier.fillMaxWidth(), onClick = onKeep)
    }
}

@Composable
private fun FiletFeuille() =
    Box(Modifier.fillMaxWidth().height(1.dp).background(Brush.horizontalGradient(0f to TColors.Zinc2.copy(alpha = 0f), 0.2f to TColors.Zinc2.copy(alpha = 0.14f), 0.8f to TColors.Zinc2.copy(alpha = 0.14f), 1f to TColors.Zinc2.copy(alpha = 0f))))

@Composable
private fun SheetAction(icon: String, label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 55.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(13.dp),
    ) {
        TIcon(icon, tint = TColors.Texte2, size = 22.dp, stroke = 1.6f)
        Text(label, style = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Medium, fontSize = 16.sp, color = TColors.Texte))
    }
}

/** Anneau or du temps restant (5 min au départ). */
@Composable
private fun TimeRing(secondsLeft: Int) {
    val txt = RetractionRule.formatCountdown(secondsLeft)
    val desc = stringResource(R.string.b1_encore, txt)
    Box(Modifier.size(55.dp).semantics { contentDescription = desc }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = 3.dp.toPx()
            val r = 23.dp.toPx()
            drawCircle(TColors.Zinc2.copy(alpha = 0.18f), r, style = Stroke(w))
            drawArc(
                TColors.Or, -90f, 360f * secondsLeft / (RetractionRule.WINDOW_MS / 1000f), false,
                topLeft = Offset(center.x - r, center.y - r), size = androidx.compose.ui.geometry.Size(2 * r, 2 * r), style = Stroke(w, cap = StrokeCap.Round),
            )
        }
        Text(txt, style = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = TColors.Ivoire))
    }
}
