package com.spiritua.tessera.ui.screens

import com.spiritua.tessera.security.InputRules
import com.spiritua.tessera.transport.firebase.FirebaseErrors
import com.spiritua.tessera.R
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.res.pluralStringResource
import com.spiritua.tessera.i18n.Tr
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.spiritua.tessera.data.Contact
import com.spiritua.tessera.data.Kind
import com.spiritua.tessera.di.AppContainer
import com.spiritua.tessera.domain.ReadMode
import com.spiritua.tessera.media.MediaPrep
import com.spiritua.tessera.ui.components.Avatar
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.CameraPreview
import com.spiritua.tessera.ui.components.GhostButton
import com.spiritua.tessera.ui.components.GlassCard
import com.spiritua.tessera.ui.components.JadeButton
import com.spiritua.tessera.ui.components.LField
import com.spiritua.tessera.ui.components.LueurButton
import com.spiritua.tessera.ui.components.PhotoTaker
import com.spiritua.tessera.ui.components.Pill
import com.spiritua.tessera.ui.components.QrImage
import com.spiritua.tessera.ui.components.QrScanner
import com.spiritua.tessera.ui.components.SectionTitle
import com.spiritua.tessera.ui.components.TField
import com.spiritua.tessera.ui.components.TIcon
import com.spiritua.tessera.ui.components.TIcons
import com.spiritua.tessera.ui.components.TopBar
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import com.spiritua.tessera.messaging.ContactQr
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ============================================================ Vos proches (planche 11) : entrées QR / @pseudo, demandes, liste

/**
 * « Vos proches » : Scanner un QR (en face à face, ouvre [onQr]), Par @pseudo (panneau sur place), demandes reçues
 * ([ContactRequestCard], logique inchangée), puis la liste avec le sceau « Vu en vrai » (vérifié en face à face).
 */
@Composable
fun AddContactScreen(
    container: AppContainer,
    onBack: (() -> Unit)?,
    onScan: () -> Unit,
    onQr: () -> Unit = onScan,
    onContact: (String) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val contacts by container.vault.contacts.collectAsStateWithLifecycle()
    var pseudoOpen by remember { mutableStateOf(false) }
    var handle by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    val incoming = contacts.filter { it.status == Contact.RECEIVED && !it.blocked }
    val proches = contacts
        .filter { (it.status == Contact.ACTIVE || it.status == Contact.SENT) && !it.blocked }
        .sortedBy { it.handle.lowercase() }
        .map { c ->
            ProcheLigne(
                uid = c.uid, name = "@${c.handle}", handle = null,
                etat = when {
                    c.status == Contact.SENT -> ProcheEtat.Envoyee
                    c.verified -> ProcheEtat.VuEnVrai
                    else -> ProcheEtat.ParPseudo
                },
            )
        }
    val pseudoPanel: (@Composable ColumnScope.() -> Unit)? = if (!pseudoOpen) null else { {
            LField(
                handle, { handle = InputRules.normalizeHandleTyping(it) },
                label = stringResource(R.string.b2_pseudo_label), placeholder = stringResource(R.string.pseudo_exact),
                imeAction = ImeAction.Done, maxLength = InputRules.HANDLE_FIELD_MAX,
            )
            Spacer(Modifier.height(13.dp))
            val failed = info?.second == false
            LueurButton(
                when {
                    busy -> stringResource(R.string.envoi_scelle)
                    failed -> stringResource(R.string.diag_reessayer)
                    else -> stringResource(R.string.envoyer_demande)
                },
                Modifier.fillMaxWidth(), enabled = !busy && handle.removePrefix("@").length >= 3,
            ) {
                busy = true
                info = null
                scope.launch {
                    try {
                        val r = container.messenger.requestByHandle(handle)
                        info = r.fold(
                            { h -> Tr.s(R.string.b2_demande_envoyee_a, h) to true },
                            { e -> FirebaseErrors.safe(e, Tr.s(R.string.envoi_impossible)) to false },
                        )
                        if (r.isSuccess) handle = ""
                    } finally {
                        busy = false
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.b2_pseudo_aide), style = TType.Aide)
            info?.let { (msg, ok) ->
                Spacer(Modifier.height(8.dp))
                Text(msg, style = TType.T13.copy(color = if (ok) TColors.Lueur else TColors.Or))
            }
    } }
    ProchesView(
        proches = proches,
        onScanQr = onQr,
        onPseudo = { pseudoOpen = !pseudoOpen },
        onProche = onContact,
        onBack = onBack,
        bottomSpace = 34.dp,
        demandes = {
            incoming.forEach { ContactRequestCard(container, it) }
        },
        pseudoPanel = pseudoPanel,
    )
}

// ============================================================ Ajouter un proche par QR (planche 12)

/**
 * Mon QR à usage unique (docs/SECURITE.md § 16) : valable une fois et 5 minutes (heure serveur). Compte à rebours
 * réel jusqu'à l'expiration ; à l'expiration, ou dès que le jeton a servi (écoute de qrt/{moi}/t/{emplacement}),
 * un nouveau QR est publié automatiquement (fondu sur la carte). Écran quitté : le QR affiché est révoqué.
 * Échec de publication (réseau, quota) : carte masquée, bouton « Réessayer ».
 */
@Composable
fun AddQrScreen(container: AppContainer, onBack: () -> Unit, onScan: () -> Unit) {
    var generation by remember { mutableStateOf(0) }
    var ticket by remember { mutableStateOf<com.spiritua.tessera.messaging.Messenger.QrTicket?>(null) }
    var secondsLeft by remember { mutableStateOf((ContactQr.VALIDITY_MS / 1000).toInt()) }
    var failed by remember { mutableStateOf(false) }
    val account by container.account.state.collectAsStateWithLifecycle()
    // Une fois : clé d'accès des anciens QR (version 1) retirée, en parallèle de l'affichage.
    LaunchedEffect(Unit) { runCatching { container.messenger.retireOutdatedQrKey() } }
    LaunchedEffect(generation) {
        failed = false
        val t = container.messenger.publishQr().getOrElse {
            ticket = null
            failed = true
            return@LaunchedEffect
        }
        ticket = t
        // Renouvellement : jeton consommé (document supprimé ou remplacé) ou délai écoulé, le premier des deux.
        withTimeoutOrNull((t.expiresAtMs - System.currentTimeMillis()).coerceAtLeast(0L)) {
            container.messenger.watchQr(t).dropWhile { !it }.first { !it }
        }
        generation += 1
    }
    LaunchedEffect(ticket) {
        val t = ticket ?: return@LaunchedEffect
        while (true) {
            secondsLeft = ContactQr.secondsLeft(t.expiresAtMs, System.currentTimeMillis())
            if (secondsLeft == 0) break
            delay(250)
        }
    }
    // Écran quitté : le QR encore valable est retiré du serveur (révocation, hors de la portée de l'écran).
    val current by androidx.compose.runtime.rememberUpdatedState(ticket)
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            current?.let { t -> CoroutineScope(Dispatchers.IO).launch { runCatching { container.messenger.revokeQr(t) } } }
        }
    }
    AjoutQrView(
        handle = account.handle,
        payload = ticket?.payload,
        secondsLeft = secondsLeft,
        hidden = failed,
        onShowAgain = { generation += 1 },
        onBack = onBack,
        onScan = onScan,
    )
}

// ============================================================ Scanner un QR (ajout ou vérification)

@Composable
fun ScanScreen(container: AppContainer, linkId: String?, onBack: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var result by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var scanning by remember { mutableStateOf(true) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        container.sessionLock.endExternal()
        granted = it
    }
    LaunchedEffect(Unit) {
        if (!granted) {
            container.sessionLock.beginExternal()
            launcher.launch(Manifest.permission.CAMERA)
        }
    }
    val expected = linkId?.let { container.vault.contact(it) }
    Backdrop {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            TopBar(
                if (expected != null) stringResource(R.string.verifier, expected.handle) else stringResource(R.string.scanner_qr),
                stringResource(R.string.qr_luciole_contact_face_face),
                onBack = onBack,
            )
            Column(Modifier.padding(horizontal = 20.dp)) {
                Box(
                    Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(26.dp)).background(TColors.Deep)
                        .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(26.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        !granted -> Text(stringResource(R.string.autorise_camera_pour_scanner), style = TType.Body)
                        scanning -> QrScanner(Modifier.fillMaxSize()) { text ->
                            scanning = false
                            scope.launch {
                                val parsed = container.messenger.parseQr(text)
                                result = if (expected != null && parsed != null && parsed.uid != expected.uid) {
                                    Tr.s(R.string.ce_qr_est_pas_celui, expected.handle) to false
                                } else {
                                    container.messenger.addFromQr(text).fold(
                                        { h -> (if (expected != null) Tr.s(R.string.est_verifie_vos_cles_correspondent, h) else Tr.s(R.string.est_ajoute_verifie, h)) to true },
                                        { e -> FirebaseErrors.safe(e, Tr.s(R.string.qr_refuse)) to false },
                                    )
                                }
                            }
                        }
                        else -> Text(if (result == null) stringResource(R.string.verification) else "", style = TType.Body)
                    }
                    if (granted && scanning) {
                        Box(Modifier.size(200.dp).border(2.dp, TColors.Jade.copy(alpha = 0.8f), RoundedCornerShape(22.dp)))
                    }
                }
                Spacer(Modifier.height(14.dp))
                result?.let { (msg, ok) ->
                    GlassCard(Modifier.fillMaxWidth(), selected = ok) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TIcon(if (ok) TIcons.Check else TIcons.Alert, tint = if (ok) TColors.Jade else TColors.Gold)
                            Spacer(Modifier.width(10.dp))
                            Text(msg, style = TType.Body.copy(color = TColors.Text))
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    if (ok) {
                        JadeButton(stringResource(R.string.termine), Modifier.fillMaxWidth(), onClick = onDone)
                    } else {
                        GhostButton(stringResource(R.string.scanner_nouveau), Modifier.fillMaxWidth()) { result = null; scanning = true }
                    }
                }
                if (result == null) {
                    Text(stringResource(R.string.rien_est_enregistre_images_camera), style = TType.Small)
                }
            }
        }
    }
}

// ============================================================ Photo prise dans l'appli (jamais écrite sur le disque)

@Composable
fun CameraScreen(container: AppContainer, linkId: String, onBack: () -> Unit, onSent: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val taker = remember { PhotoTaker() }
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var mode by remember { mutableStateOf(ReadMode.MURMURE) }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        container.sessionLock.endExternal()
        granted = it
    }
    LaunchedEffect(Unit) {
        if (!granted) {
            container.sessionLock.beginExternal()
            launcher.launch(Manifest.permission.CAMERA)
        }
    }
    Backdrop {
        Column(Modifier.fillMaxSize().navigationBarsPadding()) {
            TopBar(stringResource(R.string.photo_sceller), stringResource(R.string.pour_chiffree_avant_envoi, container.messenger.displayName(linkId)), onBack = onBack)
            Box(
                Modifier.padding(horizontal = 20.dp).fillMaxWidth().weight(1f).clip(RoundedCornerShape(26.dp)).background(TColors.Deep),
                contentAlignment = Alignment.Center,
            ) {
                if (granted) CameraPreview(taker, Modifier.fillMaxSize()) else Text(stringResource(R.string.autorise_camera_pour_prendre_photo), style = TType.Body)
            }
            Spacer(Modifier.height(12.dp))
            ModeChips(mode) { mode = it }
            status?.let { Text(it, style = TType.Small.copy(color = TColors.Gold), modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) }
            Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier.size(74.dp).clip(CircleShape).background(if (busy || !granted) TColors.Line else TColors.Jade)
                        .border(3.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                        .clickable(enabled = !busy && granted) {
                            busy = true
                            status = Tr.s(R.string.capture)
                            taker.take { bmp ->
                                scope.launch {
                                    if (bmp == null) {
                                        status = Tr.s(R.string.capture_impossible)
                                        busy = false
                                        return@launch
                                    }
                                    val jpeg = withContext(Dispatchers.Default) {
                                        try {
                                            MediaPrep.jpeg(bmp)
                                        } finally {
                                            bmp.recycle()
                                        }
                                    }
                                    status = Tr.s(R.string.chiffrement_envoi_2)
                                    val r = container.messenger.sendMedia(linkId, Kind.IMAGE, jpeg, "image/jpeg", null, mode) { done, total ->
                                        status = progressLabel(done, total)
                                    }
                                    jpeg.fill(0)
                                    busy = false
                                    if (r.isSuccess) onSent() else status = FirebaseErrors.safe(r.exceptionOrNull(), Tr.s(R.string.envoi_impossible))
                                }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) { TIcon(TIcons.Camera, tint = TColors.Bg, size = 28.dp) }
            }
        }
    }
}

fun progressLabel(done: Int, total: Int): String = when {
    done < 0 -> Tr.s(R.string.pause_imposee_par_quota_anti)
    done >= total -> Tr.s(R.string.scellement_message)
    else -> Tr.s(R.string.envoi_pieces_chiffrees, done, total)
}

@Composable
fun ModeChips(mode: ReadMode, onMode: (ReadMode) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ReadMode.entries.forEach { rm ->
            val on = rm == mode
            Box(
                Modifier.clip(RoundedCornerShape(50)).background(if (on) TColors.CardSelected else TColors.Card)
                    .border(1.dp, if (on) TColors.Jade else TColors.Line, RoundedCornerShape(50))
                    .clickable { onMode(rm) }.padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(rm.chipLabel, style = TType.Small.copy(color = if (on) TColors.Text else TColors.Muted))
            }
        }
    }
}

// ============================================================ Demandes de contact reçues

@Composable
fun ContactRequestCard(container: AppContainer, c: Contact) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // Après un échec : message clair et « Réessayer » ; l'acceptation a son propre délai (Messenger).
    DemandeProcheView(
        handle = c.handle, viaQr = c.viaQr, busy = busy, error = error,
        onAccept = {
            if (!busy) {
                busy = true
                error = null
                scope.launch {
                    try {
                        container.messenger.acceptRequest(c.uid).onFailure { error = FirebaseErrors.safe(it, Tr.s(R.string.acceptation_impossible)) }
                    } finally {
                        busy = false
                    }
                }
            }
        },
        onRefuse = { if (!busy) container.messenger.refuseRequest(c.uid) },
        modifier = Modifier.padding(bottom = 13.dp),
    )
}

// ============================================================ Sécurité d'un contact (numéro de sécurité, clé changée)

/** Numéro de sécurité : 60 chiffres en 12 groupes de 5, sur 3 lignes. */
@Composable
fun SafetyNumber(number: String) {
    val groups = number.chunked(5)
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        groups.chunked(4).forEach { line ->
            Text(
                line.joinToString("   "),
                style = TType.Heading.copy(fontFamily = FontFamily.Monospace, fontSize = 17.sp, color = TColors.Text, letterSpacing = 1.sp),
                modifier = Modifier.padding(vertical = 3.dp),
            )
        }
    }
}

@Composable
fun KeyChangedBanner(container: AppContainer, uid: String, onVerify: () -> Unit) {
    val scope = rememberCoroutineScope()
    val name = container.messenger.displayName(uid)
    var error by remember { mutableStateOf<String?>(null) }
    GlassCard(Modifier.fillMaxWidth(), selected = true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TIcon(TIcons.Alert, tint = TColors.Gold)
            Spacer(Modifier.width(10.dp))
            Text(stringResource(R.string.cle_securite_change, name), style = TType.Heading.copy(color = TColors.Gold))
        }
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(R.string.nouveau_telephone_ou_reinstallation_ou) +
                stringResource(R.string.envoi_est_bloque_verifiez_ensemble),
            style = TType.Small,
        )
        // Quarantaine (AUD-08) : ce que la nouvelle clé a envoyé reste masqué jusqu'à l'acceptation.
        val held = container.messenger.quarantine.counts.collectAsStateWithLifecycle().value[uid] ?: 0
        if (held > 0) {
            Spacer(Modifier.height(4.dp))
            Text(pluralStringResource(R.plurals.messages_en_quarantaine, held, held), style = TType.Small.copy(color = TColors.Gold))
        }
        error?.let { Text(it, style = TType.Small.copy(color = TColors.Gold)) }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostButton(stringResource(R.string.verifier_2), Modifier.weight(1f), onClick = onVerify)
            GhostButton(stringResource(R.string.accepter_cle), Modifier.weight(1f), color = TColors.Gold) {
                scope.launch { container.messenger.acceptNewIdentity(uid).onFailure { error = FirebaseErrors.safe(it, Tr.s(R.string.action_impossible)) } }
            }
        }
    }
}

/** Pastille ronde (verre) pour les actions de pièce jointe. */
@Composable
fun AttachAction(icon: String, label: String, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable(onClick = onClick).padding(4.dp)) {
        Box(
            Modifier.size(48.dp).clip(CircleShape).background(TColors.Card).border(1.dp, TColors.Jade.copy(alpha = 0.4f), CircleShape),
            contentAlignment = Alignment.Center,
        ) { TIcon(icon, tint = TColors.JadeLight, size = 21.dp) }
        Spacer(Modifier.height(4.dp))
        Text(label, style = TType.Small)
    }
}
