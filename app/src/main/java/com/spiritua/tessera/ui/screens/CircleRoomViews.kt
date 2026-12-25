package com.spiritua.tessera.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spiritua.tessera.R
import com.spiritua.tessera.audio.VoicePlayer
import com.spiritua.tessera.circles.Circle
import com.spiritua.tessera.circles.PollRules
import com.spiritua.tessera.domain.ReadMode
import com.spiritua.tessera.domain.RetractionRule
import com.spiritua.tessera.media.MediaPrep
import com.spiritua.tessera.messaging.ContenuTexte
import com.spiritua.tessera.puzzle.PuzzleEngine
import com.spiritua.tessera.ui.components.Avatar
import com.spiritua.tessera.ui.components.FenetreRoyale
import com.spiritua.tessera.ui.components.GhostButton
import com.spiritua.tessera.ui.components.GlassCard
import com.spiritua.tessera.ui.components.JadeButton
import com.spiritua.tessera.ui.components.LinkButton
import com.spiritua.tessera.ui.components.LocalPortraits
import com.spiritua.tessera.ui.components.Portraits
import com.spiritua.tessera.ui.components.PuzzleCanvas
import com.spiritua.tessera.ui.components.RoundIconButton
import com.spiritua.tessera.ui.components.Sceau
import com.spiritua.tessera.ui.components.TField
import com.spiritua.tessera.ui.components.TIcon
import com.spiritua.tessera.ui.components.TIcons
import com.spiritua.tessera.ui.components.TriTexte
import com.spiritua.tessera.ui.components.clePortrait
import com.spiritua.tessera.ui.components.glass
import com.spiritua.tessera.ui.emoji.EmojiOnlyView
import com.spiritua.tessera.ui.emoji.LucioleEmoji
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import com.spiritua.tessera.ui.theme.motionAllowed

// =====================================================================================================
// Conversation d'un Cercle : vues sans état (captures JVM : CercleCaptureTest). La logique est dans
// CircleRoomScreen. Une fenêtre allumée signifie « un message attend », jamais « en ligne ».
// =====================================================================================================

enum class GenreCercle { Texte, Photo, Video, Vocal, Fichier, Sondage, Systeme }

/** Photo ouverte dans sa bulle : [moteur] garde seul l'image déchiffrée et l'efface en se verrouillant. */
@Stable
class PhotoEnPuzzle(val moteur: PuzzleEngine, val ratio: Float) {
    var secondes by mutableIntStateOf(0)
}

/** Vocal en cours d'écoute. */
@Stable
class VoixOuverte(val id: String, val commande: VoicePlayer.Commande?) {
    var avance by mutableFloatStateOf(0f)
    var enPause by mutableStateOf(false)
    /** Secondes avant le rebrouillage, null pendant l'écoute. */
    var secondes by mutableStateOf<Int?>(null)
}

class ChoixUi(val texte: String, val votants: List<String>)

class SondageUi(val question: String, val choix: List<ChoixUi>, val monChoix: Int?, val clos: Boolean, val auteur: Boolean) {
    val votes: Int get() = choix.sumOf { it.votants.size }
}

class MessageCercleUi(
    val id: String,
    val moi: Boolean,
    /** Pseudo de l'expéditeur, sans @. */
    val nom: String,
    val teinte: Color,
    val sentAt: Long,
    val genre: GenreCercle,
    val mode: ReadMode = ReadMode.MURMURE,
    val cipher: ByteArray = ByteArray(0),
    /** Pas encore ouvert par moi : la fenêtre de l'expéditeur est allumée. */
    val attend: Boolean = false,
    val ouvert: Boolean = false,
    val peutOuvrir: Boolean = false,
    /** Je suis cité dans ce message. */
    val cite: Boolean = false,
    val clair: String? = null,
    /** Avant le rebrouillage ; < 0 : mode simple, sans fin. */
    val secondes: Int = 0,
    /** Mentions à surligner dans [clair]. */
    val mentions: List<IntRange> = emptyList(),
    val emojis: List<LucioleEmoji>? = null,
    val photo: PhotoEnPuzzle? = null,
    val photoSimple: PhotoClaire? = null,
    val voix: VoixOuverte? = null,
    val taille: Long = 0L,
    val sondage: SondageUi? = null,
    /** Nombre de modifications ; > 0 : mention « modifié ». */
    val revision: Int = 0,
    val modifieApresLecture: Boolean = false,
    /** Encore modifiable par moi maintenant. */
    val modifiable: Boolean = false,
    /** Autocollant, montré directement et sans bulle. */
    val autocollant: ContenuTexte.Autocollant? = null,
    /** Fige « le tri » (captures). */
    val etapeTri: Float? = null,
)

class ActionsCercle(
    val ouvrir: (String) -> Unit = {},
    val pleinEcran: (String) -> Unit = {},
    val sauter: (String, Float) -> Unit = { _, _ -> },
    val voter: (String, Int) -> Unit = { _, _ -> },
    val clore: (String) -> Unit = {},
    /** Appui long sur un de mes textes récents. */
    val modifier: (String) -> Unit = {},
)

/** Ajoute aux portraits connus ceux des membres qui ne sont pas mes contacts (reçus scellés dans le Cercle). */
@Composable
fun AvecPortraits(circles: List<Circle>, content: @Composable () -> Unit) {
    val base = LocalPortraits.current
    val tous = remember(base, circles) {
        buildMap {
            for (c in circles) for (m in c.roster.values) if (m.handle.isNotBlank() && m.animal.isNotBlank()) put(clePortrait(m.handle), m.animal)
            putAll(base)
        }
    }
    CompositionLocalProvider(LocalPortraits provides tous, content = content)
}

/** Image du Cercle : un animal parisien tiré de son identifiant, le même chez tous les membres ; rien n'est envoyé. */
@Composable
fun PortraitCercle(id: String, nom: String, hauteur: Dp, allumee: Boolean = false) {
    val context = LocalContext.current
    val code = remember(id) {
        val paris = Portraits.catalogue(context).filter { it.tenue == "paris" }.map { it.code }.sorted()
        if (paris.isEmpty()) null else paris[(id.hashCode() and 0x7fffffff) % paris.size]
    }
    FenetreRoyale(code, nom, teinteCercle(id), hauteur, Modifier.clearAndSetSemantics {}, allumee = allumee)
}

// ------------------------------------------------------------------------------------------------- En-tête

/** [onAppel] null : pas de bouton (l'appel de groupe n'est pas encore branché). */
@Composable
fun CercleEnTete(id: String, nom: String, detail: String, alerte: Boolean, onBack: () -> Unit, onInfos: () -> Unit, onAppel: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth()
            .background(Brush.verticalGradient(0f to Color(0xF2080C18), 0.7f to Color(0xB3080C18), 1f to Color(0x00080C18)))
            .statusBarsPadding().padding(start = 3.dp, end = 13.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoundIconButton(TIcons.Back, stringResource(R.string.retour), onClick = onBack)
        Row(
            Modifier.weight(1f).clip(RoundedCornerShape(21.dp)).clickable(role = Role.Button, onClickLabel = stringResource(R.string.cr_infos), onClick = onInfos),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PortraitCercle(id, nom, 50.dp)
            Column(Modifier.weight(1f).padding(vertical = 3.dp)) {
                Text(nom, style = TType.T26.copy(fontSize = 28.sp, lineHeight = 31.sp), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (alerte) TIcon(TIcons.Alert, tint = TColors.Or, size = 14.dp, stroke = 1.8f)
                    Text(detail, style = TType.T13.copy(color = if (alerte) TColors.Or else TColors.Texte2), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (onAppel != null) VerreRond(48.dp, stringResource(R.string.cr_appeler), onAppel) { TIcon(B1Icons.Phone, tint = TColors.Texte, size = 22.dp, stroke = 1.7f) }
    }
}

// ------------------------------------------------------------------------------------------------- Conversation

@Composable
fun CercleConversationView(
    entete: @Composable () -> Unit,
    /** Alertes de sécurité du Cercle ; un toucher ouvre les infos. */
    alertes: List<String>,
    onInfos: () -> Unit,
    dayLine: String,
    messages: List<MessageCercleUi>,
    listState: LazyListState,
    actions: ActionsCercle,
    /** Va au premier message non ouvert qui me cite ; null : aucun hors de l'écran. */
    onVoirMention: (() -> Unit)? = null,
    bas: @Composable ColumnScope.() -> Unit,
) {
    SuivreLeBas(messages.size, messages.lastOrNull()?.moi == true, listState)
    var menu by remember { mutableStateOf<String?>(null) }
    BackHandler(menu != null) { menu = null }
    Column(Modifier.fillMaxSize()) {
        entete()
        if (alertes.isNotEmpty()) {
            GlassCard(Modifier.fillMaxWidth().padding(horizontal = 13.dp), selected = true, padding = 12.dp, onClick = onInfos) {
                alertes.forEach { AlerteCercle(it) }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                Modifier.fillMaxSize(), state = listState,
                contentPadding = PaddingValues(start = 13.dp, end = 13.dp, top = 8.dp, bottom = 13.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item(key = "jour") {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(dayLine, style = TType.T11.copy(letterSpacing = 0.6.sp, fontWeight = FontWeight.Medium), textAlign = TextAlign.Center)
                        if (messages.isEmpty()) Text(stringResource(R.string.cr_vide), style = TType.Body, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 34.dp, start = 21.dp, end = 21.dp))
                    }
                }
                items(messages, key = { it.id }) { m ->
                    CompositionLocalProvider(LocalAppuiLong provides if (m.modifiable) ({ menu = if (menu == m.id) null else m.id }) else null) {
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
                            if (m.modifiable && menu == m.id) BoutonModifier({ menu = null; actions.modifier(m.id) }, Modifier.padding(bottom = 5.dp))
                            LigneMessage(m, actions)
                        }
                    }
                }
            }
            if (onVoirMention != null) {
                Row(
                    Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp).heightIn(min = 48.dp).glass(24.dp, fill = Color(0xF0101728), edge = TColors.Lueur.copy(alpha = 0.45f))
                        .clickable(role = Role.Button, onClick = onVoirMention).padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) { Text("@  " + stringResource(R.string.cr_cite), style = TType.Label.copy(color = TColors.Lueur)) }
            }
        }
        bas()
    }
}

@Composable
internal fun AlerteCercle(texte: String) {
    Row(Modifier.padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        TIcon(TIcons.Alert, tint = TColors.Or, size = 18.dp)
        Text(texte, style = TType.Small.copy(color = TColors.Or), modifier = Modifier.weight(1f))
    }
}

@Composable
private fun LigneMessage(m: MessageCercleUi, a: ActionsCercle) {
    if (m.genre == GenreCercle.Systeme) {
        Text(
            m.clair.orEmpty(), style = TType.T13.copy(color = TColors.Texte2), textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 21.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xA60B1120)).padding(horizontal = 13.dp, vertical = 7.dp),
        )
        return
    }
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = if (m.moi) Alignment.CenterEnd else Alignment.CenterStart) {
        Row(
            Modifier.widthIn(max = maxOf(maxWidth * 0.88f, minOf(maxWidth, 300.dp))),
            verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Le nom est lu dans la bulle ; la fenêtre allumée y est dite « à ouvrir ».
            if (!m.moi) Box(Modifier.clearAndSetSemantics {}) { Avatar(m.nom, m.teinte, size = 32.dp, allumee = m.attend) }
            if (m.autocollant?.connu == true) {
                Column(Modifier.weight(1f, fill = false), horizontalAlignment = if (m.moi) Alignment.End else Alignment.Start) {
                    // Sans bulle : le nom garde un fond pour rester lisible devant les façades.
                    Box(Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xA60B1120)).padding(horizontal = 9.dp, vertical = 3.dp)) { Auteur(m) }
                    AutocollantMessage(m.autocollant.code, null, null)
                }
            } else BulleCercle(m, a, Modifier.weight(1f, fill = false))
        }
    }
}

@Composable
private fun BulleCercle(m: MessageCercleUi, a: ActionsCercle, modifier: Modifier) {
    // Le vocal et le sondage ont leurs propres boutons ; la bulle entière s'ouvre pour le reste.
    val entiere = m.genre != GenreCercle.Vocal && m.genre != GenreCercle.Sondage && m.emojis == null && m.autocollant == null
    val permanent = m.photoSimple != null || (m.clair != null && m.secondes < 0)
    val click: (() -> Unit)? = if (entiere && m.peutOuvrir && !(permanent && m.genre == GenreCercle.Texte)) ({ a.ouvrir(m.id) }) else null
    val label = when {
        m.photoSimple != null -> stringResource(R.string.cr_plein_ecran)
        m.clair != null || m.photo != null -> stringResource(R.string.rebrouiller)
        else -> stringResource(R.string.cr_ouvrir)
    }
    Bulle(m.moi, modifier, padding = PaddingValues(horizontal = 14.dp, vertical = 10.dp), onClick = click, clickLabel = label, dense = true, longLabel = stringResource(R.string.modifier_message)) {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            if (m.genre != GenreCercle.Sondage) Auteur(m)
            if (m.cite) Text("@ " + stringResource(R.string.cr_cite), style = TType.T13.copy(color = TColors.Lueur, fontWeight = FontWeight.SemiBold))
            when {
                m.autocollant != null -> AutocollantInconnu()
                m.emojis != null -> EmojiOnlyView(m.emojis)
                m.genre == GenreCercle.Photo || m.genre == GenreCercle.Video -> PhotoCercle(m)
                m.genre == GenreCercle.Vocal -> Vocal(m, a)
                m.genre == GenreCercle.Fichier -> Fichier(m)
                m.genre == GenreCercle.Sondage -> m.sondage?.let { Sondage(m, it, a) }
                else -> TriTexte(m.cipher, m.clair, Modifier.widthIn(max = 252.dp).fillMaxWidth(), BulleTexte, m.etapeTri, m.mentions)
            }
            if (m.revision > 0) MentionModifie(m.modifieApresLecture)
            legende(m)?.let { Text(it, style = TType.T13.copy(color = if (m.attend) TColors.LueurClaire else TColors.Texte2)) }
            if (m.photo != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(21.dp)) {
                    LinkButton(stringResource(R.string.cr_plein_ecran)) { a.pleinEcran(m.id) }
                    LinkButton(stringResource(R.string.rebrouiller)) { a.ouvrir(m.id) }
                }
            }
        }
    }
}

/** Nom et heure ; pour mes messages, l'heure seule. */
@Composable
private fun Auteur(m: MessageCercleUi) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!m.moi) Text(m.nom, style = TType.T13.copy(color = TColors.Ivoire, fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false).alignByBaseline())
        Text(b1hhmm(m.sentAt), style = MetaStyle, modifier = Modifier.alignByBaseline())
    }
}

/** Ce qu'on peut faire du message maintenant, en une ligne. */
@Composable
private fun legende(m: MessageCercleUi): String? {
    val reste = m.photo?.secondes ?: m.voix?.secondes ?: m.secondes.takeIf { m.clair != null && it >= 0 }
    return when {
        m.genre == GenreCercle.Sondage || m.autocollant != null -> null
        reste != null -> stringResource(R.string.cr_referme, reste)
        m.voix != null || m.clair != null || m.photoSimple != null -> null
        m.emojis != null -> if (m.mode.singleView) m.mode.b1Label else null
        m.ouvert && m.mode.singleView && !m.peutOuvrir -> stringResource(R.string.eclair_deja_vu)
        !m.peutOuvrir -> m.mode.b1Label
        m.genre == GenreCercle.Vocal -> if (m.mode.singleView) m.mode.b1Label else if (m.attend) stringResource(R.string.cr_a_ecouter) else null
        m.ouvert -> stringResource(R.string.cr_rouvrir)
        else -> stringResource(R.string.cr_ouvrir) + " · " + m.mode.b1Label
    }
}

private val TeintesPieces = listOf(0xFF24324F, 0xFF33476B, 0xFF1B2740, 0xFF5B5148, 0xFF8A6E4C, 0xFF3E4C63, 0xFF2B3A55, 0xFFB08A55).map { Color(it) }

/** Photo encore scellée : vingt pièces mélangées, teintées par le CHIFFRÉ seul (rien ne vient de la vraie photo). */
private fun Modifier.piecesMelangees(cipher: ByteArray): Modifier = drawBehind {
    val l = size.width / 5
    val h = size.height / 4
    fun octet(i: Int) = if (cipher.isEmpty()) i * 37 and 0xFF else cipher[(i * 11 + 5) % cipher.size].toInt() and 0xFF
    drawRect(Color(0xFF111829))
    for (i in 0 until 20) {
        val coin = Offset(i % 5 * l, i / 5 * h)
        val a = TeintesPieces[octet(i) and 7]
        val b = TeintesPieces[octet(i) shr 3 and 7]
        val sens = octet(i + 20)
        val fin = if (sens and 1 == 0) Offset(coin.x + l, coin.y + h) else Offset(coin.x + (if (sens and 2 == 0) 0f else l), coin.y + h)
        drawRect(Brush.linearGradient(listOf(a, b), start = coin, end = fin), coin, Size(l, h))
        // Un trait clair ou une fenêtre allumée, à une place tirée du chiffré.
        val x = coin.x + l * (0.12f + 0.6f * octet(i + 40) / 255f)
        val y = coin.y + h * (0.12f + 0.5f * octet(i + 60) / 255f)
        if (sens and 4 == 0) drawRect(Color(0xCCF2CE86), Offset(x, y), Size(l * 0.12f, h * 0.22f))
        else drawLine(Color(0x40D6E0F0), Offset(coin.x, y), Offset(coin.x + l, y + h * 0.25f), 1.5.dp.toPx())
        drawRect(Color(0xCC0A0F1C), coin, Size(l, h), style = Stroke(1.dp.toPx()))
    }
}

@Composable
private fun PhotoCercle(m: MessageCercleUi) {
    val photo = stringResource(R.string.photo)
    val cadre = Modifier.widthIn(max = 230.dp).fillMaxWidth()
    val p = m.photo
    when {
        m.photoSimple != null -> PhotoOuverte(m.photoSimple, m.cipher)
        p != null -> PuzzleCanvas(p.moteur, p, cadre.aspectRatio(p.ratio).clip(RoundedCornerShape(14.dp)).semantics { contentDescription = photo })
        else -> Box(cadre.aspectRatio(230f / 150f).clip(RoundedCornerShape(14.dp)).piecesMelangees(m.cipher)) {
            Sceau(if (m.genre == GenreCercle.Photo) photo else stringResource(R.string.video), Modifier.align(Alignment.BottomStart).padding(8.dp))
        }
    }
}

@Composable
private fun Fichier(m: MessageCercleUi) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
        TIcon(TIcons.File, tint = TColors.Or2, size = 22.dp)
        Box(Modifier.weight(1f, fill = false).widthIn(max = 130.dp).fillMaxWidth().height(34.dp).clip(RoundedCornerShape(8.dp)).fichierScelle(m.cipher, m.moi))
        if (m.taille > 0) Text(MediaPrep.humanSize(m.taille), style = MetaStyle)
    }
}

@Composable
private fun Vocal(m: MessageCercleUi, a: ActionsCercle) {
    val v = m.voix
    val lit = v != null && !v.enPause
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (m.peutOuvrir || v != null) {
            val nom = stringResource(if (v == null) R.string.b1_ecouter else if (v.enPause) R.string.voc_reprendre else R.string.voc_pause)
            VerreRond(48.dp, nom, { a.ouvrir(m.id) }) {
                if (lit) TIcon("M9 6v12M15 6v12", tint = TColors.Ivoire, size = 22.dp, stroke = 2f) else TIcon(TIcons.Play, tint = TColors.Ivoire, size = 20.dp, stroke = 1.7f)
            }
        }
        // Sauter dans le vocal : jamais dans un Éclair (une seule écoute).
        val saut = v != null && !m.mode.singleView
        val position = stringResource(R.string.cr_position)
        VoiceBars(
            m.cipher,
            Modifier.weight(1f, fill = false).widthIn(max = 140.dp).fillMaxWidth()
                .then(
                    if (saut) Modifier.pointerInput(m.id) { detectTapGestures { p -> a.sauter(m.id, p.x / size.width) } }.semantics {
                        contentDescription = position
                        progressBarRangeInfo = ProgressBarRangeInfo(v.avance, 0f..1f)
                        setProgress { a.sauter(m.id, it); true }
                    } else Modifier,
                ),
            lu = v?.avance ?: 0f,
        )
        voiceSeconds(m.taille)?.let { Text(RetractionRule.formatCountdown(it), style = TType.T13) }
    }
}

// ------------------------------------------------------------------------------------------------- Sondage

@Composable
private fun Sondage(m: MessageCercleUi, s: SondageUi, a: ActionsCercle) {
    var detail by remember(m.id) { mutableStateOf(false) }
    var confirmer by remember(m.id) { mutableStateOf(false) }
    val total = s.votes
    Column(Modifier.widthIn(max = 270.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Column {
            Text((if (m.moi) "" else m.nom + " · ") + stringResource(R.string.cr_sondage_titre), style = TType.T13)
            Text(s.question, style = TType.T16.copy(fontWeight = FontWeight.SemiBold, lineHeight = 22.sp))
        }
        s.choix.forEachIndexed { i, c ->
            Choix(c, total, mien = s.monChoix == i, actif = !s.clos, detail = detail) { a.voter(m.id, i) }
        }
        val suite = stringResource(if (s.clos) R.string.cr_clos else if (s.monChoix == null) R.string.cr_voter else R.string.cr_changer)
        Text(pluralStringResource(R.plurals.cr_votes, total, total) + ", " + suite, style = TType.T13)
        // La même ligne prévient que le vote est visible et montre qui a voté quoi.
        val voir = stringResource(if (detail) R.string.cr_masquer_votes else R.string.cr_voir_votes)
        Row(
            Modifier.fillMaxWidth().then(if (total > 0) Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClickLabel = voir) { detail = !detail }.heightIn(min = 48.dp) else Modifier),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(stringResource(R.string.cr_vote_visible), style = TType.T13, modifier = Modifier.weight(1f, fill = false))
            if (total > 0) TIcon(if (detail) "M6 15l6-6 6 6" else "M6 9l6 6 6-6", tint = TColors.Texte2, size = 16.dp, stroke = 1.8f)
        }
        if (s.auteur && !s.clos) LinkButton(stringResource(if (confirmer) R.string.cr_clore_confirmer else R.string.cr_clore), color = if (confirmer) TColors.DangerVif else TColors.Texte2) {
            if (confirmer) { confirmer = false; a.clore(m.id) } else confirmer = true
        }
    }
}

@Composable
private fun Choix(c: ChoixUi, total: Int, mien: Boolean, actif: Boolean, detail: Boolean, onClick: () -> Unit) {
    val part by animateFloatAsState(if (total == 0) 0f else c.votants.size / total.toFloat(), if (motionAllowed()) tween(500) else snap(), label = "votes")
    val forme = RoundedCornerShape(12.dp)
    val votes = pluralStringResource(R.plurals.cr_votes, c.votants.size, c.votants.size)
    val toucher = stringResource(if (mien) R.string.cr_retirer_vote else R.string.cr_voter)
    Column(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(forme)
            .drawBehind { drawRect(Color(0x38D0EC68), size = Size(size.width * part, size.height)) }
            .border(1.dp, if (mien) TColors.Lueur else Color(0x33D6E0F0), forme)
            .clickable(enabled = actif, role = Role.RadioButton, onClickLabel = toucher, onClick = onClick)
            .semantics { selected = mien }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(c.texte, style = TType.T16.copy(lineHeight = 21.sp), modifier = Modifier.weight(1f))
            Text("${c.votants.size}", style = TType.T16, modifier = Modifier.semantics { contentDescription = votes })
        }
        if (detail && c.votants.isNotEmpty()) Text(c.votants.joinToString(", "), style = TType.T13)
    }
}

/** Création d'un sondage, à la place de la barre de saisie. Défile si le clavier laisse peu de place. */
@Composable
fun SondageForm(question: String, choix: List<String>, envoi: Boolean, onQuestion: (String) -> Unit, onChoix: (Int, String) -> Unit, onAjouter: () -> Unit, onRetirer: (Int) -> Unit, onAnnuler: () -> Unit, onEnvoyer: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 13.dp, end = 13.dp, bottom = 13.dp).glass(fill = Color(0xF0101728)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.cr_sondage_titre), style = TType.T26, modifier = Modifier.semantics { heading() })
            TField(question, onQuestion, stringResource(R.string.cr_question), Modifier.fillMaxWidth(), maxLength = PollRules.QUESTION_MAX)
            choix.forEachIndexed { i, c ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TField(c, { onChoix(i, it) }, stringResource(R.string.cr_choix_n, i + 1), Modifier.weight(1f), imeAction = if (i == choix.lastIndex) ImeAction.Done else ImeAction.Next, maxLength = PollRules.OPTION_MAX)
                    if (choix.size > PollRules.MIN_OPTIONS) RoundIconButton(TIcons.Close, stringResource(R.string.cr_retirer_choix, i + 1), tint = TColors.Texte2, iconSize = 18.dp) { onRetirer(i) }
                }
            }
            if (choix.size < PollRules.MAX_OPTIONS) LinkButton(stringResource(R.string.cr_ajouter_choix), color = TColors.Lueur, onClick = onAjouter)
            Text(stringResource(R.string.cr_vote_visible), style = TType.T13)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostButton(stringResource(R.string.annuler), Modifier.weight(1f), onClick = onAnnuler)
            JadeButton(stringResource(R.string.cr_envoyer), Modifier.weight(1f), enabled = !envoi && PollRules.clean(question, choix) != null, onClick = onEnvoyer)
        }
    }
}

// ------------------------------------------------------------------------------------------------- Mentions

/** Mention en cours de frappe dans le champ (sans dépendance Android, testé : SaisieMentionTest). */
object SaisieMention {
    private val DEBUT = Regex("(?<![\\p{L}\\p{N}_@])@([A-Za-z0-9_]{0,20})$")

    /** Ce qui suit le @ juste avant le curseur ; null si aucune mention n'est en cours. */
    fun cherche(t: TextFieldValue): String? = if (!t.selection.collapsed) null else DEBUT.find(t.text.substring(0, t.selection.start))?.groupValues?.get(1)

    fun choix(debut: String, handles: Map<String, String>): List<Pair<String, String>> =
        handles.entries.filter { it.value.startsWith(debut, ignoreCase = true) }.map { it.key to it.value }.sortedBy { it.second.lowercase() }

    /** Remplace la mention en cours par le pseudo choisi, suivi d'une espace. */
    fun inserer(t: TextFieldValue, handle: String): TextFieldValue {
        val fin = t.selection.start
        val debut = DEBUT.find(t.text.substring(0, fin))?.range?.first ?: fin
        val mot = "@$handle "
        return TextFieldValue(t.text.substring(0, debut) + mot + t.text.substring(fin).trimStart(' '), TextRange(debut + mot.length))
    }

    /** Bouton « Mention » : pose un @ au curseur, détaché du mot précédent. */
    fun ouvrir(t: TextFieldValue): TextFieldValue {
        if (cherche(t) != null) return t
        val i = t.selection.end
        val avant = t.text.substring(0, i)
        val mot = if (avant.isEmpty() || avant.last().isWhitespace()) "@" else " @"
        return TextFieldValue(avant + mot + t.text.substring(i), TextRange(i + mot.length))
    }
}

/** Membres proposés après un @ : uid et pseudo. */
@Composable
fun ListeMentions(membres: List<Pair<String, String>>, onChoisir: (String) -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(start = 13.dp, end = 13.dp, bottom = 8.dp).glass(fill = Color(0xF0101728)).heightIn(max = 208.dp).verticalScroll(rememberScrollState()).padding(vertical = 5.dp),
    ) {
        membres.forEach { (uid, handle) ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button) { onChoisir(handle) }.padding(horizontal = 14.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(Modifier.clearAndSetSemantics {}) { Avatar(handle, teinteCercle(uid), size = 34.dp) }
                Text("@$handle", style = TType.T16, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------- Bouton « + »

/** Choix du bouton « + ». Pas de position : son moteur est fait pour les conversations à deux (docs/SECURITE.md § 22.2). */
@Composable
fun PanneauPlus(
    onPhoto: () -> Unit, onVocal: () -> Unit, onSondage: () -> Unit, onMention: () -> Unit, onAutocollant: () -> Unit, onVideo: () -> Unit, onFichier: () -> Unit,
) {
    val choix = listOf(
        stringResource(R.string.photo) to onPhoto,
        stringResource(R.string.cr_vocal) to onVocal,
        stringResource(R.string.cr_sondage) to onSondage,
        stringResource(R.string.cr_mention) to onMention,
        stringResource(R.string.autocollant) to onAutocollant,
        stringResource(R.string.video) to onVideo,
        stringResource(R.string.fichier) to onFichier,
    )
    BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 13.dp, end = 13.dp, bottom = 8.dp).glass(20.dp).padding(12.dp)) {
        val colonnes = (maxWidth / (72.dp * LocalDensity.current.fontScale)).toInt().coerceIn(2, 4)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            choix.chunked(colonnes).forEach { ligne ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ligne.forEach { (nom, action) ->
                        Box(
                            Modifier.weight(1f).heightIn(min = 64.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xBD090F1D)).border(1.dp, Color(0x24D6E0F0), RoundedCornerShape(14.dp))
                                .clickable(role = Role.Button, onClick = action).padding(horizontal = 2.dp, vertical = 4.dp),
                            contentAlignment = Alignment.Center,
                        ) { Text(nom, style = TType.T13.copy(color = TColors.Texte, fontSize = if (nom.length > 10) 12.sp else 13.sp), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                    repeat(colonnes - ligne.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}
