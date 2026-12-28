package com.spiritua.tessera.ui.screens

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import com.spiritua.tessera.data.VaultRepository
import com.spiritua.tessera.security.InputRules
import com.spiritua.tessera.transport.firebase.FirebaseErrors
import com.spiritua.tessera.R
import androidx.compose.ui.res.stringResource
import com.spiritua.tessera.i18n.Tr
import android.graphics.Bitmap
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.spiritua.tessera.data.Contact
import com.spiritua.tessera.data.Retract
import com.spiritua.tessera.media.MediaPrep
import com.spiritua.tessera.media.VoiceRecorder
import com.spiritua.tessera.messaging.ContenuTexte
import com.spiritua.tessera.messaging.Fonctions
import com.spiritua.tessera.messaging.Messenger
import com.spiritua.tessera.position.Localisation
import java.util.concurrent.atomic.AtomicBoolean
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.statusBarsPadding
import com.spiritua.tessera.ui.components.PeekPrefs
import com.spiritua.tessera.ui.components.RoundIconButton
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.spiritua.tessera.audio.VoicePlayer
import com.spiritua.tessera.data.ChatMessage
import com.spiritua.tessera.data.DemoMedia
import com.spiritua.tessera.data.Forme
import com.spiritua.tessera.data.Kind
import com.spiritua.tessera.di.AppContainer
import com.spiritua.tessera.domain.Expiry
import com.spiritua.tessera.domain.ReadMode
import com.spiritua.tessera.domain.RetractionRule
import com.spiritua.tessera.lex.ShorthandEngine
import com.spiritua.tessera.puzzle.BitmapLoader
import com.spiritua.tessera.puzzle.NoiseFactory
import com.spiritua.tessera.puzzle.PuzzleEngine
import com.spiritua.tessera.security.BiometricGate
import com.spiritua.tessera.ui.components.Avatar
import com.spiritua.tessera.ui.components.GhostButton
import com.spiritua.tessera.ui.components.GlassCard
import com.spiritua.tessera.ui.components.JadeButton
import com.spiritua.tessera.ui.components.Pill
import com.spiritua.tessera.ui.components.PuzzleCanvas
import com.spiritua.tessera.ui.components.SectionTitle
import com.spiritua.tessera.ui.components.TField
import com.spiritua.tessera.ui.components.TIcon
import com.spiritua.tessera.ui.components.TIcons
import com.spiritua.tessera.ui.components.TSwitch
import com.spiritua.tessera.ui.components.TriLettres
import com.spiritua.tessera.ui.components.TopBar
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.emoji.EmojiPicker
import com.spiritua.tessera.ui.emoji.EmojiDraft
import com.spiritua.tessera.ui.emoji.EmojiOnly
import com.spiritua.tessera.ui.emoji.LucioleEmoji
import com.spiritua.tessera.ui.emoji.rememberEmojiCatalog
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalFocusManager
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalView
import com.spiritua.tessera.ui.components.EnvoiTiming
import com.spiritua.tessera.ui.components.Essaim
import com.spiritua.tessera.ui.components.Flight
import com.spiritua.tessera.ui.components.LucioleFlightLayer
import com.spiritua.tessera.ui.components.Toits
import com.spiritua.tessera.ui.theme.Ambiance
import com.spiritua.tessera.ui.theme.motionAllowed
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun hhmm(t: Long): String = SimpleDateFormat("HH:mm", Locale.FRANCE).format(Date(t))

// ============================================================ 2 · Conversation (Nuit de Paris, planches 07 et 08)

@Composable
fun ConversationScreen(
    container: AppContainer,
    linkId: String,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onSeal: () -> Unit,
    onContact: () -> Unit,
    onCall: (Boolean) -> Unit,
    onCamera: () -> Unit = {},
    onVideoCamera: () -> Unit = {},
    onChallenge: () -> Unit = {},
    onShareText: (String) -> Unit = {},
    onReportText: ((String) -> Unit)? = null,
) {
    val remote = container.transport.isRemote
    val links by container.vault.links.collectAsStateWithLifecycle()
    val contacts by container.vault.contacts.collectAsStateWithLifecycle()
    val all by container.vault.messages.collectAsStateWithLifecycle()
    val account by container.account.state.collectAsStateWithLifecycle()
    val link = links.firstOrNull { it.id == linkId }
    val contact = contacts.firstOrNull { it.uid == linkId }
    val messages = all.filter { it.linkId == linkId }
    var mode by remember { mutableStateOf(ReadMode.MURMURE) }
    // Brouillon : un caractère par emoji (EmojiDraft) ; converti en jetons à l'envoi seulement.
    var draft by remember { mutableStateOf(TextFieldValue()) }
    var showEmoji by remember { mutableStateOf(false) }
    var showAttach by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var status by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf(false) }
    var recSeconds by remember { mutableIntStateOf(0) }
    var recLevel by remember { mutableFloatStateOf(0f) }
    val recStop = remember { AtomicBoolean(false) }
    val recAnnule = remember { AtomicBoolean(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val view = LocalView.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val motion = motionAllowed()
    val engine by produceState<ShorthandEngine?>(null) { value = runCatching { container.shorthand.get() }.getOrNull() }
    val canSend = !remote || (contact != null && contact.status == Contact.ACTIVE && !contact.keyChanged && !contact.blocked && contact.ak != null)
    remember { Ambiance.init(context); Essaim.init(context) }

    // Réponse à un message précis (identifiant local), gardée jusqu'à l'envoi ou l'annulation.
    var reponse by rememberSaveable(linkId) { mutableStateOf<String?>(null) }
    // Modification d'un de mes messages : son texte est dans la barre de saisie, mon brouillon est mis de côté.
    var modif by remember(linkId) { mutableStateOf<String?>(null) }
    var brouillon by remember(linkId) { mutableStateOf<TextFieldValue?>(null) }
    var showStickers by remember { mutableStateOf(false) }
    var feuille by remember(linkId) { mutableStateOf<Feuille?>(null) }
    var ecrit by remember(linkId) { mutableStateOf(false) }
    val champ = remember { FocusRequester() }
    // Tous les emojis ouverts pour réagir à ce message.
    var reactionPour by remember { mutableStateOf<String?>(null) }
    fun refReponse(): String? = reponse?.let { id -> container.vault.message(id)?.takeUnless { it.retracted }?.refCommune }

    // Envoi : la bulle se scelle d'or (200 ms), puis une luciole l'emporte (700 ms), vibration douce à l'arrivée.
    var sealingId by remember { mutableStateOf<String?>(null) }
    var flight by remember { mutableStateOf<Flight?>(null) }
    var pendingGolden by remember { mutableStateOf(false) }
    val bubbleBounds = remember { mutableStateMapOf<String, Rect>() }
    var retractId by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()

    LaunchedEffect(Unit) {
        if (!remote) withContext(Dispatchers.Default) { container.vault.seedDemo() }
        while (true) {
            delay(1000)
            now = System.currentTimeMillis()
            // Des emojis peuvent être visibles sans être rouverts : effacés à 24 h même si l'écran reste ouvert.
            val elapsed = SystemClock.elapsedRealtime()
            if (container.vault.messages.value.any { it.linkId == linkId && it.expiry.isExpiredAfterReboot(elapsed, now) }) container.vault.purgeExpired()
        }
    }
    // « Écrit » : écouté seulement conversation au premier plan et appli déverrouillée (l'écran n'existe pas sinon).
    val cycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(linkId, account.frappe) {
        val f = container.frappe?.takeIf { account.frappe } ?: run { ecrit = false; return@LaunchedEffect }
        cycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            try { if (!container.sessionLock.locked.value) f.ecrit(linkId).collect { ecrit = it } } finally { ecrit = false }
        }
    }
    if (remote) {
        // Clé publiée toujours identique à la clé épinglée ? (sinon : alerte, envoi bloqué)
        LaunchedEffect(linkId) { container.messenger.checkIdentity(linkId) }
        // Suivi en direct des messages envoyés (ouvert, retrait accepté ou refusé).
        val trackKey = messages.filter { it.fromMe }.joinToString(",") { "${it.id}:${it.retractState}" }
        LaunchedEffect(linkId, trackKey) { container.messenger.trackSent(linkId) }
    }
    // Arrivée d'un message : vibration « soft » (réglage Ambiance → Vibrations).
    val incoming = messages.count { !it.fromMe }
    val lastIncoming = remember { intArrayOf(-1) }
    LaunchedEffect(incoming) {
        if (lastIncoming[0] in 0 until incoming) Ambiance.soft(view)
        lastIncoming[0] = incoming
    }
    // Clavier : la liste reste collée en bas (voir ConversationView) ; hauteur utile pour le panneau d'emojis.
    val imeBottom = WindowInsets.ime.getBottom(LocalDensity.current)
    LaunchedEffect(sealingId) {
        val id = sealingId ?: return@LaunchedEffect
        Ambiance.tick(view)
        delay(EnvoiTiming.SEAL_MS.toLong())
        val b = bubbleBounds[id]
        if (motion && b != null) {
            flight = Flight(System.nanoTime(), Offset(b.left + b.width * 0.15f, b.top + 4f * view.resources.displayMetrics.density), pendingGolden, vers = com.spiritua.tessera.ui.components.VilleMath.fenetreDe(linkId))
        } else {
            delay(EnvoiTiming.FLY_MS.toLong())
            Ambiance.soft(view)
            delay(600)
            if (sealingId == id) sealingId = null
        }
    }

    /** Après un envoi réussi : trouve la nouvelle bulle, met l'essaim à jour, lance le scellé puis le vol. */
    fun celebrate(before: Set<String>) {
        val fresh = container.vault.messages.value.lastOrNull { it.linkId == linkId && it.fromMe && it.id !in before } ?: return
        pendingGolden = Essaim.onSent(linkId, peerWroteRecently = messages.any { !it.fromMe && !it.retracted })
        flight = null
        sealingId = fresh.id
    }
    fun mineIds(): Set<String> = container.vault.messages.value.filter { it.linkId == linkId && it.fromMe }.map { it.id }.toSet()

    fun sendMedia(kind: Kind, bytes: ByteArray, mime: String?, name: String?) {
        sending = true
        status = Tr.s(R.string.chiffrement)
        val before = mineIds()
        scope.launch {
            val r = container.messenger.sendMedia(linkId, kind, bytes, mime, name, mode, refReponse()) { done, total -> status = progressLabel(done, total) }
            bytes.fill(0)
            status = if (r.isSuccess) null else (FirebaseErrors.safe(r.exceptionOrNull(), Tr.s(R.string.envoi_impossible)))
            sending = false
            if (r.isSuccess) { reponse = null; celebrate(before) }
        }
    }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        container.sessionLock.endExternal()
        if (uri != null) {
            scope.launch {
                status = Tr.s(R.string.preparation_photo)
                val jpeg = withContext(Dispatchers.IO) {
                    runCatching { MediaPrep.readUri(context, uri, 40 shl 20).bytes }.getOrNull()?.let { raw ->
                        try { MediaPrep.compressImage(raw) } finally { raw.fill(0) }
                    }
                }
                if (jpeg == null) status = Tr.s(R.string.image_illisible) else sendMedia(Kind.IMAGE, jpeg, "image/jpeg", null)
            }
        }
    }
    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        container.sessionLock.endExternal()
        if (uri != null) {
            sending = true
            val before = mineIds()
            scope.launch {
                val r = sendVideo(container, context, linkId, uri, mode, refReponse()) { status = it }
                status = if (r.isSuccess) null else (FirebaseErrors.safe(r.exceptionOrNull(), Tr.s(R.string.envoi_impossible)))
                sending = false
                if (r.isSuccess) { reponse = null; celebrate(before) }
            }
        }
    }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        container.sessionLock.endExternal()
        if (uri != null) {
            scope.launch {
                status = Tr.s(R.string.lecture_fichier)
                val picked = withContext(Dispatchers.IO) { runCatching { MediaPrep.readUri(context, uri, Messenger.MAX_MEDIA_BYTES) } }
                picked.fold(
                    { p -> sendMedia(Kind.FILE, p.bytes, p.mime, p.name) },
                    { e -> status = if (e is MediaPrep.TooLargeException) e.message else Tr.s(R.string.fichier_illisible) },
                )
            }
        }
    }
    fun startRecording() {
        recStop.set(false)
        recAnnule.set(false)
        recording = true
        recSeconds = 0
        scope.launch {
            val pcm = runCatching { VoiceRecorder.record(recStop) { lvl, sec -> recLevel = lvl; recSeconds = sec } }.getOrNull()
            recording = false
            if (recAnnule.get()) { pcm?.fill(0); status = null; return@launch }
            if (pcm == null || pcm.size < VoicePlayer.RATE / 2) {
                status = if (pcm == null) Tr.s(R.string.micro_indisponible) else Tr.s(R.string.vocal_trop_court)
                return@launch
            }
            val bytes = DemoMedia.shortsToBytes(pcm)
            pcm.fill(0)
            sendMedia(Kind.VOICE, bytes, "audio/pcm;rate=16000", null)
        }
    }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        container.sessionLock.endExternal()
        if (ok) startRecording() else status = Tr.s(R.string.autorise_micro_pour_enregistrer_vocal)
    }
    // Retour arrière pendant l'enregistrement : le vocal est abandonné, jamais envoyé.
    androidx.activity.compose.BackHandler(recording) { recAnnule.set(true); recStop.set(true) }
    fun recordVoice() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startRecording()
        } else {
            container.sessionLock.beginExternal()
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    fun sendDraft() {
        val text = InputRules.cleanText(EmojiDraft.encode(draft.text), InputRules.MESSAGE_MAX)
        if (text.isEmpty()) { draft = TextFieldValue(); return }
        modif?.let { id ->
            sending = true
            status = Tr.s(R.string.scellement)
            scope.launch {
                val r = container.messenger.modifier(id, text)
                if (r.isSuccess) { modif = null; draft = brouillon ?: TextFieldValue(); brouillon = null; status = null; Ambiance.tick(view) }
                else status = FirebaseErrors.safe(r.exceptionOrNull(), Tr.s(R.string.modification_impossible))
                sending = false
            }
            return
        }
        val before = mineIds()
        if (!remote) {
            container.vault.sendText(linkId, text, mode)
            draft = TextFieldValue()
            celebrate(before)
        } else {
            sending = true
            status = Tr.s(R.string.scellement)
            scope.launch {
                val r = container.messenger.sendText(linkId, text, mode, refReponse())
                if (r.isSuccess) { draft = TextFieldValue(); reponse = null; status = null } else status = FirebaseErrors.safe(r.exceptionOrNull(), Tr.s(R.string.envoi_impossible))
                sending = false
                if (r.isSuccess) celebrate(before)
            }
        }
    }
    fun reagir(id: String, code: String?) {
        reactionPour = null
        scope.launch { container.messenger.reagir(id, code).onFailure { status = FirebaseErrors.safe(it, Tr.s(R.string.rea_impossible)) } }
    }
    androidx.activity.compose.BackHandler(reactionPour != null) { reactionPour = null }
    fun retract(id: String) {
        if (!remote) {
            container.vault.retract(id)
        } else {
            scope.launch { container.messenger.retract(id).onFailure { status = FirebaseErrors.safe(it, Tr.s(R.string.action_impossible)) } }
        }
    }

    fun envoyerAutocollant(code: String) {
        if (sending) return
        showStickers = false
        sending = true
        status = Tr.s(R.string.scellement)
        val before = mineIds()
        scope.launch {
            val r = container.messenger.envoyerAutocollant(linkId, code, refReponse())
            status = if (r.isSuccess) null else FirebaseErrors.safe(r.exceptionOrNull(), Tr.s(R.string.envoi_impossible))
            sending = false
            if (r.isSuccess) { reponse = null; celebrate(before) }
        }
    }
    /** Une mesure, un envoi. La permission vient d'être accordée, ou l'était déjà. */
    fun envoyerPosition() {
        if (sending) return
        sending = true
        status = Tr.s(R.string.position_recherche)
        val before = mineIds()
        scope.launch {
            val r = Localisation.mesurer(context).mapCatching { p -> container.messenger.envoyerPosition(linkId, p, mode).getOrThrow() }
            status = if (r.isSuccess) null else FirebaseErrors.safe(r.exceptionOrNull(), Tr.s(R.string.envoi_impossible))
            sending = false
            if (r.isSuccess) celebrate(before)
        }
    }
    val demanderPosition = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        container.sessionLock.endExternal()
        if (Localisation.permise(context)) envoyerPosition() else feuille = Feuille.Refusee
    }

    val direct = rememberDirectEmojis(container.vault, linkId, listState) { if (remote) container.messenger.markOpened(it) }
    val textes = rememberTextesOuverts(container, linkId, account.biometricEnabled, account.simpleMode, listState) { status = it }
    val autocollants = rememberAutocollants(linkId)

    /** Biométrie si elle est exigée pour lire (jamais en mode simple). */
    fun apresBiometrie(suite: () -> Unit) {
        val activity = context.fragmentActivity()
        if (!account.simpleMode && account.biometricEnabled && activity != null && BiometricGate.isAvailable(activity)) {
            BiometricGate.prompt(activity) { ok -> if (ok) suite() else status = Tr.s(R.string.ouverture_annulee) }
        } else suite()
    }
    fun annulerModif() { modif = null; draft = brouillon ?: TextFieldValue(); brouillon = null; status = null }
    fun commencerModif(id: String) {
        val m = container.vault.message(id) ?: return
        fun go() {
            scope.launch {
                val plain = container.messenger.openPayload(m).getOrNull()
                if (plain == null) { status = Tr.s(R.string.dechiffrement_impossible); return@launch }
                val texte = EmojiDraft.decode(String(plain, Charsets.UTF_8))
                plain.fill(0)
                if (modif == null) brouillon = draft
                modif = id
                reponse = null
                status = null
                showEmoji = false; showAttach = false; showStickers = false; reactionPour = null
                draft = TextFieldValue(texte, TextRange(texte.length))
                runCatching { champ.requestFocus() }
                keyboard?.show()
            }
        }
        // Texte déjà lisible à l'écran : pas de seconde empreinte. Sinon, même porte que pour le relire.
        if (textes.ouverts[id]?.clair != null || direct(m) != null) go() else apresBiometrie { go() }
    }
    val enModif = modif?.let { id -> messages.firstOrNull { it.id == id } }
    // Délai passé (ou message retiré) pendant la correction : le bandeau disparaît, le texte tapé reste.
    if (modif != null && !sending && (enModif == null || !container.messenger.modifiable(enModif, now))) {
        LaunchedEffect(modif) { modif = null; brouillon = null; status = Tr.s(R.string.modification_impossible) }
    }
    androidx.activity.compose.BackHandler(modif != null) { annulerModif() }

    /** Ouvre l'appli de cartes. Éclair : une seule fois, la clé est détruite ensuite. */
    fun ouvrirCarte(id: String) {
        val m = container.vault.message(id)?.takeUnless { it.retracted || it.media == null } ?: return
        apresBiometrie {
            scope.launch {
                val lieu = (container.messenger.lire(id).getOrNull() as? ContenuTexte.Lieu)?.position
                if (lieu == null) { status = Tr.s(R.string.dechiffrement_impossible); return@launch }
                container.vault.markOpened(id)
                scope.launch { container.messenger.markOpened(m) } // publication du « lu », sans attendre le réseau
                if (!Localisation.ouvrirCarte(context, lieu)) status = Tr.s(R.string.aucune_appli_cartes)
                else if (m.mode.singleView) container.vault.consumeSingleView(id)
            }
        }
    }
    val title = link?.name?.let { if (remote) "@$it" else it } ?: stringResource(R.string.lien)
    val peerName = link?.name ?: stringResource(R.string.contact)
    val parRef = messages.associateBy { it.refCommune }
    fun citer(m: ChatMessage) = m.enCitation(peerName, textes.ouverts[m.id]?.clair)
    val ui = messages.map { m ->
        m.toUi(
            direct(m), textes.ouverts[m.id], textes.photos[m.id].takeIf { account.simpleMode }, textes.choisi == m.id,
            citation = m.reponseA?.takeUnless { m.retracted }?.let { ref -> parRef[ref]?.let { citer(it) } ?: citationEffacee() },
            autocollant = autocollants(m), modifiable = remote && canSend && container.messenger.modifiable(m, now),
        )
    }
    // Feuille de retrait : se ferme d'elle-même si le retrait n'est plus possible (ouvert, délai passé).
    val candidate = retractId?.let { id -> ui.firstOrNull { it.id == id } }
    val retractOk = candidate != null && !candidate.retracted && !candidate.openedByPeer && candidate.retractState == Retract.NONE &&
        RetractionRule.senderCheck(candidate.sentAt, now, senderHidesReadStatus = !account.readStatusVisible) == RetractionRule.Verdict.ALLOWED
    if (retractId != null && !retractOk) LaunchedEffect(retractId) { retractId = null }
    val retractMsg = if (retractOk) candidate else null

    CompositionLocalProvider(LocalPair provides peerName) {
    Backdrop(toits = Toits.Conversation, lune = false) {
        ConversationView(
            header = {
                ConversationHeader(
                    title = title,
                    color = link?.let { Color(it.color) } ?: TColors.Zinc,
                    sealed = contact?.keyChanged != true,
                    alert = if (contact?.keyChanged == true) stringResource(R.string.cle_securite_changee_2) else null,
                    hint = if (remote && link?.verified != true) stringResource(R.string.empreinte_verifier) else null,
                    onBack = onBack,
                    onContact = onContact,
                    onCall = onCall,
                    onChallenge = if (remote) onChallenge else null,
                    ecrit = ecrit,
                )
            },
            banner = if (remote && contact != null && (contact.keyChanged || contact.status != Contact.ACTIVE || contact.blocked)) {
                {
                    when {
                        contact.keyChanged -> KeyChangedBanner(container, linkId, onVerify = onContact)
                        contact.status == Contact.SENT -> GlassCard(Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.demande_envoyee, contact.handle), style = TType.Label)
                            Text(stringResource(R.string.lien_ouvrira_quand_il_acceptera), style = TType.Small)
                        }
                        contact.status == Contact.RECEIVED -> ContactRequestCard(container, contact)
                        contact.blocked -> GlassCard(Modifier.fillMaxWidth()) { Text(stringResource(R.string.contact_bloque), style = TType.Label) }
                        else -> Unit
                    }
                }
            } else null,
            dayLine = (if (account.simpleMode) stringResource(R.string.mode_simple) + " · " else "") + dayLine(ui, now),
            messages = ui,
            now = now,
            readVisible = account.readStatusVisible,
            sealingId = sealingId,
            listState = listState,
            // Un texte s'ouvre sur place ; photos, vidéos, vocaux et fichiers gardent leur écran.
            onOpen = { id ->
                val m = messages.firstOrNull { it.id == id }
                when {
                    m?.kind != Kind.TEXT -> onOpen(id)
                    m.forme != Forme.POSITION -> textes.basculer(id)
                    account.cartesAverti -> ouvrirCarte(id)
                    else -> feuille = Feuille.Cartes(id)
                }
            },
            onShareText = onShareText,
            onReportText = if (remote) onReportText else null,
            onRepondre = if (canSend) ({ id -> reponse = id }) else null,
            onReagir = if (remote && canSend) ({ id, code -> reagir(id, code) }) else null,
            onPlusReactions = { id -> reactionPour = id; showEmoji = false; showAttach = false; showStickers = false; keyboard?.hide(); focusManager.clearFocus() },
            onVoirCite = { id ->
                val i = ui.indexOfFirst { it.id == id }
                if (i >= 0) scope.launch { listState.animateScrollToItem(i + 1, -160) }
            },
            onModifier = { commencerModif(it) },
            onSentTap = { retractId = it },
            onBubbleBounds = { id, r -> bubbleBounds[id] = r },
            blurred = retractMsg != null,
            hiddenId = retractMsg?.id,
        ) {
            status?.let {
                Text(it, style = TType.Small.copy(color = TColors.Gold), modifier = Modifier.padding(horizontal = 21.dp, vertical = 4.dp))
            }
            reactionPour?.let { id ->
                EmojiPicker(
                    onPick = { e -> reagir(id, e.code) },
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                    height = 310.dp,
                )
            }
            if (showEmoji) {
                // Sélecteur complet (1 004 emojis maison) : l'emoji s'insère dessiné, à l'endroit du curseur.
                EmojiPicker(
                    onPick = { e -> draft = EmojiDraft.insert(draft, e, InputRules.MESSAGE_MAX) },
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                    height = if (imeBottom > 0) 230.dp else 310.dp,
                )
            }
            if (showStickers) {
                PanneauAutocollants({ envoyerAutocollant(it) }, Modifier.padding(horizontal = 8.dp, vertical = 6.dp), hauteur = if (imeBottom > 0) 190.dp else 236.dp, actif = !sending)
            }
            if (showAttach) {
                val fermer = { showAttach = false }
                GrilleJoindre(
                    buildList {
                        if (remote && canSend) {
                            add(ActionJoindre(TIcons.Image, stringResource(R.string.galerie)) {
                                fermer()
                                container.sessionLock.beginExternal()
                                pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            })
                            add(ActionJoindre(TIcons.Camera, stringResource(R.string.photo)) { fermer(); onCamera() })
                            add(ActionJoindre(TIcons.Play, stringResource(R.string.video)) {
                                fermer()
                                container.sessionLock.beginExternal()
                                pickVideo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                            })
                            add(ActionJoindre(TIcons.Video, stringResource(R.string.filmer)) { fermer(); onVideoCamera() })
                            add(ActionJoindre(TIcons.File, stringResource(R.string.fichier)) {
                                fermer()
                                container.sessionLock.beginExternal()
                                pickFile.launch(arrayOf("*/*"))
                            })
                            add(ActionJoindre(MsgIcons.Autocollant, stringResource(R.string.autocollant)) { fermer(); showStickers = true; keyboard?.hide(); focusManager.clearFocus() })
                            add(ActionJoindre(MsgIcons.Lieu, stringResource(R.string.position_court)) { fermer(); if (!sending) feuille = Feuille.Confirmer })
                        }
                        add(ActionJoindre(TIcons.Piece, stringResource(R.string.b1_sceller)) { fermer(); onSeal() })
                    },
                )
            }
            if (enModif != null) {
                if (container.messenger.pasAJour(linkId, Fonctions.MODIFICATION)) AvertissementVersion(stringResource(R.string.version_ancienne_modif, peerName))
                ModificationEnCours(
                    RetractionRule.secondsLeft(enModif.sentAt, now),
                    stringResource(if (enModif.openedByPeer) R.string.modif_info_lu else R.string.modif_info, peerName),
                ) { annulerModif() }
            }
            reponse?.let { id -> messages.firstOrNull { it.id == id } }?.let { m -> ReponseEnCours(citer(m)) { reponse = null } }
            if (recording) {
                RecordingBar(recLevel, stringResource(R.string.vocal_1_00_enregistre_memoire, RetractionRule.formatCountdown(recSeconds)), onCancel = { recAnnule.set(true); recStop.set(true) }) { recStop.set(true) }
            } else {
                ComposerBar(
                    draft = draft,
                    onDraft = { new ->
                        val e = engine
                        val expanded = if (account.shorthandEnabled && e != null) e.onTextChanged(draft.text, new.text) else null
                        val tape = new.text != draft.text && new.text.isNotBlank()
                        draft = if (expanded != null) TextFieldValue(expanded, TextRange(expanded.length)) else new
                        // Hors de la recomposition : le signal ne doit pas être annulé par la lettre suivante.
                        if (tape && canSend && modif == null) container.frappe?.let { f -> scope.launch { f.jeTape(linkId) } }
                    },
                    placeholder = if (account.shorthandEnabled) stringResource(R.string.b1_message_abrege) else stringResource(R.string.b1_message_scelle),
                    onAttach = { showAttach = !showAttach; showEmoji = false; showStickers = false },
                    onEmoji = {
                        val open = !showEmoji
                        showEmoji = open
                        showAttach = false
                        showStickers = false
                        // Le panneau d'emojis prend la place du clavier.
                        if (open) { keyboard?.hide(); focusManager.clearFocus() }
                    },
                    onFieldFocus = { showEmoji = false; showStickers = false },
                    ready = draft.text.isNotBlank() && canSend && !sending,
                    onSend = { sendDraft() },
                    micEnabled = remote && canSend && !sending && modif == null,
                    onMic = { recordVoice() },
                    modeLabel = mode.b1Label,
                    onMode = { mode = ReadMode.entries[(mode.ordinal + 1) % ReadMode.entries.size] },
                    onAutocollants = if (remote && canSend && modif == null) ({
                        showStickers = !showStickers
                        showEmoji = false; showAttach = false
                        if (showStickers) { keyboard?.hide(); focusManager.clearFocus() }
                    }) else null,
                    onPosition = if (remote && canSend && modif == null) ({ if (!sending) { showStickers = false; keyboard?.hide(); focusManager.clearFocus(); feuille = Feuille.Confirmer } }) else null,
                    focus = champ,
                )
            }
        }
        LucioleFlightLayer(flight, onDone = { f -> if (flight?.id == f.id) { flight = null; sealingId = null } })
        if (retractMsg != null) {
            RetractOverlay(
                message = retractMsg,
                bounds = bubbleBounds[retractMsg.id],
                now = now,
                peerName = peerName,
                onReply = { reponse = retractMsg.id; retractId = null },
                onModifier = if (retractMsg.modifiable) ({ val id = retractMsg.id; retractId = null; commencerModif(id) }) else null,
                onReact = { retractId = null; showEmoji = true; showAttach = false },
                onRetract = { val id = retractMsg.id; retractId = null; retract(id) },
                onKeep = { retractId = null },
            )
        }
        when (val f = feuille) {
            null -> Unit
            Feuille.Confirmer -> ConfirmerPosition(peerName, onEnvoyer = {
                feuille = null
                if (Localisation.permise(context)) envoyerPosition()
                else {
                    container.sessionLock.beginExternal()
                    demanderPosition.launch(Localisation.PERMISSIONS)
                }
            }, onFermer = { feuille = null })
            Feuille.Refusee -> PositionRefusee(onReglages = {
                feuille = null
                runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", context.packageName, null))) }
            }, onFermer = { feuille = null })
            is Feuille.Cartes -> AvertirCartes(onOuvrir = {
                feuille = null
                container.account.update { it.copy(cartesAverti = true) }
                ouvrirCarte(f.id)
            }, onFermer = { feuille = null })
        }
    }
    }
}

/** Feuilles de la position : avant l'envoi, permission refusée, première ouverture dans une appli de cartes. */
private sealed interface Feuille {
    data object Confirmer : Feuille
    data object Refusee : Feuille
    data class Cartes(val id: String) : Feuille
}

/**
 * Messages faits uniquement d'emojis : règle d'AFFICHAGE, rien ne change sur le serveur (toujours chiffrés).
 * Déchiffrés sur ce téléphone, ils sont dessinés sans puzzle. Être visible à l'écran vaut ouverture :
 *  - « lu » : noté localement puis publié par Messenger.markOpened, qui respecte le réglage du statut ;
 *    un retrait demandé ensuite est donc refusé, comme après l'ouverture de n'importe quel message ;
 *  - Murmure et Souffle : rien à rebrouiller, les emojis restent visibles jusqu'à l'effacement à 24 h ;
 *  - Éclair : une seule vue, de la durée habituelle ; puis (ou en quittant l'écran) la clé est détruite.
 * Un message mixte reste scellé jusqu'à son ouverture.
 */
@Composable
internal fun rememberDirectEmojis(vault: VaultRepository, linkId: String, listState: LazyListState, publishOpened: suspend (ChatMessage) -> Unit): (ChatMessage) -> List<LucioleEmoji>? {
    val catalog = rememberEmojiCatalog()
    val cache = remember(linkId, catalog) { HashMap<String, List<LucioleEmoji>?>() }
    val flashing = remember(linkId) { mutableStateMapOf<String, Boolean>() }
    val direct: (ChatMessage) -> List<LucioleEmoji>? = { m ->
        val cle = m.id + "/" + m.revision // un message modifié est relu
        if (m.kind != Kind.TEXT || m.forme != Forme.TEXTE || m.retracted || m.media == null) null
        else (if (cle in cache) cache[cle] else EmojiOnly.of(m.media).also { cache[cle] = it })
            ?.takeIf { EmojiOnly.visible(m.fromMe, m.mode, m.opened, m.id in flashing) }
    }
    val scope = rememberCoroutineScope()
    LaunchedEffect(linkId, catalog) {
        // Éléments réellement à l'écran seulement (LazyColumn en compose d'autres à l'avance).
        combine(snapshotFlow { listState.layoutInfo.visibleItemsInfo.map { it.key } }, vault.messages.map { l -> l.sumOf { it.revision } }.distinctUntilChanged()) { k, _ -> k }.collect { keys ->
            for (key in keys) {
                val m = (key as? String)?.let { vault.message(it) } ?: continue
                val autocollant = m.forme == Forme.AUTOCOLLANT && !m.mode.singleView && m.media != null
                if (m.fromMe || m.versionActuelleLue || !(autocollant || direct(m) != null)) continue
                if (m.mode.singleView) {
                    flashing[m.id] = true
                    scope.launch {
                        delay(m.mode.windowMs)
                        vault.consumeSingleView(m.id)
                        flashing.remove(m.id)
                        cache.keys.removeAll { it.startsWith(m.id + "/") }
                    }
                }
                vault.markOpened(m.id) // tout de suite ; la publication du « lu » suit
                scope.launch { publishOpened(m) }
            }
        }
    }
    DisposableEffect(linkId) {
        // Écran quitté ou appli verrouillée pendant l'unique vue : elle est terminée.
        onDispose { flashing.keys.toList().forEach { runCatching { vault.consumeSingleView(it) } } }
    }
    return direct
}

/** Textes ouverts dans la conversation : [basculer] ouvre (biométrie si activée) ou remélange. */
internal class TextesOuverts(val ouverts: Map<String, TexteOuvert>, val photos: Map<String, PhotoClaire>, val choisi: String?, val basculer: (String) -> Unit)

/**
 * Lecture d'un texte sur place. Mêmes règles que l'écran d'ouverture : biométrie, « ouvert » noté AVANT
 * l'affichage, durée du mode, clé d'un Éclair détruite dès la fin de son unique vue ou en quittant l'écran.
 */
@Composable
internal fun rememberTextesOuverts(container: AppContainer, linkId: String, biometrie: Boolean, simple: Boolean, listState: LazyListState, onStatus: (String?) -> Unit): TextesOuverts {
    val vault = container.vault
    val remote = container.transport.isRemote
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ouverts = remember(linkId) { mutableStateMapOf<String, TexteOuvert>() }
    val enCours = remember(linkId) { HashSet<String>() }
    val uneVue = remember(linkId) { HashSet<String>() }
    val photos = remember(linkId) { mutableStateMapOf<String, PhotoClaire>() }
    var choisi by remember(linkId) { mutableStateOf<String?>(null) }
    val simpleActuel by rememberUpdatedState(simple)

    fun fermer(id: String) {
        val o = ouverts[id] ?: return
        if (o.clair == null) return
        ouverts[id] = TexteOuvert(o.cipher, null, 0, o.revision)
        if (uneVue.remove(id)) vault.consumeSingleView(id)
        scope.launch { delay(TriLettres.FERMETURE_MS); ouverts.remove(id) }
    }

    /** [auto] : ouverture silencieuse du mode simple. */
    fun ouvrir(m: ChatMessage, auto: Boolean = false) {
        val media = m.media ?: return
        if (m.mode.singleView && (m.opened || m.fromMe)) { onStatus(Tr.s(R.string.eclair_ce_message_ne_ouvre)); return }
        if (!enCours.add(m.id)) return
        fun go() {
            // Ouverture notée AVANT l'affichage : un retrait arrivant maintenant sera refusé (déjà ouvert).
            if (!m.fromMe) {
                if (m.mode.singleView) uneVue.add(m.id)
                vault.markOpened(m.id)
                if (remote) scope.launch { container.messenger.markOpened(m) }
            }
            scope.launch {
                val plain = if (remote) container.messenger.openPayload(m).getOrNull()
                else withContext(Dispatchers.Default) { runCatching { media.open() }.getOrNull() }
                enCours.remove(m.id)
                if (plain == null) { if (!auto) onStatus(Tr.s(R.string.dechiffrement_impossible)); return@launch }
                if (auto && !simpleActuel) { plain.fill(0); return@launch } // retour en sécurité entre-temps
                val clair = InputRules.displayText(String(plain, Charsets.UTF_8))
                plain.fill(0)
                // La version ouverte est celle du coffre maintenant, pas forcément celle que l'écran tenait.
                val lu = vault.message(m.id) ?: m
                if (!m.fromMe && lu.revision != m.revision) vault.markOpened(m.id)
                val cipher = lu.media?.ciphertext ?: media.ciphertext
                if (auto) { ouverts[m.id] = TexteOuvert(cipher, clair, -1, lu.revision); return@launch }
                onStatus(null)
                val fin = SystemClock.elapsedRealtime() + TriLettres.DUREE_MS.toLong() + m.mode.windowMs
                ouverts[m.id] = TexteOuvert(cipher, clair, (m.mode.windowMs / 1000).toInt(), lu.revision)
                while (true) {
                    val o = ouverts[m.id]?.takeIf { it.clair != null } ?: break
                    val reste = ((fin - SystemClock.elapsedRealtime() + 999) / 1000).toInt().coerceAtMost((m.mode.windowMs / 1000).toInt())
                    if (reste <= 0) { fermer(m.id); break }
                    if (o.secondes != reste) ouverts[m.id] = TexteOuvert(o.cipher, o.clair, reste, o.revision)
                    delay(250)
                }
            }
        }
        val activity = context.fragmentActivity()
        if (!auto && !simple && biometrie && activity != null && BiometricGate.isAvailable(activity)) BiometricGate.prompt(activity) { ok ->
            if (ok) go() else { enCours.remove(m.id); onStatus(Tr.s(R.string.ouverture_annulee)) }
        } else go()
    }

    // Modifié pendant qu'il est ouvert : le nouveau texte prend la place de l'ancien, sans prolonger la lecture.
    LaunchedEffect(linkId) {
        vault.messages.collect { liste ->
            for (m in liste) {
                val o = ouverts[m.id] ?: continue
                if (o.clair == null || o.revision == m.revision || m.media == null) continue
                val plain = container.messenger.openPayload(m).getOrNull() ?: continue
                val clair = InputRules.displayText(String(plain, Charsets.UTF_8))
                plain.fill(0)
                val lu = vault.message(m.id) ?: continue
                val encore = ouverts[m.id]?.takeIf { it.clair != null } ?: continue // refermé entre-temps
                if (!m.fromMe) vault.markOpened(m.id)
                ouverts[m.id] = TexteOuvert(lu.media?.ciphertext ?: encore.cipher, clair, encore.secondes, lu.revision)
            }
        }
    }

    /** Photo du mode simple : déchiffrée en mémoire, réduite à la taille de la bulle. */
    fun chargerPhoto(m: ChatMessage) {
        PhotosClaires.get(m.id)?.let { photos[m.id] = it; return }
        val media = m.media ?: return
        if (!enCours.add(m.id)) return
        if (!m.fromMe) {
            vault.markOpened(m.id)
            if (remote) scope.launch { container.messenger.markOpened(m) }
        }
        scope.launch {
            val plain = if (remote) container.messenger.openPayload(m).getOrNull()
            else withContext(Dispatchers.Default) { runCatching { media.open() }.getOrNull() }
            val bmp = plain?.let { p -> withContext(Dispatchers.Default) { runCatching { BitmapLoader.decodeRecue(p, maxDim = 720) }.getOrNull() }.also { p.fill(0) } }
            // Un échec n'est pas réessayé en boucle : l'identifiant reste dans [enCours] jusqu'au prochain passage.
            if (bmp == null || !simpleActuel) return@launch
            enCours.remove(m.id)
            photos[m.id] = PhotoClaire(bmp).also { PhotosClaires.put(m.id, it) }
        }
    }

    // Mode simple : ce qui est réellement à l'écran s'ouvre tout seul. Jamais un Éclair (une seule vue).
    LaunchedEffect(linkId, simple) {
        if (!simple) {
            choisi = null
            photos.clear()
            enCours.clear()
            ouverts.filterValues { it.secondes < 0 }.keys.toList().forEach { fermer(it) }
            return@LaunchedEffect
        }
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.map { it.key } }.collect { keys ->
            for (k in keys) {
                val m = (k as? String)?.let { vault.message(it) } ?: continue
                if (m.retracted || m.media == null || m.mode.singleView) continue
                if (m.kind == Kind.TEXT && m.forme == Forme.TEXTE && m.id !in ouverts && EmojiOnly.of(m.media) == null) ouvrir(m, auto = true)
                if (m.kind == Kind.IMAGE && m.id !in photos) chargerPhoto(m)
            }
        }
    }

    Surveiller(ouverts.values.any { it.clair != null && it.secondes >= 0 }) {
        ouverts.filterValues { it.clair != null && it.secondes >= 0 }.keys.toList().forEach { fermer(it) }
    }

    DisposableEffect(linkId) {
        // Écran quitté ou appli verrouillée : l'unique vue d'un Éclair est terminée, plus aucun clair affiché.
        onDispose {
            uneVue.toList().forEach { runCatching { vault.consumeSingleView(it) } }
            uneVue.clear()
            ouverts.clear()
            photos.clear()
        }
    }
    return TextesOuverts(ouverts, photos, choisi) { id ->
        val o = ouverts[id]
        if (o != null && o.secondes < 0 && o.clair != null) choisi = if (choisi == id) null else id
        else if (o != null) fermer(id) else vault.message(id)?.let { ouvrir(it) }
    }
}

internal tailrec fun android.content.Context.fragmentActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
    is android.content.ContextWrapper -> baseContext.fragmentActivity()
    else -> null
}

@Composable
fun IconBubble(icon: String, tint: Color = TColors.Text2, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).clip(CircleShape).background(TColors.Card).border(1.dp, Color.White.copy(alpha = 0.07f), CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { TIcon(icon, tint = tint, size = 19.dp) }
}

/** Aperçu verrouillé : pièces de bruit (dérivé du chiffré) posées en place. */
@Composable
fun NoisePreview(ciphertext: ByteArray) {
    val engine = remember(ciphertext) { PuzzleEngine(240, 300, 48, seed = ciphertext.contentHashCode().toLong()).also { it.prepare(ciphertext); it.assembleNoise() } }
    DisposableEffect(engine) { onDispose { engine.release() } }
    PuzzleCanvas(engine, animKey = null, modifier = Modifier.width(220.dp).aspectRatio(0.8f).clip(RoundedCornerShape(14.dp)))
}

@Composable
fun WaveBars(bars: FloatArray, progress: Float, locked: Boolean, modifier: Modifier = Modifier.width(240.dp).height(46.dp)) {
    Canvas(modifier) {
        val n = bars.size
        if (n == 0) return@Canvas
        val bw = size.width / n
        for (i in 0 until n) {
            val h = maxOf(3f, bars[i] * size.height * 0.9f)
            val color = when {
                locked -> TColors.Dim
                i.toFloat() / n < progress -> TColors.Jade
                else -> TColors.Text2
            }
            drawRoundRect(color, Offset(i * bw + bw * 0.2f, (size.height - h) / 2), Size(bw * 0.6f, h), CornerRadius(2f, 2f))
        }
    }
}

// ============================================================ 3 · Ouverture d'un message (reconstruction)

/**
 * Message ouvert en plein écran qui ne vient pas d'une conversation à deux (Cercle) : mêmes règles d'ouverture,
 * seuls changent l'endroit où il est lu et celui où l'on note qu'il est ouvert.
 */
class SourceOuverture(
    val message: ChatMessage,
    val de: String,
    val lire: suspend () -> ByteArray?,
    val lireVideo: suspend () -> com.spiritua.tessera.media.SealedVideo?,
    val noterOuvert: () -> Unit,
    /** Éclair : détruit la clé après l'unique vue. */
    val consommer: () -> Unit,
)

@Composable
fun OpenMessageScreen(
    container: AppContainer,
    activity: FragmentActivity,
    messageId: String,
    onBack: () -> Unit,
    onShare: (() -> Unit)?,
    onReport: ((linkId: String, messageId: String) -> Unit)? = null,
    source: SourceOuverture? = null,
) {
    val found = remember(messageId) { source?.message ?: container.vault.message(messageId) }
    val account by container.account.state.collectAsStateWithLifecycle()
    val media = found?.media
    if (found == null || media == null) {
        Backdrop { Column(Modifier.padding(24.dp)) { TopBar(stringResource(R.string.message), stringResource(R.string.efface_ou_retire), onBack = onBack) } }
        return
    }
    val message: ChatMessage = found
    if (message.kind == Kind.VIDEO) {
        VideoOpenScreen(container, activity, message, onBack, onShare, source)
        return
    }
    val remote = container.transport.isRemote
    // Mode simple : ouverture directe, sans empreinte ni compte à rebours (sauf Éclair).
    val permanent = account.simpleMode && !message.mode.singleView
    val scope = rememberCoroutineScope()
    var phase by remember { mutableIntStateOf(0) } // 0 verrouillé, 1 reconstruction, 2 ouvert, 3 rebrouillé
    var secondsLeft by remember { mutableIntStateOf(message.mode.windowMs.toInt() / 1000) }
    var animKey by remember { mutableIntStateOf(0) }
    var voiceProgress by remember { mutableFloatStateOf(0f) }
    var ecouteEnPause by remember { mutableStateOf(false) }
    var commande by remember { mutableStateOf<VoicePlayer.Commande?>(null) }
    var ecoute by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    val ctx = LocalContext.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val viewW = with(density) { (maxWidth - 40.dp).toPx() }.toInt().coerceIn(200, 2000)
        val engineW = minOf(viewW, 640)
        // Photo : moteur aux proportions de l'écran, affichée en plein écran une fois ouverte.
        val isImage = message.kind == Kind.IMAGE
        val screenRatio = if (maxWidth.value > 0f) (maxHeight / maxWidth).coerceIn(1.25f, 2.4f) else 1.25f
        val engineH = (engineW * (if (isImage) screenRatio else 1.25f)).toInt()
        val engine = remember(messageId) {
            PuzzleEngine(engineW, engineH, 400).also {
                it.prepare(media.ciphertext)
                it.peekMode = account.peekReveal && !permanent
                it.peekFraction = PeekPrefs.load(ctx)
                it.watermark = "@${account.handle.ifBlank { Tr.s(R.string.watermark_me) }} · ${SimpleDateFormat("dd/MM HH:mm", Locale.FRANCE).format(Date())}"
            }
        }
        DisposableEffect(engine) { onDispose { engine.release() } }

        fun relock() {
            engine.lock()
            ecoute?.cancel() // la voix en clair est effacée avec la lecture
            phase = 3
            animKey++
            // Éclair : une seule vue, la clé du contenu est détruite au rebrouillage.
            if (message.mode.singleView) { if (source != null) source.consommer() else container.vault.consumeSingleView(message.id) }
        }

        LaunchedEffect(phase, permanent) {
            if (phase == 2 && !permanent) {
                var end = SystemClock.elapsedRealtime() + message.mode.windowMs
                while (phase == 2) {
                    // Un vocal en cours d'écoute n'est jamais coupé : le compte à rebours ne court qu'en pause ou à la fin.
                    if (message.kind == Kind.VOICE && !ecouteEnPause) end = SystemClock.elapsedRealtime() + message.mode.windowMs
                    val left = ((end - SystemClock.elapsedRealtime()) / 1000).toInt()
                    secondsLeft = left.coerceAtLeast(0)
                    if (left <= 0) { relock(); break }
                    delay(250)
                }
            }
        }

        /** Clair du message (texte, image, PCM, fichier), déchiffré en mémoire seulement. */
        suspend fun loadPlain(): ByteArray? =
            if (source != null) source.lire()
            else if (remote) container.messenger.openPayload(message).getOrNull()
            else withContext(Dispatchers.Default) { runCatching { media.open() }.getOrNull() }

        fun markOpened() {
            if (source != null) source.noterOuvert()
            else if (remote) scope.launch { container.messenger.markOpened(message) } else container.vault.markOpened(message.id)
        }

        fun startOpen() {
            if (phase == 1 || phase == 2) return
            if (message.mode.singleView && message.opened) { error = Tr.s(R.string.eclair_ce_message_ne_ouvre); return }
            val go: () -> Unit = {
                phase = 1
                // Ouverture notée AVANT l'affichage : un retrait arrivant maintenant sera refusé (déjà ouvert).
                markOpened()
                scope.launch {
                    val plain = loadPlain()
                    if (plain == null) { error = Tr.s(R.string.dechiffrement_impossible_piece_jointe_ex); phase = 0; return@launch }
                    if (message.kind == Kind.VOICE) {
                        val pcm = DemoMedia.bytesToShorts(plain)
                        plain.fill(0)
                        val cmd = VoicePlayer.Commande {
                            scope.launch {
                                ecouteEnPause = true
                                voiceProgress = 0f
                                if (message.mode.singleView && phase == 2) relock() // Éclair : une seule écoute
                            }
                        }
                        commande = cmd
                        ecouteEnPause = false
                        phase = 2
                        ecoute = scope.launch {
                            try { VoicePlayer.play(pcm, cmd) { voiceProgress = it } } finally { pcm.fill(0) }
                        }
                        return@launch
                    }
                    val bmp = withContext(Dispatchers.Default) {
                        runCatching {
                            when (message.kind) {
                                Kind.IMAGE -> BitmapLoader.decodeRecue(plain, maxDim = engineW * 2)
                                Kind.FILE -> {
                                    val isPdf = message.mime == "application/pdf" || message.fileName?.endsWith(".pdf", ignoreCase = true) == true
                                    (if (isPdf) MediaPrep.pdfFirstPage(plain, engineW, activity.noBackupFilesDir) else null)
                                        ?: MediaPrep.fileCard(InputRules.fileName(message.fileName, Tr.s(R.string.fichier)), message.mime ?: "inconnu", plain.size.toLong(), engineW, engineH)
                                }
                                // Les textes s'ouvrent dans la conversation (rememberTextesOuverts).
                                Kind.TEXT, Kind.VOICE, Kind.VIDEO -> null
                            }
                        }.getOrNull()
                    }
                    plain.fill(0)
                    if (bmp == null) { error = Tr.s(R.string.dechiffrement_impossible); phase = 0; return@launch }
                    if (phase != 1) { bmp.recycle(); return@launch } // rebrouillé entre-temps
                    engine.reveal(bmp, SystemClock.uptimeMillis())
                    animKey++
                }
            }
            if (!account.simpleMode && account.biometricEnabled && BiometricGate.isAvailable(activity)) BiometricGate.prompt(activity) { ok -> if (ok) { go() } else { error = Tr.s(R.string.ouverture_annulee) } }
            else go()
        }

        Surveiller((phase == 1 || phase == 2) && message.kind != Kind.VOICE) { if (phase == 1 || phase == 2) relock() }

        LaunchedEffect(permanent) {
            if (permanent) startOpen()
            else {
                engine.peekMode = account.peekReveal
                if (phase == 1 || phase == 2) relock() // un cercle dessiné : tout se rebrouille
            }
        }

        val fullScreen = isImage && (phase == 1 || phase == 2)
        Backdrop {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                val from = source?.de ?: container.vault.links.value.firstOrNull { it.id == message.linkId }?.name?.let { if (remote) "@$it" else it } ?: "?"
                TopBar(stringResource(R.string.ouverture_2), stringResource(R.string.dechiffre_sur_telephone, from, hhmm(message.sentAt)), onBack = onBack) {
                    if (phase == 2 && !permanent) CountdownRing(secondsLeft, (message.mode.windowMs / 1000).toInt())
                }
                Box(Modifier.padding(horizontal = 20.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(22.dp))) {
                    if (message.kind == Kind.VOICE) {
                        Column(Modifier.fillMaxWidth().background(TColors.Card).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            WaveBars(
                                NoiseFactory.waveBars(media.ciphertext), voiceProgress, locked = phase != 2,
                                modifier = Modifier.fillMaxWidth().height(70.dp).pointerInput(phase) {
                                    if (phase == 2 && !message.mode.singleView) detectTapGestures { p -> commande?.saut = p.x / size.width }
                                },
                            )
                            if (phase == 2) {
                                Spacer(Modifier.height(12.dp))
                                BoutonLecture(ecouteEnPause) { ecouteEnPause = !ecouteEnPause; commande?.enPause = ecouteEnPause }
                            }
                            Spacer(Modifier.height(12.dp))
                            Text(if (phase == 2) stringResource(R.string.voix_dechiffree_capture_son_bloquee) else stringResource(R.string.vocal_verrouille_tu_entends_bruit), style = TType.Small)
                            Spacer(Modifier.height(10.dp))
                            GhostButton(stringResource(R.string.ecouter_verrouille_bruit), Modifier.fillMaxWidth()) {
                                scope.launch { VoicePlayer.play(VoicePlayer.scrambledNoise(media.ciphertext, 3f)) }
                            }
                        }
                    } else if (isImage) {
                        Box(Modifier.fillMaxWidth().background(TColors.Deep), contentAlignment = Alignment.Center) {
                            if (!fullScreen) PuzzleCanvas(engine, animKey, Modifier.heightIn(max = 440.dp).aspectRatio(engineW / engineH.toFloat())) { phase = 2 }
                            else Spacer(Modifier.height(440.dp))
                        }
                    } else {
                        PuzzleCanvas(engine, animKey, Modifier.fillMaxWidth().aspectRatio(engineW / engineH.toFloat()), onPeekFraction = { PeekPrefs.save(ctx, it) }) { phase = 2 }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Column(Modifier.padding(horizontal = 20.dp)) {
                    val status = when (phase) {
                        0 -> stringResource(R.string.pieces_chiffrees_bruit_vient_chiffre)
                        1 -> stringResource(R.string.pieces_se_posent)
                        2 -> if (permanent) stringResource(R.string.mode_simple_visible) else if (engine.peekMode && message.kind != Kind.VOICE) stringResource(R.string.pose_doigt_pour_reveler_rebrouillage, secondsLeft) else stringResource(R.string.rebrouillage_automatique_dans, secondsLeft)
                        else -> stringResource(R.string.rebrouille_clair_ete_efface_memoire)
                    }
                    Text(status, style = TType.Body)
                    error?.let { Text(it, style = TType.Small.copy(color = TColors.Gold)) }
                    Spacer(Modifier.height(14.dp))
                    if ((phase == 0 || phase == 3) && message.kind != Kind.VOICE && !permanent) {
                        ReglageCercle(account.peekReveal) { v ->
                            container.account.update { it.copy(peekReveal = v) }
                            engine.peekMode = v
                        }
                        Spacer(Modifier.height(14.dp))
                    }
                    if (phase == 2) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            GhostButton(stringResource(R.string.rebrouiller), Modifier.weight(1f)) { relock() }
                            if (onShare != null) GhostButton(stringResource(R.string.demander_partager), Modifier.weight(1f), onClick = onShare)
                        }
                    } else {
                        JadeButton(
                            if (phase == 3) stringResource(R.string.rassembler_nouveau) else stringResource(R.string.rassembler_pieces),
                            Modifier.fillMaxWidth(),
                            enabled = phase != 1 && !(message.mode.singleView && (phase == 3 || message.opened)),
                        ) { startOpen() }
                    }
                    if (remote && !message.fromMe && onReport != null) {
                        Spacer(Modifier.height(10.dp))
                        GhostButton(stringResource(R.string.signaler_ce_message), Modifier.fillMaxWidth(), color = TColors.Danger) { onReport(message.linkId, message.id) }
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
        if (fullScreen) {
            // Photo en plein écran : bruit partout, image seulement dans le cercle sous le doigt (si activé).
            Box(Modifier.fillMaxSize().background(Color(0xFF070908))) {
                PuzzleCanvas(
                    engine, animKey,
                    Modifier.align(Alignment.Center).fillMaxWidth().aspectRatio(engineW / engineH.toFloat()),
                    onPeekFraction = { PeekPrefs.save(ctx, it) },
                ) { phase = 2 }
                Row(
                    Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent)))
                        .statusBarsPadding().padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RoundIconButton(TIcons.Back, stringResource(R.string.retour), onClick = onBack)
                    Spacer(Modifier.weight(1f))
                    if (phase == 2 && !permanent) CountdownRing(secondsLeft, (message.mode.windowMs / 1000).toInt())
                }
                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f))))
                        .navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp),
                ) {
                    Text(
                        if (phase == 1) stringResource(R.string.pieces_se_posent)
                        else if (permanent) stringResource(R.string.mode_simple_visible)
                        else if (engine.peekMode) stringResource(R.string.pose_doigt_pour_reveler_rebrouillage, secondsLeft) + " · " + stringResource(R.string.pince_pour_agrandir_cercle)
                        else stringResource(R.string.rebrouillage_automatique_dans, secondsLeft),
                        style = TType.Small,
                    )
                    if (phase == 2) {
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            GhostButton(stringResource(R.string.rebrouiller), Modifier.weight(1f)) { relock() }
                            if (onShare != null) GhostButton(stringResource(R.string.demander_partager), Modifier.weight(1f), onClick = onShare)
                        }
                    }
                }
            }
        }
    }
}

/** Interrupteur « Regarder avec le cercle », à portée de main avant d'ouvrir une photo. */
@Composable
internal fun ReglageCercle(actif: Boolean, onChange: (Boolean) -> Unit) {
    val titre = stringResource(R.string.revelation_sous_doigt)
    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 13.dp)) {
                Text(titre, style = TType.Label)
                Text(stringResource(if (actif) R.string.cercle_actif else R.string.cercle_inactif), style = TType.Small)
            }
            TSwitch(actif, onChange, description = titre)
        }
    }
}

@Composable
fun CountdownRing(seconds: Int, total: Int) {
    Box(Modifier.size(46.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(TColors.Line, style = Stroke(3.dp.toPx()))
            drawArc(TColors.Jade, -90f, 360f * seconds / maxOf(1, total), false, style = Stroke(3.dp.toPx()))
        }
        Text("$seconds", style = TType.Label.copy(color = TColors.Jade))
    }
}

// ============================================================ 4 · Sceller et envoyer

@Composable
fun SealScreen(container: AppContainer, linkId: String, onBack: () -> Unit, onSent: () -> Unit) {
    val links by container.vault.links.collectAsStateWithLifecycle()
    val name = links.firstOrNull { it.id == linkId }?.name?.let { if (container.transport.isRemote) "@$it" else it } ?: stringResource(R.string.lien_2)
    var mode by remember { mutableStateOf(ReadMode.MURMURE) }
    var shareOnRequest by remember { mutableStateOf(true) }
    var watermark by remember { mutableStateOf(true) }
    var text by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val pal = listOf(TColors.Jade, TColors.JadeLight, TColors.Steel, TColors.Gold, TColors.Lilac)
    Backdrop {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding()) {
            TopBar(stringResource(R.string.sceller_pour, name), stringResource(R.string.n1_200_pieces_chiffrees_ici), onBack = onBack)
            Box(Modifier.fillMaxWidth().height(150.dp)) {
                Canvas(Modifier.fillMaxSize()) {
                    for (i in 0 until 22) {
                        val t = i / 22f
                        val x = (170 + t * 160 + kotlin.math.sin(i * 2.3f) * 20) / 390f * size.width
                        val y = (30 + ((i * 53) % 190)) / 220f * size.height
                        drawRoundRect(pal[i % 5].copy(alpha = 0.35f + t * 0.65f), Offset(x, y), Size(14f, 14f), CornerRadius(3f, 3f))
                    }
                }
                Column(Modifier.align(Alignment.CenterStart).padding(start = 24.dp)) {
                    Text(stringResource(R.string.contenu_est_decoupe), style = TType.Body)
                    Text(stringResource(R.string.chiffre_puis_scelle), style = TType.Body)
                }
            }
            Column(Modifier.padding(horizontal = 20.dp)) {
                TField(text, { text = it }, stringResource(R.string.message_sceller), singleLine = false, maxLength = InputRules.MESSAGE_MAX, emojis = true)
                SectionTitle(stringResource(R.string.duree_lecture))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ReadMode.entries.forEach { rm ->
                        GlassCard(Modifier.weight(1f), radius = 18.dp, selected = rm == mode, onClick = { mode = rm }) {
                            Text(rm.localLabel, style = TType.Heading)
                            Text(rm.localDetail, style = TType.Small)
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                GlassCard(Modifier.fillMaxWidth()) {
                    ToggleLine(stringResource(R.string.partage_sur_demande), stringResource(R.string.vers_autre_lien_luciole_avec), shareOnRequest) { shareOnRequest = it }
                    ToggleLine(stringResource(R.string.filigrane_au_nom, name), stringResource(R.string.visible_pendant_lecture), watermark) { watermark = it }
                    ToggleLine(stringResource(R.string.disparait_apres_24_h), stringResource(R.string.efface_deux_telephones_jamais_exportable), true, enabled = false) {}
                }
                Spacer(Modifier.height(18.dp))
                JadeButton(if (sending) stringResource(R.string.scellement) else stringResource(R.string.sceller_envoyer), Modifier.fillMaxWidth(), enabled = text.isNotBlank() && !sending) {
                    sending = true
                    error = null
                    scope.launch {
                        if (container.transport.isRemote) {
                            val r = container.messenger.sendText(linkId, InputRules.cleanText(text, InputRules.MESSAGE_MAX), mode)
                            sending = false
                            if (r.isSuccess) onSent() else error = FirebaseErrors.safe(r.exceptionOrNull(), Tr.s(R.string.envoi_impossible))
                        } else {
                            withContext(Dispatchers.Default) { container.vault.sendText(linkId, InputRules.cleanText(text, InputRules.MESSAGE_MAX), mode) }
                            sending = false
                            onSent()
                        }
                    }
                }
                error?.let { Spacer(Modifier.height(8.dp)); Text(it, style = TType.Small.copy(color = TColors.Gold)) }
                Spacer(Modifier.height(10.dp))
                Text(stringResource(R.string.serveur_ne_recoit_pieces_chiffrees), style = TType.Small)
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
fun ToggleLine(title: String, detail: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = TType.Label)
            Text(detail, style = TType.Small)
        }
        TSwitch(checked, onChange, enabled)
    }
}

/** Lecture ou pause d'un vocal ouvert. */
@Composable
private fun BoutonLecture(enPause: Boolean, onClick: () -> Unit) {
    val nom = stringResource(if (enPause) R.string.voc_reprendre else R.string.voc_pause)
    Box(
        Modifier.size(64.dp).clip(androidx.compose.foundation.shape.CircleShape).background(TColors.Lueur)
            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = nom, onClick = onClick)
            .semantics { contentDescription = nom },
        contentAlignment = Alignment.Center,
    ) {
        if (enPause) TIcon(TIcons.Play, tint = TColors.Encre, size = 24.dp, filled = true)
        else TIcon("M9 6v12M15 6v12", tint = TColors.Encre, size = 26.dp, stroke = 3.4f)
    }
}
