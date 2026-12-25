package com.spiritua.tessera.ui.screens

import com.spiritua.tessera.security.InputRules
import com.spiritua.tessera.transport.firebase.FirebaseErrors
import com.spiritua.tessera.R
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.spiritua.tessera.i18n.Tr
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spiritua.tessera.data.Forme
import com.spiritua.tessera.data.Kind
import com.spiritua.tessera.devices.DeviceManager
import com.spiritua.tessera.devices.DeviceRole
import com.spiritua.tessera.di.AppContainer
import com.spiritua.tessera.moderation.ModerationKey
import com.spiritua.tessera.moderation.ReportService
import com.spiritua.tessera.transport.Schema
import com.spiritua.tessera.ui.auth.AccountSetup
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.DangerButton
import com.spiritua.tessera.ui.components.GhostButton
import com.spiritua.tessera.ui.components.GlassCard
import com.spiritua.tessera.ui.components.JadeButton
import com.spiritua.tessera.ui.components.Pill
import com.spiritua.tessera.ui.components.QrImage
import com.spiritua.tessera.ui.components.QrScanner
import com.spiritua.tessera.ui.components.SectionTitle
import com.spiritua.tessera.ui.components.SettingRow
import com.spiritua.tessera.ui.components.TField
import com.spiritua.tessera.ui.components.TIcon
import com.spiritua.tessera.ui.components.TIcons
import com.spiritua.tessera.ui.components.TSwitch
import com.spiritua.tessera.ui.components.LucioleLogo
import com.spiritua.tessera.ui.components.TopBar
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

// ============================================================ Effets de fond (appli ouverte)

/**
 * À placer dans MainFlow : surveillance de MA liste d'appareils (ajout → alerte, falsification →
 * alerte, révocation de cet appareil → effacement), synchronisation des contacts vers mes appareils
 * liés, et « Livraison rapide » si l'option est active.
 */
@Composable
fun DeviceEffects(container: AppContainer) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { container.fastDelivery.ensureRunning(context.applicationContext) }
    if (!container.transport.isRemote) return
    LaunchedEffect(Unit) { runCatching { container.devices.watchOwnList() } }
    LaunchedEffect(Unit) {
        while (true) {
            runCatching { container.devices.syncIfChanged() }
            delay(30_000)
        }
    }
    val revoked by container.devices.revoked.collectAsStateWithLifecycle()
    LaunchedEffect(revoked) { if (revoked) wipeThisDevice(container) }
}

/** Effacement complet de CE téléphone (révocation, ou demande de l'utilisateur). */
suspend fun wipeThisDevice(container: AppContainer) = kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
    runCatching { container.fastDelivery.set(container.appContext, false) }
    runCatching { com.spiritua.tessera.notify.PushSetup.unregister(container) } // jeton FCM retiré du serveur
    container.transport.signOut()
    runCatching { container.oublierSauvegardeLocale() } // avant les contacts : jamais une sauvegarde vide
    container.crypto.wipe()
    container.mailboxKeys.wipe()
    container.vault.wipe()
    runCatching { container.circles.wipe() }
    container.devices.wipe()
    container.account.signOutAndWipe()
}

// ============================================================ Bouclier : appareils

private fun date(ms: Long): String = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(ms))

@Composable
fun DevicesCard(container: AppContainer, onLink: () -> Unit) {
    val role by container.deviceStore.role.collectAsStateWithLifecycle()
    val mine by container.deviceStore.mine.collectAsStateWithLifecycle()
    val names by container.deviceStore.names.collectAsStateWithLifecycle()
    val alerts by container.deviceStore.alerts.collectAsStateWithLifecycle()
    val account by container.account.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<Int?>(null) }
    var offerSessions by remember { mutableStateOf(false) } // fonctions : couper aussi la session serveur
    val remote = container.transport.isRemote
    LaunchedEffect(account.uid) {
        if (remote && account.uid.isNotBlank()) runCatching { container.devices.verifiedDevices(account.uid, force = true) }
    }
    val linked = role == DeviceRole.LINKED
    val myId = container.deviceStore.deviceId()

    val devices = mine?.devices.orEmpty().keys.sorted()
    val model = remember { (android.os.Build.MODEL ?: "").trim().ifBlank { null } }
    val rows = buildList {
        add(
            AppareilUi(
                title = names[myId] ?: model ?: if (linked) stringResource(R.string.cet_appareil_lie, myId) else stringResource(R.string.ce_telephone_principal),
                detail = if (linked) stringResource(R.string.b3_ce_telephone_lie) else stringResource(R.string.b3_ce_telephone_principal),
                current = true,
            ),
        )
        if (linked) add(AppareilUi(names[1] ?: stringResource(R.string.telephone_principal), stringResource(R.string.appareil_principal), current = false))
        devices.filter { it != myId || !linked }.forEach { id ->
            add(
                AppareilUi(
                    title = names[id] ?: stringResource(R.string.device_no, id),
                    detail = stringResource(R.string.b3_lie_par_qr, id),
                    current = false,
                    tablet = names[id]?.contains("tab", ignoreCase = true) == true,
                    confirming = confirm == id,
                    onRevoke = if (linked) null else ({
                        if (confirm != id) {
                            confirm = id
                        } else {
                            confirm = null
                            scope.launch {
                                info = container.devices.revoke(id).fold(
                                    { offerSessions = true; Tr.s(R.string.appareil_revoque_il_ete_perdu, id) },
                                    { FirebaseErrors.safe(it, Tr.s(R.string.revocation_impossible_pour_moment)) },
                                )
                            }
                        }
                    }),
                ),
            )
        }
    }
    DevicesView(
        devices = rows,
        note = stringResource(R.string.chaque_appareil_sa_propre_cle) + stringResource(R.string.aucun_message_passe_est_transfere),
        canLink = devices.size < 4,
        onLink = if (!linked && remote) onLink else null,
        info = info,
    )
    if (offerSessions && remote && !linked) RevokeSessionsCard(container) { offerSessions = false }
    if (alerts.isNotEmpty()) {
        Spacer(Modifier.height(13.dp))
        GlassCard(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.alertes_securite), style = TType.T15)
            alerts.take(6).forEach { a ->
                Row(Modifier.padding(top = 8.dp)) {
                    TIcon(if (a.danger) TIcons.Alert else TIcons.Shield, tint = if (a.danger) TColors.Danger else TColors.Gold, size = 16.dp)
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(a.text, style = TType.Small.copy(color = TColors.Text))
                        Text(date(a.at), style = TType.Small)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            GhostButton(stringResource(R.string.effacer_alertes), Modifier.fillMaxWidth()) { container.deviceStore.clearAlerts() }
        }
    }
}

/** Fiche d'un contact : nombre d'appareils liés d'après SA liste signée vérifiée. */
@Composable
fun ContactDevicesLine(container: AppContainer, uid: String) {
    var count by remember(uid) { mutableStateOf<Int?>(null) }
    LaunchedEffect(uid) { count = runCatching { container.devices.verifiedDevices(uid).size }.getOrNull() }
    val n = count ?: return
    Spacer(Modifier.height(8.dp))
    Text(
        if (n == 0) stringResource(R.string.seul_appareil_son_telephone_principal) else pluralStringResource(R.plurals.peer_linked_devices, n, n),
        style = TType.Small,
    )
}

// ============================================================ Liaison : appareil principal

private sealed interface LinkPhase {
    data object Starting : LinkPhase
    data class Qr(val offer: DeviceManager.LinkOffer) : LinkPhase
    data class Code(val offer: DeviceManager.LinkOffer, val pending: DeviceManager.PendingDevice) : LinkPhase
    data class Done(val id: Int) : LinkPhase
    data class Failed(val message: String) : LinkPhase
}

@Composable
fun LinkDeviceScreen(container: AppContainer, onBack: () -> Unit) {
    var attempt by remember { mutableIntStateOf(0) }
    var phase by remember { mutableStateOf<LinkPhase>(LinkPhase.Starting) }
    var code by remember { mutableStateOf("") }
    var tries by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(attempt) {
        phase = LinkPhase.Starting
        container.devices.startLink().fold(
            { offer ->
                phase = LinkPhase.Qr(offer)
                phase = container.devices.awaitResponse(offer).fold(
                    { LinkPhase.Code(offer, it) },
                    { LinkPhase.Failed(FirebaseErrors.safe(it, Tr.s(R.string.liaison_impossible))) },
                )
            },
            { phase = LinkPhase.Failed(FirebaseErrors.safe(it, Tr.s(R.string.liaison_impossible))) },
        )
    }
    fun leave() {
        if (phase !is LinkPhase.Done) scope.launch { container.devices.cancelLink() }
        onBack()
    }
    Backdrop {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().imePadding()) {
            TopBar(stringResource(R.string.lier_appareil), stringResource(R.string.tablette_ou_2e_telephone_face), onBack = ::leave)
            Column(Modifier.padding(horizontal = 20.dp)) {
                when (val p = phase) {
                    LinkPhase.Starting -> Text(stringResource(R.string.preparation), style = TType.Body)
                    is LinkPhase.Qr -> {
                        Text(stringResource(R.string.n1_sur_nouvel_appareil_connecte), style = TType.Body)
                        Text(stringResource(R.string.n2_scanne_ce_qr_avec), style = TType.Body)
                        Spacer(Modifier.height(14.dp))
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Box(Modifier.clip(RoundedCornerShape(22.dp)).background(Color.White).padding(14.dp)) { QrImage(p.offer.qr, Modifier.size(250.dp)) }
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(stringResource(R.string.ne_montre_personne_autre_il), style = TType.Small)
                    }
                    is LinkPhase.Code -> {
                        GlassCard(Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.demande_rejoindre_compte, p.pending.name), style = TType.Heading)
                            Text(stringResource(R.string.tape_code_6_chiffres_affiche), style = TType.Body)
                            Spacer(Modifier.height(12.dp))
                            TField(code, { v -> code = v.filter { it.isDigit() }.take(6) }, stringResource(R.string.code_6_chiffres), keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done)
                            error?.let { Spacer(Modifier.height(8.dp)); Text(it, style = TType.Small.copy(color = TColors.Danger)) }
                            Spacer(Modifier.height(12.dp))
                            JadeButton(if (busy) stringResource(R.string.liaison) else stringResource(R.string.confirmer_lier), Modifier.fillMaxWidth(), enabled = !busy && code.length == 6) {
                                busy = true; error = null
                                scope.launch {
                                    container.devices.confirmLink(p.offer, p.pending, code).fold(
                                        { phase = LinkPhase.Done(it) },
                                        { e ->
                                            tries++
                                            code = ""
                                            if (tries >= 3) {
                                                container.devices.cancelLink()
                                                phase = LinkPhase.Failed(Tr.s(R.string.n3_codes_faux_liaison_annulee))
                                            } else {
                                                error = FirebaseErrors.safe(e, Tr.s(R.string.code_incorrect))
                                            }
                                        },
                                    )
                                    busy = false
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            GhostButton(stringResource(R.string.refuser), Modifier.fillMaxWidth(), color = TColors.Danger) {
                                scope.launch { container.devices.cancelLink() }
                                phase = LinkPhase.Failed(Tr.s(R.string.liaison_refusee))
                            }
                        }
                    }
                    is LinkPhase.Done -> {
                        GlassCard(Modifier.fillMaxWidth(), selected = true) {
                            Text(stringResource(R.string.appareil_lie, p.id), style = TType.Heading)
                            Text(stringResource(R.string.il_recoit_desormais_nouveaux_messages), style = TType.Body)
                        }
                        Spacer(Modifier.height(12.dp))
                        JadeButton(stringResource(R.string.termine), Modifier.fillMaxWidth(), onClick = onBack)
                    }
                    is LinkPhase.Failed -> {
                        GlassCard(Modifier.fillMaxWidth()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TIcon(TIcons.Alert, tint = TColors.Gold)
                                Spacer(Modifier.width(10.dp))
                                Text(p.message, style = TType.Body.copy(color = TColors.Text))
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        GhostButton(stringResource(R.string.recommencer), Modifier.fillMaxWidth()) { tries = 0; code = ""; error = null; attempt++ }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

// ============================================================ Liaison : nouvel appareil

private sealed interface JoinPhase {
    data object Choice : JoinPhase
    data object Scan : JoinPhase
    data class ShowCode(val state: DeviceManager.JoinState) : JoinPhase
    data object ConfirmPrimary : JoinPhase
    data class Failed(val message: String) : JoinPhase
}

/** Compte déjà en service sur un autre téléphone : lier cet appareil par QR, ou en faire le principal. */
@Composable
fun PendingDeviceScreen(container: AppContainer) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var phase by remember { mutableStateOf<JoinPhase>(JoinPhase.Choice) }
    var busy by remember { mutableStateOf(false) }
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        container.sessionLock.endExternal()
        granted = it
    }
    Backdrop {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp)) {
            LucioleLogo(56.dp)
            Spacer(Modifier.height(18.dp))
            Text(stringResource(R.string.ce_compte_est_deja_service), style = TType.Title)
            Text(stringResource(R.string.compte_deja_telephone_principal_pour), style = TType.Body)
            Spacer(Modifier.height(18.dp))
            when (val p = phase) {
                JoinPhase.Choice -> {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.lier_mon_telephone_principal), style = TType.Heading)
                        Text(stringResource(R.string.sur_telephone_bouclier_appareils_lier), style = TType.Body)
                        Spacer(Modifier.height(10.dp))
                        JadeButton(stringResource(R.string.scanner_qr_mon_telephone), Modifier.fillMaxWidth()) {
                            if (!granted) {
                                container.sessionLock.beginExternal()
                                launcher.launch(Manifest.permission.CAMERA)
                            }
                            phase = JoinPhase.Scan
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    GlassCard(Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.ce_telephone_devient_principal), style = TType.Heading)
                        Text(stringResource(R.string.si_ancien_est_perdu_ou), style = TType.Body)
                        Spacer(Modifier.height(10.dp))
                        GhostButton(stringResource(R.string.faire_ce_telephone_principal), Modifier.fillMaxWidth(), color = TColors.Gold) { phase = JoinPhase.ConfirmPrimary }
                    }
                }
                JoinPhase.Scan -> {
                    Box(
                        Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(26.dp)).background(TColors.Deep)
                            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(26.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        when {
                            !granted -> Text(stringResource(R.string.autorise_camera_pour_scanner), style = TType.Body)
                            busy -> Text(stringResource(R.string.verification), style = TType.Body)
                            else -> QrScanner(Modifier.fillMaxSize()) { text ->
                                if (!busy) {
                                    busy = true
                                    scope.launch {
                                        phase = container.devices.join(text).fold(
                                            { JoinPhase.ShowCode(it) },
                                            { JoinPhase.Failed(FirebaseErrors.safe(it, Tr.s(R.string.qr_refuse))) },
                                        )
                                        busy = false
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    GhostButton(stringResource(R.string.retour), Modifier.fillMaxWidth()) { phase = JoinPhase.Choice }
                }
                is JoinPhase.ShowCode -> {
                    LaunchedEffect(p.state) {
                        container.devices.awaitAnswer(p.state).onFailure { phase = JoinPhase.Failed(FirebaseErrors.safe(it, Tr.s(R.string.liaison_impossible))) }
                        // Succès : le rôle passe à « lié » et l'appli s'ouvre d'elle-même.
                    }
                    GlassCard(Modifier.fillMaxWidth(), selected = true) {
                        Text(stringResource(R.string.code_taper_sur_telephone_principal), style = TType.Label)
                        Spacer(Modifier.height(10.dp))
                        Text(
                            p.state.code.chunked(3).joinToString(" "),
                            style = TType.Display.copy(fontSize = 44.sp, color = TColors.Gold),
                            modifier = Modifier.fillMaxWidth(),
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(stringResource(R.string.il_prouve_c_est_bien), style = TType.Small)
                    }
                }
                JoinPhase.ConfirmPrimary -> {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.remplacer_cle_compte), style = TType.Heading)
                        Text(stringResource(R.string.ancien_telephone_principal_ses_appareils), style = TType.Body)
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            GhostButton(stringResource(R.string.annuler), Modifier.weight(1f)) { phase = JoinPhase.Choice }
                            DangerButton(if (busy) "…" else stringResource(R.string.remplacer), Modifier.weight(1f)) {
                                if (busy) return@DangerButton
                                busy = true
                                scope.launch {
                                    val st = container.account.state.value
                                    AccountSetup.finish(container, st.uid, st.handle, st.email, claimHandle = false, asPrimary = true)
                                        .onFailure { phase = JoinPhase.Failed(FirebaseErrors.safe(it, Tr.s(R.string.mise_service_impossible_reessaie))) }
                                    busy = false
                                }
                            }
                        }
                    }
                }
                is JoinPhase.Failed -> {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TIcon(TIcons.Alert, tint = TColors.Gold)
                            Spacer(Modifier.width(10.dp))
                            Text(p.message, style = TType.Body.copy(color = TColors.Text))
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    GhostButton(stringResource(R.string.recommencer), Modifier.fillMaxWidth()) { phase = JoinPhase.Choice }
                }
            }
            Spacer(Modifier.height(18.dp))
            GhostButton(stringResource(R.string.se_deconnecter), Modifier.fillMaxWidth()) { scope.launch { wipeThisDevice(container) } }
        }
    }
}

/** Appareil lié : l'ajout de contacts se fait sur le téléphone principal (puis synchronisé). */
@Composable
fun LinkedOnlyScreen(onBack: () -> Unit) {
    Backdrop {
        Column(Modifier.fillMaxSize().navigationBarsPadding()) {
            TopBar(stringResource(R.string.ajouter_contact), null, onBack = onBack)
            Column(Modifier.padding(20.dp)) {
                GlassCard(Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.depuis_telephone_principal), style = TType.Heading)
                    Text(stringResource(R.string.cet_appareil_est_lie_contacts), style = TType.Body)
                }
            }
        }
    }
}

// ============================================================ Signalement avec preuves

@Composable
fun ReportScreen(container: AppContainer, linkId: String, preselect: String?, onBack: () -> Unit) {
    val contacts by container.vault.contacts.collectAsStateWithLifecycle()
    val contact = contacts.firstOrNull { it.uid == linkId }
    val name = contact?.handle?.let { "@$it" } ?: stringResource(R.string.contact)
    val candidates = remember(linkId) { container.reports.preuves(linkId) }
    // Cocher un message modifié joint aussi les versions lues avant la modification (décochables une par une).
    fun avecVersions(id: String) = candidates.filter { it.id == id || (it.version != null && it.message.id == id) }.map { it.id }
    val selected = remember { mutableStateListOf<String>().apply { if (preselect != null) addAll(avecVersions(preselect).ifEmpty { listOf(preselect) }.take(ReportService.MAX_MESSAGES)) } }
    var reason by remember { mutableStateOf(Schema.REPORT_REASONS.first()) }
    var comment by remember { mutableStateOf("") }
    val linked = container.devices.isLinked
    var alsoBlock by remember { mutableStateOf(!linked) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    val scope = rememberCoroutineScope()
    val keyReady = ModerationKey.isConfigured
    val reasonLabels = mapOf(
        "spam" to stringResource(R.string.spam), "harcelement" to stringResource(R.string.harcelement), "contenu_illegal" to stringResource(R.string.contenu_illegal),
        "usurpation" to stringResource(R.string.usurpation_identite), "mineur" to stringResource(R.string.mise_danger_mineur), "autre" to stringResource(R.string.autre_2),
    )
    Backdrop {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().imePadding()) {
            TopBar(stringResource(R.string.signaler, name), stringResource(R.string.tu_choisis_ce_moderation_verra), onBack = onBack)
            Column(Modifier.padding(horizontal = 20.dp)) {
                GlassCard(Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.comment_ca_marche), style = TType.Heading)
                    Text(
                        stringResource(R.string.personne_chez_luciole_ne_peut) +
                            stringResource(R.string.puis_rescelles_pour_seule_cle) +
                            stringResource(R.string.n10_signalements_par_24_h),
                        style = TType.Body,
                    )
                    if (!keyReady) {
                        Spacer(Modifier.height(8.dp))
                        Pill(stringResource(R.string.preuves_indisponibles_cle_moderation_pas), TColors.Gold)
                    }
                }
                SectionTitle(stringResource(R.string.messages_joints_10, selected.size))
                if (candidates.isEmpty()) {
                    Text(stringResource(R.string.aucun_message_recu_est_encore, name), style = TType.Small)
                }
                candidates.forEachIndexed { i, p ->
                    val m = p.message
                    val label = when (m.kind) {
                        Kind.TEXT -> when {
                            p.version != null -> stringResource(R.string.signaler_version_lue)
                            m.forme == Forme.AUTOCOLLANT -> stringResource(R.string.autocollant)
                            m.forme == Forme.POSITION -> stringResource(R.string.position_partagee)
                            m.revision > 0 -> stringResource(R.string.signaler_texte_modifie)
                            else -> stringResource(R.string.texte)
                        }
                        Kind.IMAGE -> stringResource(R.string.photo)
                        Kind.VOICE -> stringResource(R.string.vocal)
                        Kind.FILE -> m.fileName?.let { stringResource(R.string.file_named, InputRules.capChars(InputRules.fileName(it), 30)) } ?: stringResource(R.string.file_label)
                        Kind.VIDEO -> stringResource(R.string.video)
                    }
                    CheckRow(p.id in selected, { on ->
                        if (!on) selected.remove(p.id)
                        else if (keyReady) for (id in avecVersions(p.id).ifEmpty { listOf(p.id) }) if (id !in selected && selected.size < ReportService.MAX_MESSAGES) selected.add(id)
                    }, "${i + 1}. $label · ${date(m.sentAt)}${if (p.id == preselect) " · ce message" else ""}")
                }
                SectionTitle(stringResource(R.string.motif))
                Schema.REPORT_REASONS.forEach { r -> CheckRow(reason == r, { reason = r }, reasonLabels[r] ?: r) }
                Spacer(Modifier.height(8.dp))
                TField(comment, { comment = it }, stringResource(R.string.precisions_facultatif), singleLine = false, maxLength = ReportService.MAX_COMMENT)
                Spacer(Modifier.height(8.dp))
                GlassCard(Modifier.fillMaxWidth()) {
                    SettingRow(
                        stringResource(R.string.bloquer_aussi, name),
                        if (linked) stringResource(R.string.depuis_telephone_principal_cet_appareil) else stringResource(R.string.nouvelle_cle_boite_il_ne),
                        trailing = { TSwitch(alsoBlock && !linked, { alsoBlock = it }, enabled = !linked) },
                    )
                }
                Spacer(Modifier.height(14.dp))
                result?.let { (msg, ok) ->
                    Text(msg, style = TType.Small.copy(color = if (ok) TColors.Jade else TColors.Danger))
                    Spacer(Modifier.height(10.dp))
                }
                if (result?.second == true) {
                    JadeButton(stringResource(R.string.termine), Modifier.fillMaxWidth(), onClick = onBack)
                } else {
                    DangerButton(if (busy) stringResource(R.string.envoi) else stringResource(R.string.envoyer_signalement), Modifier.fillMaxWidth()) {
                        if (busy) return@DangerButton
                        busy = true
                        scope.launch {
                            result = container.reports.submit(linkId, reason, comment, selected.toList(), alsoBlock, canBlockHere = !linked).fold(
                                { o ->
                                    buildString {
                                        append(if (o.withEvidence) Tr.p(R.plurals.report_sent_with, selected.size, selected.size) else Tr.s(R.string.signalement_envoye_sans_preuves))
                                        if (o.skippedMedia > 0) append(Tr.s(R.string.piece_jointe_trop_volumineuse_non, o.skippedMedia))
                                        if (o.blocked) append(Tr.s(R.string.est_bloque, name))
                                    } to true
                                },
                                { FirebaseErrors.safe(it, Tr.s(R.string.signalement_impossible_pour_moment)) to false },
                            )
                            busy = false
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

// ============================================================ Réglages : Livraison rapide

@Composable
fun FastDeliverySetting(container: AppContainer) {
    val context = LocalContext.current
    val on by container.fastDelivery.enabled.collectAsStateWithLifecycle()
    com.spiritua.tessera.ui.nuit.LigneReglage(
        stringResource(R.string.livraison_rapide),
        if (on) stringResource(R.string.connexion_maintenue_prevenu_tout_suite)
        else stringResource(R.string.desactivee_verification_toutes_15_min),
        trailing = { TSwitch(on, { container.fastDelivery.set(context.applicationContext, it) }, enabled = container.transport.isRemote, description = stringResource(R.string.livraison_rapide)) },
    )
}
