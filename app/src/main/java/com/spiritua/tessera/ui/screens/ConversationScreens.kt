package com.spiritua.tessera.ui.screens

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
import com.spiritua.tessera.messaging.Messenger
import java.util.concurrent.atomic.AtomicBoolean
import android.graphics.Canvas as ACanvas
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spiritua.tessera.audio.VoicePlayer
import com.spiritua.tessera.data.ChatMessage
import com.spiritua.tessera.data.DemoMedia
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
import com.spiritua.tessera.ui.components.TopBar
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.emoji.EmojiCatalog
import com.spiritua.tessera.ui.emoji.EmojiGlyph
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun hhmm(t: Long): String = SimpleDateFormat("HH:mm", Locale.FRANCE).format(Date(t))

/** Texte « brouillé » affiché à la place d'un texte scellé : dérivé du CHIFFRÉ, jamais du clair. */
fun scrambledText(ciphertext: ByteArray, words: Int = 10): String {
    val alphabet = "abcdefghijkmnopqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ0123456789"
    val sb = StringBuilder()
    var idx = 0
    repeat(words) { w ->
        val len = 2 + (ciphertext.getOrElse(w) { 3 }.toInt() and 3)
        repeat(len) {
            val b = ciphertext.getOrElse(idx++ % maxOf(1, ciphertext.size)) { 0 }.toInt() and 0xFF
            sb.append(alphabet[b % alphabet.length])
        }
        if (w < words - 1) sb.append(' ')
    }
    return sb.toString()
}

// ============================================================ 2 · Conversation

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
    var draft by remember { mutableStateOf("") }
    var showEmoji by remember { mutableStateOf(false) }
    var showAttach by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var status by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf(false) }
    var recSeconds by remember { mutableIntStateOf(0) }
    var recLevel by remember { mutableFloatStateOf(0f) }
    val recStop = remember { AtomicBoolean(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val engine by produceState<ShorthandEngine?>(null) { value = runCatching { container.shorthand.get() }.getOrNull() }
    val canSend = !remote || (contact != null && contact.status == Contact.ACTIVE && !contact.keyChanged && !contact.blocked && contact.ak != null)

    LaunchedEffect(Unit) {
        if (!remote) withContext(Dispatchers.Default) { container.vault.seedDemo() }
        while (true) { delay(1000); now = System.currentTimeMillis() }
    }
    if (remote) {
        // Clé publiée toujours identique à la clé épinglée ? (sinon : alerte, envoi bloqué)
        LaunchedEffect(linkId) { container.messenger.checkIdentity(linkId) }
        // Suivi en direct des messages envoyés (ouvert, retrait accepté ou refusé).
        val trackKey = messages.filter { it.fromMe }.joinToString(",") { "${it.id}:${it.retractState}" }
        LaunchedEffect(linkId, trackKey) { container.messenger.trackSent(linkId) }
    }

    fun sendMedia(kind: Kind, bytes: ByteArray, mime: String?, name: String?) {
        sending = true
        status = Tr.s(R.string.chiffrement)
        scope.launch {
            val r = container.messenger.sendMedia(linkId, kind, bytes, mime, name, mode) { done, total -> status = progressLabel(done, total) }
            bytes.fill(0)
            status = if (r.isSuccess) null else (FirebaseErrors.safe(r.exceptionOrNull(), Tr.s(R.string.envoi_impossible)))
            sending = false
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
            scope.launch {
                val r = sendVideo(container, context, linkId, uri, mode) { status = it }
                status = if (r.isSuccess) null else (FirebaseErrors.safe(r.exceptionOrNull(), Tr.s(R.string.envoi_impossible)))
                sending = false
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
        recording = true
        recSeconds = 0
        scope.launch {
            val pcm = runCatching { VoiceRecorder.record(recStop) { lvl, sec -> recLevel = lvl; recSeconds = sec } }.getOrNull()
            recording = false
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

    Backdrop {
        Column(Modifier.fillMaxSize().imePadding()) {
            TopBar(
                title = link?.name?.let { if (remote) "@$it" else it } ?: stringResource(R.string.lien),
                subtitle = when {
                    contact?.keyChanged == true -> stringResource(R.string.cle_securite_changee_2)
                    link?.verified == true -> stringResource(R.string.empreinte_verifiee_sceau_comete)
                    else -> stringResource(R.string.empreinte_verifier)
                },
                onBack = onBack,
            ) {
                IconBubble(TIcons.Phone) { onCall(false) }
                Spacer(Modifier.width(8.dp))
                IconBubble(TIcons.Video) { onCall(true) }
                Spacer(Modifier.width(8.dp))
                if (remote) {
                    IconBubble(TIcons.Piece, tint = TColors.Gold, onClick = onChallenge)
                    Spacer(Modifier.width(8.dp))
                }
                IconBubble(TIcons.Gear, onClick = onContact)
            }
            if (remote && contact != null) {
                Column(Modifier.padding(horizontal = 16.dp)) {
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
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Pill(stringResource(R.string.today), TColors.Text2) } }
                items(messages, key = { it.id }) { m ->
                    MessageBubble(
                        m, now, account.readStatusVisible,
                        onOpen = { onOpen(m.id) },
                        onRetract = {
                            if (!remote) {
                                container.vault.retract(m.id)
                            } else {
                                scope.launch { container.messenger.retract(m.id).onFailure { status = FirebaseErrors.safe(it, Tr.s(R.string.action_impossible)) } }
                            }
                        },
                    )
                }
            }
            status?.let {
                Text(it, style = TType.Small.copy(color = TColors.Gold), modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            }
            if (showEmoji) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EmojiCatalog.quick.forEach { e -> Box(Modifier.clickable { draft += " :${e.id}: " }) { EmojiGlyph(e, 40.dp) } }
                }
            }
            if (showAttach && remote && canSend) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    AttachAction(TIcons.Image, stringResource(R.string.galerie)) {
                        showAttach = false
                        container.sessionLock.beginExternal()
                        pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                    AttachAction(TIcons.Camera, stringResource(R.string.photo)) { showAttach = false; onCamera() }
                    AttachAction(TIcons.Play, stringResource(R.string.video)) {
                        showAttach = false
                        container.sessionLock.beginExternal()
                        pickVideo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                    }
                    AttachAction(TIcons.Video, stringResource(R.string.filmer)) { showAttach = false; onVideoCamera() }
                    AttachAction(TIcons.Mic, stringResource(R.string.vocal)) {
                        showAttach = false
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                            startRecording()
                        } else {
                            container.sessionLock.beginExternal()
                            micPermission.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    }
                    AttachAction(TIcons.File, stringResource(R.string.fichier)) {
                        showAttach = false
                        container.sessionLock.beginExternal()
                        pickFile.launch(arrayOf("*/*"))
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ReadMode.entries.forEach { rm ->
                    val on = rm == mode
                    Box(
                        Modifier.clip(RoundedCornerShape(50)).background(if (on) TColors.CardSelected else TColors.Card)
                            .border(1.dp, if (on) TColors.Jade else TColors.Line, RoundedCornerShape(50))
                            .clickable { mode = rm }.padding(horizontal = 12.dp, vertical = 6.dp),
                    ) { Text(rm.chipLabel, style = TType.Small.copy(color = if (on) TColors.Text else TColors.Muted, fontWeight = FontWeight.SemiBold)) }
                }
            }
            if (recording) {
                Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(12.dp).clip(CircleShape).background(TColors.Jade.copy(alpha = 0.4f + recLevel.coerceIn(0f, 1f) * 0.6f)))
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.vocal_1_00_enregistre_memoire, RetractionRule.formatCountdown(recSeconds)), style = TType.Small, modifier = Modifier.weight(1f))
                    Box(
                        Modifier.size(46.dp).clip(CircleShape).background(TColors.Jade).clickable { recStop.set(true) },
                        contentAlignment = Alignment.Center,
                    ) { TIcon(TIcons.Send, tint = TColors.Bg, size = 20.dp) }
                }
            } else {
                Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconBubble(TIcons.Smile) { showEmoji = !showEmoji }
                    if (remote) {
                        Spacer(Modifier.width(8.dp))
                        IconBubble(TIcons.Plus, tint = if (canSend) TColors.JadeLight else TColors.Dim) { if (canSend) showAttach = !showAttach }
                    }
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.weight(1f)) {
                        TField(
                            draft,
                            { new ->
                                val e = engine
                                draft = if (account.shorthandEnabled && e != null) e.onTextChanged(draft, new) ?: new else new
                            },
                            if (account.shorthandEnabled) stringResource(R.string.message_abrege_bjr_espace) else stringResource(R.string.message),
                            singleLine = false,
                            maxLength = InputRules.MESSAGE_MAX,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    IconBubble(TIcons.Piece, onClick = onSeal)
                    Spacer(Modifier.width(8.dp))
                    val ready = draft.isNotBlank() && canSend && !sending
                    Box(
                        Modifier.size(46.dp).clip(CircleShape).background(if (ready) TColors.Jade else TColors.Line)
                            .clickable(enabled = ready) {
                                val text = InputRules.cleanText(draft, InputRules.MESSAGE_MAX)
                                if (text.isEmpty()) { draft = ""; return@clickable }
                                if (!remote) {
                                    container.vault.sendText(linkId, text, mode)
                                    draft = ""
                                } else {
                                    sending = true
                                    status = Tr.s(R.string.scellement)
                                    scope.launch {
                                        val r = container.messenger.sendText(linkId, text, mode)
                                        if (r.isSuccess) { draft = ""; status = null } else status = FirebaseErrors.safe(r.exceptionOrNull(), Tr.s(R.string.envoi_impossible))
                                        sending = false
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) { TIcon(TIcons.Send, tint = TColors.Bg, size = 20.dp) }
                }
            }
        }
    }
}

@Composable
fun IconBubble(icon: String, tint: Color = TColors.Text2, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).clip(CircleShape).background(TColors.Card).border(1.dp, Color.White.copy(alpha = 0.07f), CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { TIcon(icon, tint = tint, size = 19.dp) }
}

private fun kindLabel(kind: Kind): String = when (kind) {
    Kind.IMAGE -> Tr.s(R.string.image_scellee)
    Kind.VOICE -> Tr.s(R.string.vocal_scelle)
    Kind.FILE -> Tr.s(R.string.fichier_scelle)
    Kind.VIDEO -> Tr.s(R.string.video_scellee)
    Kind.TEXT -> Tr.s(R.string.texte_scelle)
}

@Composable
private fun MessageBubble(m: ChatMessage, now: Long, readVisible: Boolean, onOpen: () -> Unit, onRetract: () -> Unit) {
    val align = if (m.fromMe) Alignment.CenterEnd else Alignment.CenterStart
    val canOpen = !m.fromMe && !m.retracted && m.media != null && !(m.opened && m.mode.singleView)
    Box(Modifier.fillMaxWidth(), contentAlignment = align) {
        GlassCard(Modifier.widthIn(max = 300.dp), radius = 20.dp, selected = !m.fromMe && !m.opened && !m.retracted, onClick = if (canOpen) onOpen else null) {
            when {
                m.retracted -> Text(stringResource(R.string.message_retire), style = TType.Body.copy(color = TColors.Muted))
                m.fromMe -> {
                    Text(scrambledText(m.media?.ciphertext ?: ByteArray(0), 7), style = TType.Body.copy(fontFamily = FontFamily.Monospace, color = TColors.Text2))
                    Spacer(Modifier.height(6.dp))
                    Text(stringResource(R.string.envoye, kindLabel(m.kind), hhmm(m.sentAt)), style = TType.Small)
                    val verdict = RetractionRule.senderCheck(m.sentAt, now, senderHidesReadStatus = !readVisible)
                    when {
                        m.retractState == Retract.PENDING -> Text(stringResource(R.string.retrait_demande_telephone_contact_decide), style = TType.Small.copy(color = TColors.Gold))
                        m.retractState == Retract.REFUSED -> Text(stringResource(R.string.retrait_refuse_deja_ouvert), style = TType.Small.copy(color = TColors.Gold))
                        m.openedByPeer -> Text(stringResource(R.string.ouvert), style = TType.Small.copy(color = TColors.JadeLight))
                        verdict == RetractionRule.Verdict.ALLOWED -> {
                            Text(stringResource(R.string.non_ouvert), style = TType.Small.copy(color = TColors.Gold))
                            Spacer(Modifier.height(6.dp))
                            Pill(stringResource(R.string.retirer, RetractionRule.formatCountdown(RetractionRule.secondsLeft(m.sentAt, now))), TColors.Jade, Modifier.clickable(onClick = onRetract))
                        }
                        verdict == RetractionRule.Verdict.READ_STATUS_HIDDEN ->
                            Text(stringResource(R.string.retrait_impossible_statut_lu_est), style = TType.Small)
                        else -> Text(expiryLabel(m.sentAt, now), style = TType.Small)
                    }
                }
                m.opened && m.kind == Kind.TEXT && !m.mode.singleView -> {
                    Text(stringResource(R.string.message_lu_rebrouille), style = TType.Label.copy(color = TColors.Text2))
                    Text(stringResource(R.string.touche_pour_relire, hhmm(m.sentAt), m.mode.localLabel, m.mode.localDetail), style = TType.Small)
                }
                else -> {
                    when (m.kind) {
                        Kind.IMAGE, Kind.VIDEO -> NoisePreview(m.media?.ciphertext ?: ByteArray(0))
                        Kind.VOICE -> WaveBars(NoiseFactory.waveBars(m.media?.ciphertext ?: ByteArray(0)), 0f, locked = true)
                        Kind.FILE -> Row(verticalAlignment = Alignment.CenterVertically) {
                            TIcon(TIcons.File, tint = TColors.JadeLight)
                            Spacer(Modifier.width(8.dp))
                            Text(scrambledText(m.media?.ciphertext ?: ByteArray(0), 3), style = TType.Body.copy(fontFamily = FontFamily.Monospace, color = TColors.JadeLight))
                        }
                        else -> Text(scrambledText(m.media?.ciphertext ?: ByteArray(0)), style = TType.Body.copy(fontFamily = FontFamily.Monospace, color = TColors.JadeLight))
                    }
                    Spacer(Modifier.height(8.dp))
                    val size = if (m.kind == Kind.FILE && m.size > 0) " · ${MediaPrep.humanSize(m.size)}" else ""
                    Text("${kindLabel(m.kind)}$size · ${hhmm(m.sentAt)} · ${expiryLabel(m.sentAt, now)}", style = TType.Small)
                    Text(if (m.opened && m.mode.singleView) stringResource(R.string.eclair_deja_vu) else stringResource(R.string.maintenir_pour_ouvrir, m.mode.localLabel), style = TType.Small.copy(color = TColors.Jade))
                }
            }
        }
    }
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

/** Rend un texte en image (pour le reconstruire en puzzle comme une photo). */
private fun textBitmap(text: String, w: Int, h: Int): Bitmap {
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = ACanvas(bmp)
    c.drawColor(0xFF141716.toInt())
    val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply { color = 0xFFF3F5F4.toInt(); textSize = w / 13f }
    val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, (w * 0.84f).toInt())
        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
        .setLineSpacing(0f, 1.15f)
        .build()
    c.save()
    c.translate(w * 0.08f, (h - layout.height) / 2f)
    layout.draw(c)
    c.restore()
    return bmp
}

@Composable
fun OpenMessageScreen(
    container: AppContainer,
    activity: FragmentActivity,
    messageId: String,
    onBack: () -> Unit,
    onShare: () -> Unit,
    onReport: ((linkId: String, messageId: String) -> Unit)? = null,
) {
    val found = remember(messageId) { container.vault.message(messageId) }
    val account by container.account.state.collectAsStateWithLifecycle()
    val media = found?.media
    if (found == null || media == null) {
        Backdrop { Column(Modifier.padding(24.dp)) { TopBar(stringResource(R.string.message), stringResource(R.string.efface_ou_retire), onBack = onBack) } }
        return
    }
    val message: ChatMessage = found
    if (message.kind == Kind.VIDEO) {
        VideoOpenScreen(container, activity, message, onBack, onShare)
        return
    }
    val remote = container.transport.isRemote
    val scope = rememberCoroutineScope()
    var phase by remember { mutableIntStateOf(0) } // 0 verrouillé, 1 reconstruction, 2 ouvert, 3 rebrouillé
    var secondsLeft by remember { mutableIntStateOf(message.mode.windowMs.toInt() / 1000) }
    var animKey by remember { mutableIntStateOf(0) }
    var voiceProgress by remember { mutableFloatStateOf(0f) }
    var error by remember { mutableStateOf<String?>(null) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val viewW = with(density) { (maxWidth - 40.dp).toPx() }.toInt().coerceIn(200, 2000)
        val engineW = minOf(viewW, 640)
        val engineH = (engineW * 1.25f).toInt()
        val engine = remember(messageId) {
            PuzzleEngine(engineW, engineH, if (message.kind == Kind.TEXT) 160 else 400).also {
                it.prepare(media.ciphertext)
                it.peekMode = account.peekReveal
                it.watermark = "@${account.handle.ifBlank { Tr.s(R.string.watermark_me) }} · ${SimpleDateFormat("dd/MM HH:mm", Locale.FRANCE).format(Date())}"
            }
        }
        DisposableEffect(engine) { onDispose { engine.release() } }

        fun relock() {
            engine.lock()
            phase = 3
            animKey++
            // Éclair : une seule vue, la clé du contenu est détruite au rebrouillage.
            if (message.mode.singleView) container.vault.consumeSingleView(message.id)
        }

        LaunchedEffect(phase) {
            if (phase == 2) {
                val end = SystemClock.elapsedRealtime() + message.mode.windowMs
                while (phase == 2) {
                    val left = ((end - SystemClock.elapsedRealtime()) / 1000).toInt()
                    secondsLeft = left.coerceAtLeast(0)
                    if (left <= 0) { relock(); break }
                    delay(250)
                }
            }
        }

        /** Clair du message (texte, image, PCM, fichier), déchiffré en mémoire seulement. */
        suspend fun loadPlain(): ByteArray? =
            if (remote) container.messenger.openPayload(message).getOrNull()
            else withContext(Dispatchers.Default) { runCatching { media.open() }.getOrNull() }

        fun markOpened() {
            if (remote) scope.launch { container.messenger.markOpened(message) } else container.vault.markOpened(message.id)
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
                        phase = 2
                        VoicePlayer.play(pcm) { voiceProgress = it }
                        pcm.fill(0)
                        return@launch
                    }
                    val bmp = withContext(Dispatchers.Default) {
                        runCatching {
                            when (message.kind) {
                                Kind.IMAGE -> BitmapLoader.decode(plain, maxDim = engineW * 2)
                                Kind.TEXT -> textBitmap(InputRules.displayText(String(plain, Charsets.UTF_8)), engineW, engineH)
                                Kind.FILE -> {
                                    val isPdf = message.mime == "application/pdf" || message.fileName?.endsWith(".pdf", ignoreCase = true) == true
                                    (if (isPdf) MediaPrep.pdfFirstPage(plain, engineW, activity.noBackupFilesDir) else null)
                                        ?: MediaPrep.fileCard(InputRules.fileName(message.fileName, Tr.s(R.string.fichier)), message.mime ?: "inconnu", plain.size.toLong(), engineW, engineH)
                                }
                                Kind.VOICE, Kind.VIDEO -> null
                            }
                        }.getOrNull()
                    }
                    plain.fill(0)
                    if (bmp == null) { error = Tr.s(R.string.dechiffrement_impossible); phase = 0; return@launch }
                    engine.reveal(bmp, SystemClock.uptimeMillis())
                    animKey++
                }
            }
            if (account.biometricEnabled && BiometricGate.isAvailable(activity)) BiometricGate.prompt(activity) { ok -> if (ok) { go() } else { error = Tr.s(R.string.ouverture_annulee) } }
            else go()
        }

        Backdrop {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                val from = container.vault.links.value.firstOrNull { it.id == message.linkId }?.name?.let { if (remote) "@$it" else it } ?: "?"
                TopBar(stringResource(R.string.ouverture_2), stringResource(R.string.dechiffre_sur_telephone, from, hhmm(message.sentAt)), onBack = onBack) {
                    if (phase == 2) CountdownRing(secondsLeft, (message.mode.windowMs / 1000).toInt())
                }
                Box(Modifier.padding(horizontal = 20.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(22.dp))) {
                    if (message.kind == Kind.VOICE) {
                        Column(Modifier.fillMaxWidth().background(TColors.Card).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            WaveBars(NoiseFactory.waveBars(media.ciphertext), voiceProgress, locked = phase != 2, modifier = Modifier.fillMaxWidth().height(70.dp))
                            Spacer(Modifier.height(12.dp))
                            Text(if (phase == 2) stringResource(R.string.voix_dechiffree_capture_son_bloquee) else stringResource(R.string.vocal_verrouille_tu_entends_bruit), style = TType.Small)
                            Spacer(Modifier.height(10.dp))
                            GhostButton(stringResource(R.string.ecouter_verrouille_bruit), Modifier.fillMaxWidth()) {
                                scope.launch { VoicePlayer.play(VoicePlayer.scrambledNoise(media.ciphertext, 3f)) }
                            }
                        }
                    } else {
                        PuzzleCanvas(engine, animKey, Modifier.fillMaxWidth().aspectRatio(engineW / engineH.toFloat())) { phase = 2 }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Column(Modifier.padding(horizontal = 20.dp)) {
                    val status = when (phase) {
                        0 -> stringResource(R.string.pieces_chiffrees_bruit_vient_chiffre)
                        1 -> stringResource(R.string.pieces_se_posent)
                        2 -> if (engine.peekMode && message.kind != Kind.VOICE) stringResource(R.string.pose_doigt_pour_reveler_rebrouillage, secondsLeft) else stringResource(R.string.rebrouillage_automatique_dans, secondsLeft)
                        else -> stringResource(R.string.rebrouille_clair_ete_efface_memoire)
                    }
                    Text(status, style = TType.Body)
                    error?.let { Text(it, style = TType.Small.copy(color = TColors.Gold)) }
                    Spacer(Modifier.height(14.dp))
                    if (phase == 2) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            GhostButton(stringResource(R.string.rebrouiller), Modifier.weight(1f)) { relock() }
                            GhostButton(stringResource(R.string.demander_partager), Modifier.weight(1f), onClick = onShare)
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
                TField(text, { text = it }, stringResource(R.string.message_sceller), singleLine = false, maxLength = InputRules.MESSAGE_MAX)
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
