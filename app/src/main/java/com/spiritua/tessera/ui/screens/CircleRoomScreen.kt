package com.spiritua.tessera.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spiritua.tessera.R
import com.spiritua.tessera.audio.VoicePlayer
import com.spiritua.tessera.circles.Circle
import com.spiritua.tessera.circles.CircleEdits
import com.spiritua.tessera.circles.CircleEngine
import com.spiritua.tessera.circles.CircleMessage
import com.spiritua.tessera.circles.CircleMessageInfo
import com.spiritua.tessera.circles.MentionRules
import com.spiritua.tessera.circles.PollRules
import com.spiritua.tessera.data.Contact
import com.spiritua.tessera.data.DemoMedia
import com.spiritua.tessera.data.Kind
import com.spiritua.tessera.di.AppContainer
import com.spiritua.tessera.domain.Expiry
import com.spiritua.tessera.domain.ReadMode
import com.spiritua.tessera.domain.RetractionRule
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.lex.ShorthandEngine
import com.spiritua.tessera.media.MediaPrep
import com.spiritua.tessera.media.VoiceRecorder
import com.spiritua.tessera.messaging.ContenuTexte
import com.spiritua.tessera.messaging.Fonctions
import com.spiritua.tessera.messaging.Messenger
import com.spiritua.tessera.security.InputRules
import com.spiritua.tessera.transport.firebase.FirebaseErrors
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.Toits
import com.spiritua.tessera.ui.emoji.EmojiDraft
import com.spiritua.tessera.ui.emoji.EmojiPicker
import com.spiritua.tessera.ui.nuit.EnTeteRetour
import com.spiritua.tessera.ui.theme.Ambiance
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/** Alertes de sécurité d'un Cercle (AUD-03), montrées dans la conversation et dans les infos. */
internal fun alertesCercle(c: Circle, me: String, contacts: List<Contact>): List<String> = buildList {
    if (c.sr.isBlank() && c.owner != me) add(Tr.s(R.string.composition_non_signee_banniere))
    if (c.unsigned.isNotEmpty()) add(Tr.s(R.string.membres_non_signes_banniere, c.unsigned.joinToString(", ") { c.handleOf(it) }))
    c.members.filter { cleChangee(c, it, contacts) }.forEach { add(Tr.s(R.string.cle_change_ecriture_bloquee, c.handleOf(it))) }
}

internal fun cleChangee(c: Circle, uid: String, contacts: List<Contact>): Boolean =
    c.roster[uid]?.keyChanged == true || contacts.any { it.uid == uid && it.keyChanged }

/** Conversation d'un Cercle : l'écran principal. Composition, vérification, coffres et départ : CircleInfoScreen. */
@Composable
fun CircleRoomScreen(
    container: AppContainer,
    circleId: String,
    onBack: () -> Unit,
    onInfos: () -> Unit,
    onOpen: (String) -> Unit,
    /** Appeler le Cercle, ou rejoindre son appel ; null : bouton absent. */
    onAppel: (() -> Unit)? = null,
) {
    val engine = container.circles
    val circles by engine.store.circles.collectAsStateWithLifecycle()
    val tous by engine.store.messages.collectAsStateWithLifecycle()
    val votes by engine.store.pollEvents.collectAsStateWithLifecycle()
    val contacts by container.vault.contacts.collectAsStateWithLifecycle()
    val account by container.account.state.collectAsStateWithLifecycle()
    val c = circles.firstOrNull { it.id == circleId }
    if (c == null) {
        Backdrop { Column(Modifier.fillMaxSize()) { EnTeteRetour(stringResource(R.string.cercle), stringResource(R.string.tu_fais_plus_partie), onBack = onBack) } }
        return
    }
    val me = account.uid
    val messages = tous.filter { it.circleId == circleId }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val view = LocalView.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    var mode by remember { mutableStateOf(ReadMode.MURMURE) }
    var draft by remember { mutableStateOf(TextFieldValue()) }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var plus by remember { mutableStateOf(false) }
    var showEmoji by remember { mutableStateOf(false) }
    var stickers by remember { mutableStateOf(false) }
    // Modification d'un de mes messages : son texte est dans la barre de saisie, mon brouillon est mis de côté.
    var modif by remember(circleId) { mutableStateOf<String?>(null) }
    var brouillon by remember(circleId) { mutableStateOf<TextFieldValue?>(null) }
    val champ = remember { FocusRequester() }
    var sondage by remember { mutableStateOf(false) }
    var question by remember { mutableStateOf("") }
    val choix = remember { mutableStateListOf("", "") }
    var recording by remember { mutableStateOf(false) }
    var recSeconds by remember { mutableIntStateOf(0) }
    var recLevel by remember { mutableFloatStateOf(0f) }
    val recStop = remember { AtomicBoolean(false) }
    val recAnnule = remember { AtomicBoolean(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val abrege by produceState<ShorthandEngine?>(null) { value = runCatching { container.shorthand.get() }.getOrNull() }

    LaunchedEffect(circleId) {
        while (true) {
            delay(1000)
            now = System.currentTimeMillis()
            if (engine.store.messages.value.any { it.circleId == circleId && Expiry.isExpired(it.sentAt, now) }) engine.store.purgeExpired(now)
        }
    }
    // Arrivée d'un message : vibration douce, comme en conversation à deux.
    val recus = messages.count { it.from != me && !it.system }
    val avant = remember { intArrayOf(-1) }
    LaunchedEffect(recus) {
        if (avant[0] in 0 until recus) Ambiance.soft(view)
        avant[0] = recus
    }

    fun act(encours: String?, block: suspend () -> Result<*>, apres: () -> Unit = {}) {
        if (busy) return
        busy = true
        status = encours
        scope.launch {
            val r = block()
            busy = false
            if (r.isSuccess) { status = null; apres() } else status = FirebaseErrors.safe(r.exceptionOrNull(), Tr.s(R.string.envoi_impossible))
        }
    }
    fun envoyerPiece(kind: Kind, bytes: ByteArray, mime: String?, nom: String?) = act(Tr.s(R.string.chiffrement), {
        try { engine.sendMedia(circleId, kind, bytes, mime, nom, mode) { fait, total -> status = progressLabel(fait, total) } } finally { bytes.fill(0) }
    })
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        container.sessionLock.endExternal()
        if (uri != null) scope.launch {
            status = Tr.s(R.string.preparation_photo)
            val jpeg = withContext(Dispatchers.IO) {
                runCatching { MediaPrep.readUri(context, uri, 40 shl 20).bytes }.getOrNull()?.let { raw -> try { MediaPrep.compressImage(raw) } finally { raw.fill(0) } }
            }
            if (jpeg == null) status = Tr.s(R.string.image_illisible) else envoyerPiece(Kind.IMAGE, jpeg, "image/jpeg", null)
        }
    }
    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        container.sessionLock.endExternal()
        if (uri != null) act(null, {
            sendVideo(context, uri, { status = it }) { v -> engine.sendVideo(circleId, v, mode) { fait, total -> status = progressLabel(fait, total) } }
        })
    }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        container.sessionLock.endExternal()
        if (uri != null) scope.launch {
            status = Tr.s(R.string.lecture_fichier)
            withContext(Dispatchers.IO) { runCatching { MediaPrep.readUri(context, uri, Messenger.MAX_MEDIA_BYTES) } }.fold(
                { p -> envoyerPiece(Kind.FILE, p.bytes, p.mime, p.name) },
                { e -> status = if (e is MediaPrep.TooLargeException) e.message else Tr.s(R.string.fichier_illisible) },
            )
        }
    }
    fun enregistrer() {
        recStop.set(false); recAnnule.set(false)
        recording = true
        recSeconds = 0
        scope.launch {
            val pcm = runCatching { VoiceRecorder.record(recStop) { niveau, sec -> recLevel = niveau; recSeconds = sec } }.getOrNull()
            recording = false
            if (recAnnule.get()) { pcm?.fill(0); status = null; return@launch }
            if (pcm == null || pcm.size < VoicePlayer.RATE / 2) {
                pcm?.fill(0)
                status = Tr.s(if (pcm == null) R.string.micro_indisponible else R.string.vocal_trop_court)
                return@launch
            }
            val bytes = DemoMedia.shortsToBytes(pcm)
            pcm.fill(0)
            envoyerPiece(Kind.VOICE, bytes, "audio/pcm;rate=16000", null)
        }
    }
    val micro = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        container.sessionLock.endExternal()
        if (ok) enregistrer() else status = Tr.s(R.string.autorise_micro_pour_enregistrer_vocal)
    }
    fun vocal() {
        plus = false
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) enregistrer()
        else { container.sessionLock.beginExternal(); micro.launch(Manifest.permission.RECORD_AUDIO) }
    }
    fun fermerSondage() { sondage = false; question = ""; choix.clear(); choix.addAll(listOf("", "")) }
    // Retour pendant l'enregistrement : le vocal est abandonné, jamais envoyé.
    fun annulerModif() { modif = null; draft = brouillon ?: TextFieldValue(); brouillon = null; status = null }
    BackHandler(modif != null) { annulerModif() }
    BackHandler(plus || showEmoji || stickers) { plus = false; showEmoji = false; stickers = false }
    BackHandler(sondage) { fermerSondage() }
    BackHandler(recording) { recAnnule.set(true); recStop.set(true) }

    val porte = rememberPorte(account)
    val ouvertures = rememberOuverturesCercle(engine, circleId, account, listState, porte, onOpen) { status = it }

    fun commencerModif(id: String) {
        val m = engine.store.message(id) ?: return
        fun go() {
            scope.launch {
                val texte = (withContext(Dispatchers.Default) { engine.lire(id) }.getOrNull() as? ContenuTexte.Texte)?.texte?.let { EmojiDraft.decode(it) }
                if (texte == null) { status = Tr.s(R.string.dechiffrement_impossible); return@launch }
                if (modif == null) brouillon = draft
                modif = id
                status = null
                plus = false; showEmoji = false; stickers = false
                draft = TextFieldValue(texte, TextRange(texte.length))
                runCatching { champ.requestFocus() }
                keyboard?.show()
            }
        }
        // Texte déjà lisible à l'écran : pas de seconde empreinte. Sinon, même porte que pour le relire.
        if (ouvertures.textes[id]?.clair != null || ouvertures.emojis(m) != null) go()
        else porte { ok -> if (ok) go() else status = Tr.s(R.string.ouverture_annulee) }
    }
    val enModif = modif?.let { id -> messages.firstOrNull { it.id == id } }
    // Délai passé pendant la correction : le bandeau disparaît, le texte tapé reste.
    if (modif != null && !busy && (enModif == null || !CircleEdits.modifiable(enModif, me, now))) {
        LaunchedEffect(modif) { modif = null; brouillon = null; status = Tr.s(R.string.modification_impossible) }
    }
    val pseudos = remember(c, account.handle) { engine.mentionable(circleId) }
    val ui = remember(messages, votes, c) { messages.map { Triple(it, sondageUi(engine, c, it, me), noteSysteme(it)) } }
        .map { (m, s, note) -> messageUi(engine, c, m, me, s, note, ouvertures, pseudos, now) }
    val alertes = alertesCercle(c, me, contacts)
    val appel = appelsEnCours(container, listOf(c)) { _, video -> Tr.s(if (video) R.string.ag_en_cours_video else R.string.ag_en_cours) }[circleId]
    val visibles by remember { derivedStateOf { listState.layoutInfo.visibleItemsInfo.map { it.key }.toSet() } }
    val mention = ui.indexOfFirst { it.cite && it.attend }.takeIf { it >= 0 && ui[it].id !in visibles }
    val imeBas = WindowInsets.ime.getBottom(LocalDensity.current)

    AvecPortraits(listOf(c)) {
        Backdrop(toits = Toits.Conversation, lune = false) {
            CercleConversationView(
                entete = {
                    val n = pluralStringResource(R.plurals.n_members, c.members.size, c.members.size)
                    CercleEnTete(
                        c.id, c.name, if (account.simpleMode) n + " · " + stringResource(R.string.mode_simple) else n,
                        alerte = alertes.isNotEmpty(), onBack = onBack, onInfos = onInfos, onAppel = onAppel,
                    )
                    if (appel != null && onAppel != null) BandeauAppelEnCours(appel, onAppel, Modifier.padding(horizontal = 13.dp, vertical = 5.dp))
                },
                alertes = alertes,
                onInfos = onInfos,
                dayLine = dayLine(messages.maxOfOrNull { it.sentAt }, now),
                messages = ui,
                listState = listState,
                actions = ActionsCercle(
                    ouvrir = ouvertures.basculer,
                    pleinEcran = onOpen,
                    sauter = ouvertures.sauter,
                    voter = { id, i ->
                        // Toucher mon choix le retire, comme dans la démonstration.
                        val mien = ui.firstOrNull { it.id == id }?.sondage?.monChoix == i
                        act(Tr.s(R.string.scellement), { if (mien) engine.unvote(id) else engine.vote(id, i) })
                    },
                    clore = { id -> act(Tr.s(R.string.scellement), { engine.closePoll(id) }) },
                    modifier = { commencerModif(it) },
                ),
                onVoirMention = mention?.let { i -> { scope.launch { listState.animateScrollToItem(i + 1) } } },
            ) {
                status?.let {
                    Text(it, style = TType.Small.copy(color = TColors.Gold), modifier = Modifier.padding(horizontal = 21.dp, vertical = 4.dp).semantics { liveRegion = LiveRegionMode.Polite })
                }
                if (enModif != null || plus || sondage || recording) {
                    val modification = enModif != null
                    val anciens = remember(c, contacts, modification) { engine.pasAJour(circleId, if (modification) Fonctions.MODIFICATION else Fonctions.CONTENUS_CERCLE) }
                    if (anciens.isNotEmpty()) {
                        AvertissementVersion(stringResource(if (modification) R.string.version_ancienne_modif else R.string.version_ancienne_cercle, anciens.joinToString(", ")))
                    }
                }
                if (sondage) {
                    SondageForm(
                        question, choix, busy,
                        onQuestion = { question = it }, onChoix = { i, t -> choix[i] = t },
                        onAjouter = { if (choix.size < PollRules.MAX_OPTIONS) choix.add("") }, onRetirer = { choix.removeAt(it) },
                        onAnnuler = { fermerSondage() },
                        onEnvoyer = { val q = question; val o = choix.toList(); act(Tr.s(R.string.scellement), { engine.createPoll(circleId, q, o) }) { fermerSondage() } },
                    )
                    return@CercleConversationView
                }
                if (recording) {
                    RecordingBar(recLevel, stringResource(R.string.vocal_1_00_enregistre_memoire, RetractionRule.formatCountdown(recSeconds)), onCancel = { recAnnule.set(true); recStop.set(true) }) { recStop.set(true) }
                    return@CercleConversationView
                }
                val proposes = SaisieMention.cherche(draft)?.let { SaisieMention.choix(it, pseudos - me) }.orEmpty()
                if (proposes.isNotEmpty()) ListeMentions(proposes) { h -> draft = SaisieMention.inserer(draft, h) }
                if (showEmoji) {
                    EmojiPicker(
                        onPick = { e -> draft = EmojiDraft.insert(draft, e, InputRules.MESSAGE_MAX) },
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp), height = if (imeBas > 0) 230.dp else 310.dp,
                    )
                }
                if (stickers) {
                    PanneauAutocollants(
                        { code -> stickers = false; act(Tr.s(R.string.scellement), { engine.envoyerAutocollant(circleId, code) }) },
                        Modifier.padding(horizontal = 8.dp, vertical = 6.dp), hauteur = if (imeBas > 0) 190.dp else 236.dp, actif = !busy,
                    )
                }
                if (enModif != null) ModificationEnCours(RetractionRule.secondsLeft(enModif.sentAt, now), stringResource(R.string.modif_info_cercle)) { annulerModif() }
                if (plus) {
                    fun externe(lancer: () -> Unit) { plus = false; container.sessionLock.beginExternal(); lancer() }
                    PanneauPlus(
                        onPhoto = { externe { pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } },
                        onVocal = { vocal() },
                        onSondage = { plus = false; sondage = true },
                        onMention = { plus = false; draft = SaisieMention.ouvrir(draft) },
                        onAutocollant = { plus = false; stickers = true; keyboard?.hide(); focus.clearFocus() },
                        onVideo = { externe { pickVideo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) } },
                        onFichier = { externe { pickFile.launch(arrayOf("*/*")) } },
                    )
                }
                ComposerBar(
                    draft = draft,
                    onDraft = { new ->
                        val e = abrege
                        val etendu = if (account.shorthandEnabled && e != null) e.onTextChanged(draft.text, new.text) else null
                        draft = if (etendu != null) TextFieldValue(etendu, TextRange(etendu.length)) else new
                    },
                    placeholder = stringResource(R.string.message_au_cercle),
                    onAttach = { if (modif == null) { plus = !plus; showEmoji = false; stickers = false } },
                    onEmoji = {
                        showEmoji = !showEmoji
                        plus = false
                        stickers = false
                        if (showEmoji) { keyboard?.hide(); focus.clearFocus() }
                    },
                    onFieldFocus = { showEmoji = false; stickers = false },
                    ready = draft.text.isNotBlank() && !busy,
                    onSend = {
                        val t = InputRules.cleanText(EmojiDraft.encode(draft.text), InputRules.MESSAGE_MAX)
                        val cible = modif
                        if (t.isEmpty()) draft = TextFieldValue()
                        else if (cible != null) act(Tr.s(R.string.scellement), { engine.modifier(cible, t) }) { annulerModif(); Ambiance.tick(view) }
                        else act(Tr.s(R.string.scellement), { engine.sendText(circleId, t, mode) }) { draft = TextFieldValue() }
                    },
                    micEnabled = !busy && modif == null,
                    onMic = { vocal() },
                    modeLabel = mode.b1Label,
                    onMode = { mode = ReadMode.entries[(mode.ordinal + 1) % ReadMode.entries.size] },
                    joindre = stringResource(R.string.cr_ajouter),
                    focus = champ,
                )
            }
        }
    }
}

private fun sondageUi(engine: CircleEngine, c: Circle, m: CircleMessage, me: String): SondageUi? {
    val body = engine.poll(m) ?: return null
    val t = engine.tally(m, body)
    return SondageUi(
        body.q,
        body.o.mapIndexed { i, o -> ChoixUi(o, t.votes.filterValues { it == i }.keys.map { if (it == me) Tr.s(R.string.toi) else c.handleOf(it) }) },
        monChoix = t.votes[me], clos = t.closedAt != null, auteur = m.from == me,
    )
}

private fun noteSysteme(m: CircleMessage): String? =
    if (!m.system) null else runCatching { InputRules.displayText(String(m.media?.open() ?: ByteArray(0), Charsets.UTF_8)) }.getOrDefault("")

private fun messageUi(engine: CircleEngine, c: Circle, m: CircleMessage, me: String, sondage: SondageUi?, note: String?, o: OuverturesCercle, pseudos: Map<String, String>, now: Long): MessageCercleUi {
    val texte = o.textes[m.id]
    val clair = note ?: texte?.clair
    return MessageCercleUi(
        id = m.id,
        moi = m.from == me,
        nom = c.handleOf(m.from).removePrefix("@"),
        teinte = teinteCercle(m.from),
        sentAt = m.sentAt,
        genre = when {
            m.system -> GenreCercle.Systeme
            m.info.kind == CircleMessageInfo.POLL -> GenreCercle.Sondage
            else -> when (m.pieceJointe()) {
                Kind.IMAGE -> GenreCercle.Photo
                Kind.VIDEO -> GenreCercle.Video
                Kind.VOICE -> GenreCercle.Vocal
                Kind.FILE -> GenreCercle.Fichier
                else -> GenreCercle.Texte
            }
        },
        mode = m.mode,
        cipher = texte?.cipher ?: m.media?.ciphertext ?: ByteArray(0),
        attend = m.awaits(me),
        ouvert = m.opened,
        peutOuvrir = o.peutOuvrir(m),
        cite = engine.mentionsMe(m),
        clair = clair,
        secondes = texte?.secondes ?: 0,
        mentions = if (clair == null || m.system) emptyList() else MentionRules.spans(clair, pseudos).filter { it.uid in m.info.mentions }.map { it.start until it.end },
        emojis = o.emojis(m),
        photo = o.photos[m.id],
        photoSimple = o.claires[m.id],
        voix = o.voix?.takeIf { it.id == m.id },
        taille = m.info.size,
        sondage = sondage,
        revision = m.info.revision,
        modifieApresLecture = m.info.modifieApresLecture,
        modifiable = CircleEdits.modifiable(m, me, now),
        autocollant = o.autocollant(m),
    )
}
