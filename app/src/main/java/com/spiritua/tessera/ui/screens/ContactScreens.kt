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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ============================================================ Ajouter un lien (QR en face à face ou @pseudo)

@Composable
fun AddContactScreen(container: AppContainer, onBack: () -> Unit, onScan: () -> Unit) {
    val scope = rememberCoroutineScope()
    var qr by remember { mutableStateOf<String?>(null) }
    var handle by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    LaunchedEffect(Unit) {
        qr = withContext(Dispatchers.Default) { runCatching { container.messenger.myQrPayload() }.getOrNull() }
    }
    Backdrop {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding()) {
            TopBar(stringResource(R.string.ajouter_lien), stringResource(R.string.face_face_ou_par_pseudo), onBack = onBack)
            Column(Modifier.padding(horizontal = 20.dp)) {
                GlassCard(Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.mon_qr), style = TType.Heading)
                    Text(stringResource(R.string.montrer_face_face_scanner_ajoute), style = TType.Small)
                    Spacer(Modifier.height(14.dp))
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        val payload = qr
                        if (payload != null) {
                            QrImage(payload, Modifier.size(240.dp))
                        } else {
                            Box(Modifier.size(240.dp).clip(RoundedCornerShape(22.dp)).background(TColors.Line), contentAlignment = Alignment.Center) {
                                Text(stringResource(R.string.preparation), style = TType.Small)
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        stringResource(R.string.il_contient_pseudo_empreinte_cle) +
                            stringResource(R.string.si_quelqu_vu_par_erreur),
                        style = TType.Small,
                    )
                }
                Spacer(Modifier.height(12.dp))
                JadeButton(stringResource(R.string.scanner_son_qr), Modifier.fillMaxWidth(), onClick = onScan)
                SectionTitle(stringResource(R.string.par_pseudo))
                GlassCard(Modifier.fillMaxWidth()) {
                    TField(handle, { handle = InputRules.normalizeHandleTyping(it) }, stringResource(R.string.pseudo_exact), imeAction = ImeAction.Done, maxLength = InputRules.HANDLE_FIELD_MAX)
                    Spacer(Modifier.height(10.dp))
                    val failed = info?.second == false
                    JadeButton(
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
                                    { h -> Tr.s(R.string.demande_scellee_envoyee_lien_ouvrira, h) to true },
                                    { e -> FirebaseErrors.safe(e, Tr.s(R.string.envoi_impossible)) to false },
                                )
                                if (r.isSuccess) handle = ""
                            } finally {
                                busy = false
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.aucun_annuaire_il_faut_connaitre) +
                            stringResource(R.string.compare_ensuite_vos_numeros_securite),
                        style = TType.Small,
                    )
                }
                info?.let { (msg, ok) ->
                    Spacer(Modifier.height(10.dp))
                    Text(msg, style = TType.Small.copy(color = if (ok) TColors.JadeLight else TColors.Gold))
                }
                Spacer(Modifier.height(30.dp))
            }
        }
    }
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
    GlassCard(Modifier.fillMaxWidth().padding(bottom = 10.dp), selected = true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(c.handle, TColors.Steel, size = 40.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("@${c.handle}", style = TType.Heading)
                Text(
                    if (c.viaQr) stringResource(R.string.scanne_qr_veut_ouvrir_lien) else stringResource(R.string.veut_ouvrir_lien_avec_toi),
                    style = TType.Small,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill(stringResource(R.string.pseudo_cle_verifies_par_serveur), TColors.Text2)
            Pill(stringResource(R.string.non_verifie_face_face), TColors.Gold)
        }
        error?.let { Spacer(Modifier.height(6.dp)); Text(it, style = TType.Small.copy(color = TColors.Gold)) }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            // Après un échec : message clair et « Réessayer » ; l'acceptation a son propre délai (Messenger).
            JadeButton(
                if (busy) "…" else if (error != null) stringResource(R.string.diag_reessayer) else stringResource(R.string.accepter),
                Modifier.weight(1f), enabled = !busy,
            ) {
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
            GhostButton(stringResource(R.string.refuser), Modifier.weight(1f)) { if (!busy) container.messenger.refuseRequest(c.uid) }
        }
    }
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
