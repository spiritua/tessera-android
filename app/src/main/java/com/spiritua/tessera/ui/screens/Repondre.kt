package com.spiritua.tessera.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spiritua.tessera.R
import com.spiritua.tessera.data.ChatMessage
import com.spiritua.tessera.data.Forme
import com.spiritua.tessera.data.Kind
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.ui.components.RoundIconButton
import com.spiritua.tessera.ui.components.TIcon
import com.spiritua.tessera.ui.components.TIcons
import com.spiritua.tessera.ui.theme.Ambiance
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

// =====================================================================================================
// Répondre à un message précis : glisser la bulle vers la droite. La réponse ne transporte que l'IDENTIFIANT du
// message cité, jamais son texte : la citation s'éteint donc avec l'original (24 h, retrait), et un message encore
// brouillé reste brouillé dans la citation.
// =====================================================================================================

/** Message cité, tel qu'on a le droit de le montrer maintenant. [id] null : il a été effacé. */
class Citation(val id: String?, val auteur: String, val texte: String, val moi: Boolean)

/** Identifiant commun aux deux téléphones (celui du document serveur). */
val ChatMessage.refCommune: String get() = serverId ?: id

/** [clair] : texte déjà ouvert à l'écran, sinon seulement la nature du message et son heure. */
fun ChatMessage.enCitation(peerName: String, clair: String?): Citation {
    val nature = when {
        retracted -> Tr.s(R.string.message_retire)
        clair != null -> clair.replace('\n', ' ').take(140)
        else -> Tr.s(
            if (kind == Kind.TEXT && forme != Forme.TEXTE) (if (forme == Forme.POSITION) R.string.position_partagee else R.string.autocollant)
            else when (kind) {
                Kind.IMAGE -> R.string.rep_photo
                Kind.VIDEO -> R.string.rep_video
                Kind.VOICE -> R.string.rep_vocal
                Kind.FILE -> R.string.rep_fichier
                else -> R.string.rep_scelle
            },
        ) + " · " + b1hhmm(sentAt)
    }
    return Citation(id, if (fromMe) Tr.s(R.string.rep_toi) else peerName, nature, fromMe)
}

fun citationEffacee(): Citation = Citation(null, "", Tr.s(R.string.rep_efface), false)

/** La citation : filet de couleur, auteur, une ligne. */
@Composable
fun CitationView(c: Citation, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val teinte = if (c.id == null) TColors.Zinc2 else if (c.moi) TColors.Or else TColors.Lueur
    Row(
        modifier.height(IntrinsicSize.Min).clip(RoundedCornerShape(13.dp)).background(Color(0xD10B1120))
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClickLabel = stringResource(R.string.rep_voir), onClick = onClick) else Modifier),
    ) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(teinte))
        Column(Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
            if (c.auteur.isNotEmpty()) Text(c.auteur, style = TType.T13.copy(color = teinte, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 15.sp), maxLines = 1)
            Text(c.texte, style = TType.T13.copy(color = TColors.Texte2, lineHeight = 17.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Au-dessus du champ de saisie : le message auquel on répond, et une croix pour y renoncer. */
@Composable
fun ReponseEnCours(c: Citation, onAnnuler: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 13.dp, end = 13.dp, bottom = 8.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xE6101728))
            .border(1.dp, TColors.FiletVerre, RoundedCornerShape(16.dp)).padding(start = 5.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        CitationView(c, Modifier.weight(1f))
        RoundIconButton(TIcons.Close, stringResource(R.string.rep_annuler), tint = TColors.Texte2, iconSize = 18.dp, modifier = Modifier.size(44.dp), onClick = onAnnuler)
    }
}

/** Glisser vers la droite pour répondre : la bulle suit le doigt, une flèche apparaît, vibration au seuil. */
@Composable
fun GlisserPourRepondre(actif: Boolean, onRepondre: () -> Unit, content: @Composable () -> Unit) {
    if (!actif) { content(); return }
    val x = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val action by rememberUpdatedState(onRepondre)
    val label = stringResource(R.string.b1_repondre)
    Box(
        Modifier.fillMaxWidth()
            .semantics { customActions = listOf(CustomAccessibilityAction(label) { action(); true }) }
            .pointerInput(Unit) {
                val seuil = 56.dp.toPx()
                var pret = false
                var total = 0f
                fun fin(ok: Boolean) {
                    if (ok && pret) action()
                    pret = false; total = 0f
                    scope.launch { x.animateTo(0f, spring(dampingRatio = 0.7f, stiffness = 500f)) }
                }
                detectHorizontalDragGestures(
                    onDragStart = { total = 0f; pret = false },
                    onDragEnd = { fin(true) },
                    onDragCancel = { fin(false) },
                ) { change, d ->
                    total = (total + d).coerceIn(0f, seuil * 1.5f)
                    if (total > 0f) change.consume()
                    val p = total >= seuil
                    if (p && !pret) Ambiance.tick(view)
                    pret = p
                    scope.launch { x.snapTo(total) }
                }
            },
    ) {
        Box(
            Modifier.align(Alignment.CenterStart).graphicsLayer {
                val k = (x.value / 56.dp.toPx()).coerceIn(0f, 1f)
                alpha = k; scaleX = 0.6f + 0.4f * k; scaleY = 0.6f + 0.4f * k
            }.size(34.dp).clip(CircleShape).background(Color(0xD10B1120)).border(1.dp, TColors.Lueur.copy(alpha = 0.4f), CircleShape),
            contentAlignment = Alignment.Center,
        ) { TIcon(B1Icons.Reply, tint = TColors.Lueur, size = 17.dp, stroke = 1.8f) }
        Box(Modifier.offset { IntOffset(x.value.roundToInt(), 0) }) { content() }
    }
}

// ------------------------------------------------------------------------------------------------- Réactions

/** Appui long sur une bulle : ouvre les réactions. Fourni par la conversation. */
val LocalAppuiLong = androidx.compose.runtime.compositionLocalOf<(() -> Unit)?> { null }

private val REACTIONS = listOf("pouceleve", "amoureux", "mortderire", "surpris", "trestriste", "bravo")

/**
 * Six emojis de Luzelle, « + » pour tous les autres, et Répondre. Toucher la réaction déjà posée la retire. La barre
 * défile si l'écran est étroit. [onModifier] : mon texte est encore modifiable.
 */
@Composable
fun BarreReactions(choisie: String?, onChoix: (String?) -> Unit, onPlus: () -> Unit, onRepondre: (() -> Unit)?, onModifier: (() -> Unit)? = null) {
    com.spiritua.tessera.ui.emoji.rememberEmojiCatalog()
    if (onModifier != null) BoutonModifier(onModifier, Modifier.padding(bottom = 5.dp))
    Row(
        Modifier.clip(RoundedCornerShape(26.dp)).background(Color(0xF0101728)).border(1.dp, TColors.FiletVerre, RoundedCornerShape(26.dp)).horizontalScroll(rememberScrollState()).padding(horizontal = 5.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        REACTIONS.mapNotNull { com.spiritua.tessera.ui.emoji.EmojiCatalog.byCode(it) }.forEach { e ->
            val mien = e.code == choisie
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(if (mien) TColors.Lueur.copy(alpha = 0.22f) else Color.Transparent)
                    .clickable(role = Role.Button) { onChoix(if (mien) null else e.code) },
                contentAlignment = Alignment.Center,
            ) { com.spiritua.tessera.ui.emoji.EmojiGlyph(e, 30.dp) }
        }
        RoundIconButton(TIcons.Plus, stringResource(R.string.rea_autres), tint = TColors.Texte2, iconSize = 18.dp, modifier = Modifier.size(40.dp), onClick = onPlus)
        if (onRepondre != null) RoundIconButton(B1Icons.Reply, stringResource(R.string.b1_repondre), tint = TColors.Lueur, iconSize = 18.dp, modifier = Modifier.size(40.dp), onClick = onRepondre)
    }
}

/** Réactions posées sur une bulle : la mienne et celle du proche, dans une petite pastille. */
@Composable
fun PastilleReactions(codes: List<String>, onClick: (() -> Unit)?) {
    com.spiritua.tessera.ui.emoji.rememberEmojiCatalog()
    val emojis = codes.mapNotNull { com.spiritua.tessera.ui.emoji.EmojiCatalog.byCode(it) }
    if (emojis.isEmpty()) return
    val nom = stringResource(R.string.rea_posees)
    Row(
        Modifier.clip(RoundedCornerShape(14.dp)).background(Color(0xF0101728)).border(1.dp, TColors.FiletVerre, RoundedCornerShape(14.dp))
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClickLabel = nom, onClick = onClick) else Modifier).padding(horizontal = 7.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) { emojis.forEach { com.spiritua.tessera.ui.emoji.EmojiGlyph(it, 20.dp, animated = false) } }
}
