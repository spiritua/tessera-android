package com.spiritua.tessera.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spiritua.tessera.R
import com.spiritua.tessera.data.ChatMessage
import com.spiritua.tessera.data.Forme
import com.spiritua.tessera.data.Kind
import com.spiritua.tessera.domain.RetractionRule
import com.spiritua.tessera.messaging.ContenuTexte
import com.spiritua.tessera.messaging.TexteForme
import com.spiritua.tessera.ui.components.AutocollantAnime
import com.spiritua.tessera.ui.components.GhostButton
import com.spiritua.tessera.ui.components.LueurButton
import com.spiritua.tessera.ui.components.Portraits
import com.spiritua.tessera.ui.components.RoundIconButton
import com.spiritua.tessera.ui.components.TIcon
import com.spiritua.tessera.ui.components.TIcons
import com.spiritua.tessera.ui.components.VilleLumiere
import com.spiritua.tessera.ui.components.rememberHorlogePortrait
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import com.spiritua.tessera.ui.theme.motionAllowed

// =====================================================================================================
// Modifier, autocollants, position, « écrit » : composants sans état, partagés par les conversations à deux et les
// Cercles (la logique reste dans l'écran qui les emploie).
// =====================================================================================================

internal object MsgIcons {
    const val Crayon = "M5 19l1-4.2L16.3 4.5a2.1 2.1 0 0 1 3 3L9 17.8zM14.3 6.5l3 3"
    const val Autocollant = "M20 13V7a3 3 0 0 0-3-3H7a3 3 0 0 0-3 3v10a3 3 0 0 0 3 3h6zM20 13h-4a3 3 0 0 0-3 3v4M9 9h.01M14 9h.01"
    const val Lieu = "M12 21s7-6 7-11a7 7 0 0 0-14 0c0 5 7 11 7 11zM12 7.5a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0-5z"
}

// ------------------------------------------------------------------------------------------------- Modifier

/** « modifié » ou « modifié après lecture », sous le texte, dans la bulle. */
@Composable
fun MentionModifie(apresLecture: Boolean, modifier: Modifier = Modifier) {
    Text(
        stringResource(if (apresLecture) R.string.message_modifie_apres_lecture else R.string.message_modifie),
        style = TType.T13.copy(fontWeight = FontWeight.Normal, shadow = null), modifier = modifier,
    )
}

/** Menu d'un message : entrée « Modifier ». */
@Composable
fun BoutonModifier(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val forme = RoundedCornerShape(24.dp)
    Row(
        modifier.heightIn(min = 48.dp).clip(forme).background(Color(0xF0101728)).border(1.dp, TColors.FiletVerre, forme)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TIcon(MsgIcons.Crayon, tint = TColors.Lueur, size = 18.dp)
        Text(stringResource(R.string.modifier_message), style = TType.T15.copy(fontWeight = FontWeight.Medium))
    }
}

/** Avant l'envoi : un destinataire a peut-être une version de l'appli qui ignorerait ce contenu. Jamais bloquant. */
@Composable
fun AvertissementVersion(texte: String, modifier: Modifier = Modifier.padding(horizontal = 21.dp, vertical = 4.dp)) {
    Text(texte, style = TType.Small.copy(color = TColors.Gold), modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite })
}

/** Au-dessus du champ de saisie pendant une modification : temps restant, ce que l'autre garde, et une croix pour annuler. */
@Composable
fun ModificationEnCours(secondes: Int, info: String?, onAnnuler: () -> Unit) {
    val forme = RoundedCornerShape(16.dp)
    Row(
        Modifier.fillMaxWidth().padding(start = 13.dp, end = 13.dp, bottom = 8.dp).clip(forme).background(Color(0xF0101728))
            .border(1.dp, TColors.FiletVerre, forme).height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(TColors.Lueur))
        Column(Modifier.weight(1f).padding(start = 12.dp, top = 9.dp, bottom = 9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TIcon(MsgIcons.Crayon, tint = TColors.Lueur, size = 15.dp, stroke = 1.9f)
                Text(stringResource(R.string.modif_titre), style = TType.Label.copy(color = TColors.Lueur), modifier = Modifier.weight(1f, fill = false))
                Text(RetractionRule.formatCountdown(secondes), style = TType.T13.copy(shadow = null))
            }
            // Grande police, clavier ouvert : l'information défile, la conversation reste visible.
            if (info != null) Text(info, style = TType.T13.copy(fontWeight = FontWeight.Normal, lineHeight = 17.sp, shadow = null), modifier = Modifier.padding(top = 2.dp).heightIn(max = 76.dp).verticalScroll(rememberScrollState()))
        }
        RoundIconButton(TIcons.Close, stringResource(R.string.modif_annuler), tint = TColors.Texte2, iconSize = 18.dp, onClick = onAnnuler)
    }
}

// ------------------------------------------------------------------------------------------------- Autocollants

/** Les premiers du panneau ; le reste suit, animal par animal. */
private val EN_TETE = listOf("chat-fete", "panda-dodo", "renard-hiver", "lion-soiree", "koala-plage", "chien-sport", "lapin-fete", "ours-pluie")

internal fun ordreAutocollants(codes: List<String>): List<String> = EN_TETE.filter { it in codes } + codes.filter { it !in EN_TETE }

@Composable
internal fun nomAutocollant(code: String): String =
    stringResource(R.string.autocollant_nom, nomAnimal(code.substringBefore('-')), nomTenue(code.substringAfter('-', "")))

/** Tous les animaux dans toutes leurs tenues ; un toucher envoie. Une seule horloge pour tout le panneau. */
@Composable
fun PanneauAutocollants(onChoisir: (String) -> Unit, modifier: Modifier = Modifier, hauteur: Dp = 236.dp, actif: Boolean = true) {
    val context = LocalContext.current
    val codes = remember { ordreAutocollants(Portraits.catalogue(context).map { it.code }) }
    val horloge = rememberHorlogePortrait(motionAllowed() && !VilleLumiere.couverte)
    val forme = RoundedCornerShape(20.dp)
    val envoyer = stringResource(R.string.b1_envoyer)
    val titre = stringResource(R.string.autocollants)
    LazyVerticalGrid(
        GridCells.Adaptive(74.dp),
        modifier.fillMaxWidth().height(hauteur).clip(forme).background(Color(0xE0090F1D)).border(1.dp, Color(0x24D6E0F0), forme).semantics { paneTitle = titre },
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(codes, key = { it }) { code ->
            val nom = nomAutocollant(code)
            Box(
                Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(14.dp))
                    .clickable(enabled = actif, role = Role.Button, onClickLabel = envoyer) { onChoisir(code) }
                    .semantics { contentDescription = nom },
                contentAlignment = Alignment.Center,
            ) { AutocollantAnime(code, 70.dp, horloge = horloge) }
        }
    }
}

/** Autocollant dans la conversation : animé, sans bulle ; le toucher le fait rebondir, l'appui long ouvre le menu. */
@Composable
fun AutocollantMessage(code: String, onClick: (() -> Unit)?, clickLabel: String?) {
    var touche by remember { mutableLongStateOf(0L) }
    val nom = nomAutocollant(code)
    val long = LocalAppuiLong.current
    AutocollantAnime(
        code, 138.dp,
        Modifier.combinedClickable(
            interactionSource = remember { MutableInteractionSource() }, indication = null,
            onClickLabel = clickLabel.takeIf { onClick != null },
            onLongClickLabel = if (long != null) stringResource(R.string.msg_actions) else null, onLongClick = long,
        ) { touche = android.view.animation.AnimationUtils.currentAnimationTimeMillis(); onClick?.invoke() }
            .semantics { contentDescription = nom },
        toucher = { touche },
    )
}

/**
 * Autocollant d'un message, lisible sans l'ouvrir : même règle que les messages faits d'emojis (EmojiOnly), le dessin
 * ne dit rien de privé. Un Éclair reste scellé. Le code n'est déchiffré qu'une fois par message.
 */
@Composable
internal fun rememberAutocollants(linkId: String): (ChatMessage) -> ContenuTexte.Autocollant? {
    val cache = remember(linkId) { HashMap<String, ContenuTexte.Autocollant?>() }
    return { m ->
        val media = m.media
        if (m.kind != Kind.TEXT || m.forme != Forme.AUTOCOLLANT || m.mode.singleView || m.retracted || media == null) null
        else if (m.id in cache) cache[m.id]
        else {
            val clair = runCatching { media.open() }.getOrNull()
            val a = clair?.let { TexteForme.lire(Forme.AUTOCOLLANT, String(it, Charsets.UTF_8)) as? ContenuTexte.Autocollant }
            clair?.fill(0)
            cache[m.id] = a
            a
        }
    }
}

// ------------------------------------------------------------------------------------------------- Position

/** Carte d'une position : jamais les coordonnées, ni un plan (aucun serveur de cartes n'est interrogé). */
@Composable
fun CartePosition(moi: Boolean, pair: String, ouvrable: Boolean, epuisee: Boolean) {
    Column(Modifier.width(226.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TIcon(MsgIcons.Lieu, tint = if (moi) TColors.Or else TColors.Lueur, size = 20.dp)
            Text(stringResource(if (moi) R.string.position_ma else R.string.position_partagee), style = TType.T16.copy(fontWeight = FontWeight.SemiBold))
        }
        Text(
            when {
                moi -> stringResource(R.string.position_moi_detail, pair)
                epuisee -> stringResource(R.string.eclair_deja_vu)
                else -> stringResource(R.string.position_lui_detail)
            },
            style = TType.T13.copy(fontWeight = FontWeight.Normal, shadow = null), modifier = Modifier.padding(top = 4.dp),
        )
        if (ouvrable) Text(stringResource(R.string.position_ouvrir), style = TType.Label.copy(color = TColors.Lueur), modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
    }
}

/** Feuille posée en bas de l'écran : une question, ses conséquences, deux réponses. Défile si la police est grande. */
@Composable
fun FeuilleBas(titre: String, texte: String, onFermer: () -> Unit, actions: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onFermer)
    Box(
        Modifier.fillMaxSize().background(Color(0xCC05070D)).clickable(remember { MutableInteractionSource() }, indication = null, onClick = onFermer),
        contentAlignment = Alignment.BottomCenter,
    ) {
        val forme = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        Column(
            Modifier.padding(top = 48.dp).fillMaxWidth().clip(forme).background(TColors.Nuit2).border(1.dp, TColors.Or.copy(alpha = 0.22f), forme)
                .clickable(remember { MutableInteractionSource() }, indication = null) {}
                .semantics { paneTitle = titre }
                .verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 21.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(13.dp),
        ) {
            Text(titre, style = TType.T26)
            Text(texte, style = TType.Body)
            actions()
        }
    }
}

/** Avant l'envoi : ce qui part, à qui, une seule fois. */
@Composable
fun ConfirmerPosition(pair: String, onEnvoyer: () -> Unit, onFermer: () -> Unit) =
    FeuilleBas(stringResource(R.string.position_confirmer_titre, pair), stringResource(R.string.position_confirmer_texte, pair), onFermer) {
        LueurButton(stringResource(R.string.position_envoyer), Modifier.fillMaxWidth(), icon = MsgIcons.Lieu, onClick = onEnvoyer)
        GhostButton(stringResource(R.string.annuler), Modifier.fillMaxWidth(), onClick = onFermer)
    }

/** Permission refusée : rien n'est parti ; Android ne la redemande plus après deux refus, d'où les réglages. */
@Composable
fun PositionRefusee(onReglages: () -> Unit, onFermer: () -> Unit) =
    FeuilleBas(stringResource(R.string.position_refusee_titre), stringResource(R.string.position_refusee_texte), onFermer) {
        LueurButton(stringResource(R.string.position_reglages), Modifier.fillMaxWidth(), onClick = onReglages)
        GhostButton(stringResource(R.string.position_sans), Modifier.fillMaxWidth(), onClick = onFermer)
    }

/** Première ouverture : l'appli de cartes apprend la position. */
@Composable
fun AvertirCartes(onOuvrir: () -> Unit, onFermer: () -> Unit) =
    FeuilleBas(stringResource(R.string.cartes_titre), stringResource(R.string.cartes_texte), onFermer) {
        LueurButton(stringResource(R.string.position_ouvrir), Modifier.fillMaxWidth(), icon = MsgIcons.Lieu, onClick = onOuvrir)
        GhostButton(stringResource(R.string.annuler), Modifier.fillMaxWidth(), onClick = onFermer)
    }

// ------------------------------------------------------------------------------------------------- « Écrit »

/** Sous le nom : « écrit » et trois points de lueur. [phase] fige le mouvement (captures). */
@Composable
fun EcritIndicateur(nom: String, modifier: Modifier = Modifier, phase: Float? = null) {
    val annonce = stringResource(R.string.ecrit_annonce, nom)
    Row(
        modifier.clearAndSetSemantics { contentDescription = annonce; liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.en_train_d_ecrire), style = TType.T13.copy(fontWeight = FontWeight.Normal), maxLines = 1)
        val anime = phase == null && motionAllowed()
        val t = if (anime) rememberInfiniteTransition(label = "ecrit").animateFloat(0f, 1f, infiniteRepeatable(tween(1200, easing = LinearEasing)), label = "ecrit") else null
        val serre = LocalDensity.current.fontScale > 1.3f // les trois points restent visibles à côté des boutons
        Row(Modifier.padding(start = if (serre) 4.dp else 6.dp), horizontalArrangement = Arrangement.spacedBy(if (serre) 3.dp else 5.dp)) {
            for (i in 0..2) Box(
                Modifier.graphicsLayer {
                    // Chaque point s'efface et se soulève à son tour ; sans mouvement, trois points fixes.
                    val p = t?.value ?: phase
                    val k = if (p == null) 0f else { val x = ((p - i / 6f) % 1f + 1f) % 1f; (1f - kotlin.math.cos(x * 2 * Math.PI).toFloat()) / 2f }
                    alpha = 1f - 0.8f * k
                    translationY = -3.dp.toPx() * k
                }.size(if (serre) 5.dp else 7.dp).clip(CircleShape).background(TColors.Lueur),
            )
        }
    }
}

// ------------------------------------------------------------------------------------------------- Panneau « + »

class ActionJoindre(val icone: String, val nom: String, val onClick: () -> Unit)

/** Police agrandie jusqu'à [max] fois seulement, là où un mot ne peut ni passer à la ligne ni être coupé. TalkBack lit tout. */
@Composable
internal fun PoliceBornee(max: Float, contenu: @Composable () -> Unit) {
    val d = LocalDensity.current
    if (d.fontScale <= max) contenu() else CompositionLocalProvider(LocalDensity provides Density(d.density, max), content = contenu)
}

/** Actions du « + », alignées en grille : quatre par ligne, trois si la police est grande. */
@Composable
fun GrilleJoindre(actions: List<ActionJoindre>) {
    val n = if (LocalDensity.current.fontScale > 1.3f) 3 else 4
    val forme = RoundedCornerShape(20.dp)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp).clip(forme).background(Color(0xE0090F1D)).border(1.dp, Color(0x24D6E0F0), forme).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (ligne in actions.chunked(n)) Row(Modifier.fillMaxWidth()) {
            for (a in ligne) Box(Modifier.weight(1f), contentAlignment = Alignment.TopCenter) { PoliceBornee(1.35f) { AttachAction(a.icone, a.nom, a.onClick) } }
            repeat(n - ligne.size) { Box(Modifier.weight(1f)) }
        }
    }
}

/** Autocollant d'une version plus récente de l'appli. */
@Composable
internal fun AutocollantInconnu() {
    Text(TexteForme.repli(), style = TType.T15.copy(fontWeight = FontWeight.Normal, fontStyle = FontStyle.Italic, color = TColors.Texte2), modifier = Modifier.width(226.dp))
}
