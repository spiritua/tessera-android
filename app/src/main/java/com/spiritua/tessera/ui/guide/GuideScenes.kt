package com.spiritua.tessera.ui.guide

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.spiritua.tessera.R
import com.spiritua.tessera.data.Kind
import com.spiritua.tessera.domain.ReadMode
import com.spiritua.tessera.domain.RetractionRule
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.ChampEtat
import com.spiritua.tessera.ui.components.Flight
import com.spiritua.tessera.ui.components.JadeButton
import com.spiritua.tessera.ui.components.LucioleFlightLayer
import com.spiritua.tessera.ui.components.NavCapsule
import com.spiritua.tessera.ui.components.TopBar
import com.spiritua.tessera.ui.emoji.EmojiCatalog
import com.spiritua.tessera.ui.emoji.EmojiPicker
import com.spiritua.tessera.ui.emoji.rememberEmojiCatalog
import com.spiritua.tessera.ui.screens.AttachAction
import com.spiritua.tessera.ui.screens.ComposerBar
import com.spiritua.tessera.ui.screens.ConvRowUi
import com.spiritua.tessera.ui.screens.ConversationHeader
import com.spiritua.tessera.ui.screens.ConversationListView
import com.spiritua.tessera.ui.screens.ConversationView
import com.spiritua.tessera.ui.screens.CountdownRing
import com.spiritua.tessera.ui.screens.MessageUi
import com.spiritua.tessera.ui.screens.PinView
import com.spiritua.tessera.ui.screens.PreviewKind
import com.spiritua.tessera.ui.screens.ProcheUi
import com.spiritua.tessera.ui.screens.RecordingBar
import com.spiritua.tessera.ui.screens.RetractOverlay
import com.spiritua.tessera.ui.screens.SignupView
import com.spiritua.tessera.ui.screens.SwarmUi
import com.spiritua.tessera.ui.screens.b1Label
import com.spiritua.tessera.ui.screens.dayLine
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import java.util.Calendar
import kotlin.random.Random

// =====================================================================================================
// Écrans des démonstrations (1/2) : vrais composants de l'appli alimentés par des données d'exemple.
// Données des maquettes (Camille, Léa, les Batignolles) ; aucune donnée réelle.
// =====================================================================================================

internal object Demo {
    /** Instant du 23 décembre 2026 (heure locale), comme les planches. */
    fun at(h: Int, m: Int, s: Int = 0): Long = Calendar.getInstance().apply {
        set(2026, Calendar.DECEMBER, 23, h, m, s); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    fun chiffre(seed: Int, n: Int): ByteArray = Random(seed).nextBytes(n)

    val LEA = Color(0xFF5A7356)
    val MAMAN = Color(0xFF7A5A50)
    val INES = Color(0xFF465A80)
    val HUGO = Color(0xFF6E567A)
    val THEO = Color(0xFF4E6070)
}

/** Texte saisi progressivement : [full] tapé à partir de [fromMs], [msParLettre] par caractère. */
fun saisie(full: String, t: StepTime, fromMs: Float, msParLettre: Float = 55f): String {
    if (t.ms < fromMs) return ""
    val n = ((t.ms - fromMs) / msParLettre).toInt() + 1
    return full.take(n.coerceAtMost(full.length))
}

// ------------------------------------------------------------------------------------------------- 1. Compte

@Composable
fun EcranInscription(handle: String, email: String, password: String, consent: Boolean) {
    val pseudoOk = handle.length >= 3
    val mailOk = email.contains('@') && email.substringAfter('@').contains('.')
    SignupView(
        handle = handle, onHandle = {}, handleEtat = if (pseudoOk) ChampEtat.Ok else ChampEtat.Repos,
        handleHelp = stringResource(R.string.np_pseudo_valide),
        email = email, onEmail = {}, emailEtat = if (mailOk) ChampEtat.Ok else ChampEtat.Repos,
        emailHelp = if (mailOk) stringResource(R.string.np_adresse_valide) else null,
        suggestionDomain = null, onSuggestion = {},
        password = password, onPassword = {}, score = (password.length / 4).coerceAtMost(4),
        passwordHelp = if (password.length >= 12) stringResource(R.string.solide) else null, passwordError = false,
        consent = consent, onConsent = {}, onTerms = {}, onPrivacy = {},
        blocker = null, error = null, busy = false, ready = pseudoOk && mailOk && password.length >= 12 && consent,
        onSubmit = {}, onBack = {}, onLogin = {},
    )
}

@Composable
fun EcranCode(saisis: Int, bio: Boolean, setup: Boolean = true) {
    PinView(
        title = stringResource(if (setup) R.string.np_code_titre else R.string.np_coffre_scelle),
        subtitle = stringResource(if (setup) R.string.np_code_sous_titre else R.string.np_etape1_empreinte),
        stepLabel = setup, entryLength = saisis, message = null,
        hint = if (setup) stringResource(R.string.np_code_conseil) else null,
        showBioToggle = setup, bioToggle = bio, onBioToggle = {}, bioKey = !setup, bioPassed = false,
        onDigit = {}, onDelete = {}, onBio = {}, canSubmit = setup && saisis >= 6,
        submitLabel = stringResource(R.string.continuer), onSubmit = {},
    )
}

/** Touches du clavier du code (repère téléphone), relevées sur la planche 05. */
object ClavierCode {
    private val colonnes = floatArrayOf(83f, 206f, 330f)
    private val lignes = floatArrayOf(588f, 678f, 766f, 856f)
    fun touche(c: Char): Offset = when (c) {
        '0' -> Offset(colonnes[1], lignes[3])
        in '1'..'9' -> { val i = c - '1'; Offset(colonnes[i % 3], lignes[i / 3]) }
        'b' -> Offset(colonnes[0], lignes[3]) // empreinte
        else -> Offset(colonnes[2], lignes[3]) // effacer
    }
}

// ------------------------------------------------------------------------------------------------- Conversations

private fun rangs() = listOf(
    ConvRowUi("lea", "Léa Martin", Demo.LEA, "", PreviewKind.Scelle, "22:41", true),
    ConvRowUi("bat", "Les Batignolles", Demo.HUGO, "", PreviewKind.Simple, "21:58", false),
    ConvRowUi("maman", "Maman", Demo.MAMAN, "", PreviewKind.Vocal, "20:15", false),
    ConvRowUi("ines", "Inès Benali", Demo.INES, "", PreviewKind.Simple, "Hier", false),
)

@Composable
fun EcranConversations() {
    val scelle = stringResource(R.string.notif_new_message)
    val rows = rangs().mapIndexed { i, r ->
        ConvRowUi(
            r.id, r.name, r.color,
            when (i) {
                0 -> scelle
                1 -> stringResource(R.string.guide_ex_reaction)
                2 -> stringResource(R.string.guide_ex_vocal)
                else -> stringResource(R.string.guide_ex_lu)
            },
            r.kind, r.time, r.unread,
        )
    }
    Box(Modifier.fillMaxSize()) {
        Backdrop {
            ConversationListView(
                greeting = stringResource(R.string.guide_ex_bonsoir),
                dateLine = stringResource(R.string.guide_ex_date),
                meInitial = "C",
                query = "", onQuery = {},
                proches = listOf(
                    ProcheUi("lea", "Léa", Demo.LEA, true),
                    ProcheUi("maman", "Maman", Demo.MAMAN, false),
                    ProcheUi("ines", "Inès", Demo.INES, false),
                    ProcheUi("hugo", "Hugo", Demo.HUGO, false),
                ),
                showAdd = true, onAdd = {}, onProche = {},
                rows = rows,
                onRow = {}, onProfile = {},
                endLine = stringResource(R.string.guide_ex_fin_liste),
                swarm = SwarmUi("Léa", 5),
            )
        }
        NavCapsule(current = "messages", onTab = {}, onSeal = {}, modifier = Modifier.align(Alignment.BottomCenter))
    }
}

/** Messages de la conversation avec Léa (les plus anciens d'abord). */
fun messagesLea(): List<MessageUi> = listOf(
    MessageUi("m1", false, Kind.TEXT, ReadMode.MURMURE, Demo.at(22, 38), cipher = Demo.chiffre(1, 120), canOpen = true),
    MessageUi("m2", false, Kind.TEXT, ReadMode.MURMURE, Demo.at(22, 41), opened = true, cipher = Demo.chiffre(2, 90), canOpen = true),
    MessageUi("m3", true, Kind.TEXT, ReadMode.MURMURE, Demo.at(22, 43), openedByPeer = true, cipher = Demo.chiffre(3, 70)),
)

/** Ce que montre la barre du bas d'une conversation de démonstration. */
sealed interface Bas {
    data class Composeur(val draft: String = "", val mode: ReadMode = ReadMode.MURMURE, val emojis: Boolean = false, val pieces: Boolean = false) : Bas
    data class Enregistrement(val secondes: Int, val niveau: Float) : Bas
}

/**
 * Conversation de démonstration : en-tête, messages, barre du bas, vol de la luciole ([vol] : id du message
 * qui part, [volMs] : temps du vol) et retrait ([retrait] : message choisi, [maintenant] : heure affichée).
 */
@Composable
fun EcranConversation(
    messages: List<MessageUi>,
    maintenant: Long,
    bas: Bas = Bas.Composeur(),
    titre: String = "Léa Martin",
    couleur: Color = Demo.LEA,
    scellage: String? = null,
    volMs: Float? = null,
    retrait: MessageUi? = null,
    luVisible: Boolean = true,
) {
    val bornes = remember { mutableStateMapOf<String, Rect>() }
    val repere = LocalReperePhone.current
    val density = LocalDensity.current.density
    val peer = titre.substringBefore(' ')
    Backdrop(lune = false) {
        ConversationView(
            header = {
                ConversationHeader(
                    title = titre, color = couleur, sealed = true, alert = null, hint = null,
                    onBack = {}, onContact = {}, onCall = {}, onChallenge = null,
                )
            },
            banner = null, dayLine = dayLine(messages, maintenant), messages = messages, now = maintenant,
            readVisible = luVisible, sealingId = scellage, listState = rememberLazyListState(),
            onOpen = {}, onSentTap = {}, onBubbleBounds = { id, r -> bornes[id] = repere.versPhone(r) },
            blurred = retrait != null, hiddenId = retrait?.id,
        ) {
            when (bas) {
                is Bas.Composeur -> {
                    if (bas.emojis) {
                        // Le vrai sélecteur (emojis maison animés, jamais brouillés).
                        EmojiPicker(onPick = {}, modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp))
                    }
                    if (bas.pieces) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                            AttachAction(com.spiritua.tessera.ui.components.TIcons.Image, stringResource(R.string.galerie)) {}
                            AttachAction(com.spiritua.tessera.ui.components.TIcons.Camera, stringResource(R.string.photo)) {}
                            AttachAction(com.spiritua.tessera.ui.components.TIcons.Play, stringResource(R.string.video)) {}
                            AttachAction(com.spiritua.tessera.ui.components.TIcons.Video, stringResource(R.string.filmer)) {}
                            AttachAction(com.spiritua.tessera.ui.components.TIcons.File, stringResource(R.string.fichier)) {}
                        }
                    }
                    ComposerBar(
                        draft = bas.draft, onDraft = {}, placeholder = stringResource(R.string.b1_message_scelle),
                        onAttach = {}, onEmoji = {}, ready = bas.draft.isNotBlank(), onSend = {},
                        micEnabled = true, onMic = {}, modeLabel = bas.mode.b1Label, onMode = {},
                    )
                }
                is Bas.Enregistrement -> RecordingBar(
                    bas.niveau, stringResource(R.string.vocal_1_00_enregistre_memoire, RetractionRule.formatCountdown(bas.secondes)),
                ) {}
            }
        }
        if (scellage != null && volMs != null) {
            val b = bornes[scellage]
            // Image figée à volMs : un identifiant par instant (LucioleFlightLayer mémorise le temps par vol).
            LucioleFlightLayer(
                b?.let { Flight(1_000L + volMs.toLong(), Offset(it.left + it.width * 0.15f, it.top + 4f * density), golden = false) },
                onDone = {}, frameMs = volMs, modifier = Modifier.fillMaxSize(),
            )
        }
        if (retrait != null) {
            RetractOverlay(
                message = retrait, bounds = bornes[retrait.id], now = maintenant, peerName = peer,
                onReply = {}, onReact = {}, onRetract = {}, onKeep = {},
            )
        }
    }
}

// ------------------------------------------------------------------------------------------------- 4. Ouverture d'une photo

/**
 * Ouverture d'un contenu scellé (comme OpenMessageScreen) : pièces brouillées (motif tiré du chiffré), puis
 * pièces qui se posent ([assemblage] 0..1), révélation sous le doigt ([doigt] en dp, repère téléphone), anneau
 * du temps restant ([secondes]) et rebrouillage ([rebrouille]).
 */
@Composable
fun EcranOuverture(
    assemblage: Float,
    doigt: Offset?,
    sousLeDoigt: Boolean,
    secondes: Int?,
    total: Int,
    rebrouille: Boolean = false,
    image: Int = R.drawable.guide_couv_04,
    rayon: Float = 62f,
) {
    val bmp = ImageBitmap.imageResource(image)
    val bruit = remember { Demo.chiffre(44, 512) }
    val statut = when {
        rebrouille -> stringResource(R.string.rebrouille_clair_ete_efface_memoire)
        assemblage <= 0f -> stringResource(R.string.pieces_chiffrees_bruit_vient_chiffre)
        assemblage < 1f -> stringResource(R.string.pieces_se_posent)
        sousLeDoigt -> stringResource(R.string.pose_doigt_pour_reveler_rebrouillage, secondes ?: total)
        else -> stringResource(R.string.rebrouillage_automatique_dans, secondes ?: total)
    }
    Backdrop {
        Column(Modifier.fillMaxSize()) {
            TopBar(stringResource(R.string.ouverture_2), stringResource(R.string.dechiffre_sur_telephone, "@lea.mtn", "22:44"), onBack = {}) {
                if (secondes != null && assemblage >= 1f && !rebrouille) CountdownRing(secondes, total)
            }
            Box(
                Modifier.padding(horizontal = 20.dp).fillMaxWidth().aspectRatio(0.8f).clip(RoundedCornerShape(22.dp))
                    .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(22.dp)).background(TColors.Nuit2),
            ) {
                // Position du doigt rapportée au cadre (20 dp de marge, sous la barre d'en-tête ~ 84 dp).
                Pieces(bmp, bruit, if (rebrouille) 0f else assemblage, doigt?.let { Offset(it.x - 20f, it.y - CADRE_HAUT) }, sousLeDoigt && !rebrouille, rayon)
            }
            Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
                Text(statut, style = TType.Body)
                Spacer(Modifier.height(14.dp))
                if (assemblage <= 0f || rebrouille) {
                    JadeButton(stringResource(if (rebrouille) R.string.rassembler_nouveau else R.string.rassembler_pieces), Modifier.fillMaxWidth(), enabled = !rebrouille) {}
                }
            }
        }
    }
}

/** Haut du cadre de l'image dans l'écran d'ouverture (dp, repère téléphone). */
const val CADRE_HAUT = 70f

/**
 * Le puzzle : 6 × 8 pièces. Fond : pièces verrouillées (bruit tiré du chiffré). Assemblage : les pièces claires
 * arrivent une à une à leur place. Révélation sous le doigt : l'image n'apparaît que dans le cercle.
 */
@Composable
private fun Pieces(bmp: ImageBitmap, bruit: ByteArray, assemblage: Float, doigt: Offset?, sousLeDoigt: Boolean, rayonDp: Float) {
    Canvas(Modifier.fillMaxSize()) {
        val cols = 6
        val rows = 8
        val cw = size.width / cols
        val ch = size.height / rows
        // Source : recadrage centré de l'illustration au format du cadre.
        val srcRatio = size.width / size.height
        val sh = bmp.height
        val sw = (sh * srcRatio).toInt().coerceAtMost(bmp.width)
        val sx = (bmp.width - sw) / 2
        val k = sw / size.width
        val forme = piece(cw, ch)
        fun bloc(c: Int, r: Int, alpha: Float) = drawImage(
            bmp,
            srcOffset = IntOffset(sx + (c * cw * k).toInt(), (r * ch * k).toInt()),
            srcSize = IntSize((cw * k).toInt(), (ch * k).toInt()),
            dstOffset = IntOffset.Zero, dstSize = IntSize(cw.toInt() + 1, ch.toInt() + 1),
            alpha = alpha,
        )
        // 1) Pièces verrouillées : bruit du chiffré, filet de pièce.
        var i = 0
        for (r in 0 until rows) for (c in 0 until cols) {
            val b = bruit[(i * 7 + 3) % bruit.size].toInt() and 0xFF
            i++
            translate(c * cw, r * ch) {
                drawRect(Color(0xFF2A3550), size = Size(cw, ch))
                drawRect(TColors.Ivoire.copy(alpha = 0.03f + 0.09f * b / 255f), size = Size(cw, ch))
                drawPath(forme, TColors.Ivoire.copy(alpha = 0.16f), style = Stroke(1f))
            }
        }
        if (sousLeDoigt && assemblage >= 1f) {
            // 2a) Révélation sous le doigt : l'image entière, seulement dans le cercle (au-dessus du doigt).
            val rayon = rayonDp.dp.toPx()
            val centre = doigt?.let { Offset(it.x * density, it.y * density - rayon * 0.6f) } ?: return@Canvas
            val cercle = Path().apply { addOval(androidx.compose.ui.geometry.Rect(centre, rayon)) }
            clipPath(cercle) {
                for (r in 0 until rows) for (c in 0 until cols) translate(c * cw, r * ch) { bloc(c, r, 1f) }
            }
            drawCircle(TColors.Halo.copy(alpha = 0.28f), rayon, centre, style = Stroke(2.dp.toPx()))
            return@Canvas
        }
        // 2b) Assemblage : chaque pièce claire arrive à son tour (ordre tiré du bruit) et se pose à sa place.
        i = 0
        for (r in 0 until rows) for (c in 0 until cols) {
            val b = bruit[(i * 7 + 3) % bruit.size].toInt() and 0xFF
            i++
            val ordre = (b % 48) / 48f
            val p = ((assemblage - ordre * 0.55f) / 0.45f).coerceIn(0f, 1f)
            if (p <= 0f) continue
            val e = StepTime.ease(p)
            val dest = Offset(c * cw, r * ch)
            val loin = Offset(((b % 13) - 6) * cw * 0.45f, ((b % 7) - 3) * ch * 0.6f - size.height * 0.12f)
            val pos = dest + loin * (1f - e)
            translate(pos.x, pos.y) {
                rotate(((b % 9) - 4) * 8f * (1f - e), pivot = Offset(cw / 2, ch / 2)) {
                    bloc(c, r, (0.3f + 0.7f * e))
                    drawPath(forme, TColors.Ivoire.copy(alpha = 0.18f * (1f - e) + 0.04f), style = Stroke(1f))
                }
            }
        }
    }
}

/** Contour de pièce de puzzle (tenons à droite et en bas, mortaises à gauche et en haut). */
private fun piece(w: Float, h: Float): Path = Path().apply {
    val t = minOf(w, h) * 0.16f
    moveTo(0f, 0f)
    lineTo(w * 0.38f, 0f); cubicTo(w * 0.38f, t, w * 0.62f, t, w * 0.62f, 0f); lineTo(w, 0f)
    lineTo(w, h * 0.38f); cubicTo(w + t, h * 0.38f, w + t, h * 0.62f, w, h * 0.62f); lineTo(w, h)
    lineTo(w * 0.62f, h); cubicTo(w * 0.62f, h + t, w * 0.38f, h + t, w * 0.38f, h); lineTo(0f, h)
    lineTo(0f, h * 0.62f); cubicTo(t, h * 0.62f, t, h * 0.38f, 0f, h * 0.38f); close()
}


/** Jetons des [n] premiers emojis rapides (brouillon de la démonstration). */
@Composable
fun jetonsEmojis(n: Int): String =
    if (n <= 0 || !rememberEmojiCatalog()) "" else EmojiCatalog.quick.take(n).joinToString(" ") { it.token }
