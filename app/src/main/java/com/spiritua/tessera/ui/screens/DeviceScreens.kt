package com.spiritua.tessera.ui.screens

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
import com.spiritua.tessera.ui.components.TesseraLogo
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
suspend fun wipeThisDevice(container: AppContainer) {
    runCatching { container.fastDelivery.set(container.appContext, false) }
    container.transport.signOut()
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
    val remote = container.transport.isRemote
    LaunchedEffect(account.uid) {
        if (remote && account.uid.isNotBlank()) runCatching { container.devices.verifiedDevices(account.uid, force = true) }
    }
    val linked = role == DeviceRole.LINKED
    val myId = container.deviceStore.deviceId()

    SectionTitle("Appareils")
    GlassCard(Modifier.fillMaxWidth()) {
        DeviceRow(
            if (linked) "Cet appareil · lié n° $myId" else "Ce téléphone · principal",
            if (linked) "Contacts gérés par ton téléphone principal" else "Sa clé est celle de ton compte (numéros de sécurité)",
            current = true,
        )
        if (linked) DeviceRow(names[1] ?: "Téléphone principal", "Appareil principal", current = false)
        val devices = mine?.devices.orEmpty().keys.sorted()
        devices.filter { it != myId || !linked }.forEach { id ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { DeviceRow(names[id] ?: "Appareil n° $id", "Appareil lié n° $id · liste signée", current = false) }
                if (!linked) {
                    GhostButton(if (confirm == id) "Confirmer" else "Révoquer", Modifier.width(118.dp), color = TColors.Danger) {
                        if (confirm != id) {
                            confirm = id
                        } else {
                            confirm = null
                            scope.launch {
                                info = container.devices.revoke(id).fold(
                                    { "Appareil n° $id révoqué. S'il a été perdu ou volé, change aussi ton mot de passe." },
                                    { it.message ?: "Révocation impossible pour le moment." },
                                )
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Chaque appareil a sa propre clé ; la liste est signée par ton téléphone principal, et tes contacts refusent toute liste non signée. " +
                "Aucun message passé n'est transféré à un nouvel appareil.",
            style = TType.Small,
        )
        if (!linked && remote) {
            Spacer(Modifier.height(10.dp))
            JadeButton("Lier une tablette ou un téléphone", Modifier.fillMaxWidth(), enabled = devices.size < 4, onClick = onLink)
        }
        info?.let { Spacer(Modifier.height(8.dp)); Text(it, style = TType.Small.copy(color = TColors.Gold)) }
    }
    if (alerts.isNotEmpty()) {
        Spacer(Modifier.height(10.dp))
        GlassCard(Modifier.fillMaxWidth()) {
            Text("Alertes de sécurité", style = TType.Label)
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
            GhostButton("Effacer les alertes", Modifier.fillMaxWidth()) { container.deviceStore.clearAlerts() }
        }
    }
}

@Composable
private fun DeviceRow(title: String, detail: String, current: Boolean) {
    Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(28.dp).clip(RoundedCornerShape(9.dp)).background((if (current) TColors.Jade else TColors.Steel).copy(alpha = 0.15f)),
            contentAlignment = Alignment.Center,
        ) { TIcon(if (current) TIcons.Check else TIcons.Phone, tint = if (current) TColors.Jade else TColors.Steel, size = 15.dp) }
        Spacer(Modifier.width(12.dp))
        Column { Text(title, style = TType.Label); Text(detail, style = TType.Small) }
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
        if (n == 0) "Un seul appareil (son téléphone principal)." else "$n appareil${if (n > 1) "s" else ""} lié${if (n > 1) "s" else ""} en plus de son téléphone : liste signée vérifiée, tes messages leur sont chiffrés séparément.",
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
                    { LinkPhase.Failed(it.message ?: "Liaison impossible.") },
                )
            },
            { phase = LinkPhase.Failed(it.message ?: "Liaison impossible.") },
        )
    }
    fun leave() {
        if (phase !is LinkPhase.Done) scope.launch { container.devices.cancelLink() }
        onBack()
    }
    Backdrop {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().imePadding()) {
            TopBar("Lier un appareil", "Tablette ou 2e téléphone, en face à face", onBack = ::leave)
            Column(Modifier.padding(horizontal = 20.dp)) {
                when (val p = phase) {
                    LinkPhase.Starting -> Text("Préparation…", style = TType.Body)
                    is LinkPhase.Qr -> {
                        Text("1. Sur le nouvel appareil, connecte-toi à TON compte, puis choisis « Lier à mon téléphone principal ».", style = TType.Body)
                        Text("2. Scanne ce QR avec lui. Il expire dans 10 minutes.", style = TType.Body)
                        Spacer(Modifier.height(14.dp))
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Box(Modifier.clip(RoundedCornerShape(22.dp)).background(Color.White).padding(14.dp)) { QrImage(p.offer.qr, Modifier.size(250.dp)) }
                        }
                        Spacer(Modifier.height(12.dp))
                        Text("Ne le montre à personne d'autre : il contient un secret à usage unique. Captures d'écran bloquées.", style = TType.Small)
                    }
                    is LinkPhase.Code -> {
                        GlassCard(Modifier.fillMaxWidth()) {
                            Text("« ${p.pending.name} » demande à rejoindre ton compte", style = TType.Heading)
                            Text("Tape le code à 6 chiffres affiché sur CE nouvel appareil. Si tu ne l'as pas dans les mains, refuse.", style = TType.Body)
                            Spacer(Modifier.height(12.dp))
                            TField(code, { v -> code = v.filter { it.isDigit() }.take(6) }, "Code à 6 chiffres", keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done)
                            error?.let { Spacer(Modifier.height(8.dp)); Text(it, style = TType.Small.copy(color = TColors.Danger)) }
                            Spacer(Modifier.height(12.dp))
                            JadeButton(if (busy) "Liaison…" else "Confirmer et lier", Modifier.fillMaxWidth(), enabled = !busy && code.length == 6) {
                                busy = true; error = null
                                scope.launch {
                                    container.devices.confirmLink(p.offer, p.pending, code).fold(
                                        { phase = LinkPhase.Done(it) },
                                        { e ->
                                            tries++
                                            code = ""
                                            if (tries >= 3) {
                                                container.devices.cancelLink()
                                                phase = LinkPhase.Failed("3 codes faux : liaison annulée. Recommence en face à face.")
                                            } else {
                                                error = e.message ?: "Code incorrect."
                                            }
                                        },
                                    )
                                    busy = false
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            GhostButton("Refuser", Modifier.fillMaxWidth(), color = TColors.Danger) {
                                scope.launch { container.devices.cancelLink() }
                                phase = LinkPhase.Failed("Liaison refusée.")
                            }
                        }
                    }
                    is LinkPhase.Done -> {
                        GlassCard(Modifier.fillMaxWidth(), selected = true) {
                            Text("Appareil lié (n° ${p.id})", style = TType.Heading)
                            Text("Il reçoit désormais tes nouveaux messages. Aucun message passé ne lui a été transmis. Tu peux le révoquer à tout moment depuis le Bouclier.", style = TType.Body)
                        }
                        Spacer(Modifier.height(12.dp))
                        JadeButton("Terminé", Modifier.fillMaxWidth(), onClick = onBack)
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
                        GhostButton("Recommencer", Modifier.fillMaxWidth()) { tries = 0; code = ""; error = null; attempt++ }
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
            TesseraLogo(56.dp)
            Spacer(Modifier.height(18.dp))
            Text("Ce compte est déjà en service", style = TType.Title)
            Text("Ton compte a déjà un téléphone principal. Pour ta sécurité, sa clé n'est pas remplacée sans ton accord.", style = TType.Body)
            Spacer(Modifier.height(18.dp))
            when (val p = phase) {
                JoinPhase.Choice -> {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Text("Lier à mon téléphone principal", style = TType.Heading)
                        Text("Sur ton téléphone : Bouclier → Appareils → « Lier une tablette ou un téléphone », puis scanne son QR ici. Cet appareil aura sa propre clé ; il recevra les nouveaux messages, pas l'historique.", style = TType.Body)
                        Spacer(Modifier.height(10.dp))
                        JadeButton("Scanner le QR de mon téléphone", Modifier.fillMaxWidth()) {
                            if (!granted) {
                                container.sessionLock.beginExternal()
                                launcher.launch(Manifest.permission.CAMERA)
                            }
                            phase = JoinPhase.Scan
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    GlassCard(Modifier.fillMaxWidth()) {
                        Text("Ce téléphone devient le principal", style = TType.Heading)
                        Text("Si l'ancien est perdu ou remplacé. Nouvelle clé : tes contacts verront une alerte de changement de clé ; l'ancien téléphone et ses appareils liés ne recevront plus rien.", style = TType.Body)
                        Spacer(Modifier.height(10.dp))
                        GhostButton("Faire de ce téléphone le principal", Modifier.fillMaxWidth(), color = TColors.Gold) { phase = JoinPhase.ConfirmPrimary }
                    }
                }
                JoinPhase.Scan -> {
                    Box(
                        Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(26.dp)).background(TColors.Deep)
                            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(26.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        when {
                            !granted -> Text("Autorise la caméra pour scanner.", style = TType.Body)
                            busy -> Text("Vérification…", style = TType.Body)
                            else -> QrScanner(Modifier.fillMaxSize()) { text ->
                                if (!busy) {
                                    busy = true
                                    scope.launch {
                                        phase = container.devices.join(text).fold(
                                            { JoinPhase.ShowCode(it) },
                                            { JoinPhase.Failed(it.message ?: "QR refusé.") },
                                        )
                                        busy = false
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    GhostButton("Retour", Modifier.fillMaxWidth()) { phase = JoinPhase.Choice }
                }
                is JoinPhase.ShowCode -> {
                    LaunchedEffect(p.state) {
                        container.devices.awaitAnswer(p.state).onFailure { phase = JoinPhase.Failed(it.message ?: "Liaison impossible.") }
                        // Succès : le rôle passe à « lié » et l'appli s'ouvre d'elle-même.
                    }
                    GlassCard(Modifier.fillMaxWidth(), selected = true) {
                        Text("Code à taper sur ton téléphone principal", style = TType.Label)
                        Spacer(Modifier.height(10.dp))
                        Text(
                            p.state.code.chunked(3).joinToString(" "),
                            style = TType.Display.copy(fontSize = 44.sp, color = TColors.Gold),
                            modifier = Modifier.fillMaxWidth(),
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(10.dp))
                        Text("Il prouve que c'est bien CET appareil qui demande à rejoindre ton compte. En attente de confirmation…", style = TType.Small)
                    }
                }
                JoinPhase.ConfirmPrimary -> {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Text("Remplacer la clé du compte ?", style = TType.Heading)
                        Text("Ton ancien téléphone principal et ses appareils liés cesseront de recevoir tes messages. Tes contacts devront revérifier ton numéro de sécurité.", style = TType.Body)
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            GhostButton("Annuler", Modifier.weight(1f)) { phase = JoinPhase.Choice }
                            DangerButton(if (busy) "…" else "Remplacer", Modifier.weight(1f)) {
                                if (busy) return@DangerButton
                                busy = true
                                scope.launch {
                                    val st = container.account.state.value
                                    AccountSetup.finish(container, st.uid, st.handle, st.email, claimHandle = false, asPrimary = true)
                                        .onFailure { phase = JoinPhase.Failed(it.message ?: "Mise en service impossible : réessaie.") }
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
                    GhostButton("Recommencer", Modifier.fillMaxWidth()) { phase = JoinPhase.Choice }
                }
            }
            Spacer(Modifier.height(18.dp))
            GhostButton("Se déconnecter", Modifier.fillMaxWidth()) { scope.launch { wipeThisDevice(container) } }
        }
    }
}

/** Appareil lié : l'ajout de contacts se fait sur le téléphone principal (puis synchronisé). */
@Composable
fun LinkedOnlyScreen(onBack: () -> Unit) {
    Backdrop {
        Column(Modifier.fillMaxSize().navigationBarsPadding()) {
            TopBar("Ajouter un contact", null, onBack = onBack)
            Column(Modifier.padding(20.dp)) {
                GlassCard(Modifier.fillMaxWidth()) {
                    Text("Depuis ton téléphone principal", style = TType.Heading)
                    Text("Cet appareil est lié : les contacts (ajout, acceptation, blocage) se gèrent sur ton téléphone principal et arrivent ici automatiquement, chiffrés.", style = TType.Body)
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
    val name = contact?.handle?.let { "@$it" } ?: "Contact"
    val candidates = remember(linkId) { container.reports.candidates(linkId) }
    val selected = remember { mutableStateListOf<String>().apply { if (preselect != null) add(preselect) } }
    var reason by remember { mutableStateOf(Schema.REPORT_REASONS.first()) }
    var comment by remember { mutableStateOf("") }
    val linked = container.devices.isLinked
    var alsoBlock by remember { mutableStateOf(!linked) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    val scope = rememberCoroutineScope()
    val keyReady = ModerationKey.isConfigured
    val reasonLabels = mapOf(
        "spam" to "Spam", "harcelement" to "Harcèlement", "contenu_illegal" to "Contenu illégal",
        "usurpation" to "Usurpation d'identité", "mineur" to "Mise en danger d'un mineur", "autre" to "Autre",
    )
    Backdrop {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().imePadding()) {
            TopBar("Signaler $name", "Tu choisis ce que la modération verra", onBack = onBack)
            Column(Modifier.padding(horizontal = 20.dp)) {
                GlassCard(Modifier.fillMaxWidth()) {
                    Text("Comment ça marche", style = TType.Heading)
                    Text(
                        "Personne chez Tessera ne peut lire vos messages. Les messages que tu coches (1 à 10) sont déchiffrés sur ton téléphone, " +
                            "puis rescellés pour la seule clé de l'équipe de modération, gardée hors ligne. Les signalements sont effacés au bout de 12 mois. " +
                            "10 signalements par 24 h au plus.",
                        style = TType.Body,
                    )
                    if (!keyReady) {
                        Spacer(Modifier.height(8.dp))
                        Pill("Preuves indisponibles : clé de modération pas encore installée", TColors.Gold)
                    }
                }
                SectionTitle("Messages joints (${selected.size}/10)")
                if (candidates.isEmpty()) {
                    Text("Aucun message reçu de $name n'est encore disponible (expirés après 24 h, ou détruits après une vue).", style = TType.Small)
                }
                candidates.forEachIndexed { i, m ->
                    val label = when (m.kind) {
                        Kind.TEXT -> "Texte"
                        Kind.IMAGE -> "Photo"
                        Kind.VOICE -> "Vocal"
                        Kind.FILE -> "Fichier${m.fileName?.let { " « ${it.take(30)} »" } ?: ""}"
                        Kind.VIDEO -> "Vidéo"
                    }
                    CheckRow(m.id in selected, { on ->
                        if (on && selected.size < ReportService.MAX_MESSAGES && keyReady) selected.add(m.id) else selected.remove(m.id)
                    }, "${i + 1}. $label · ${date(m.sentAt)}${if (m.id == preselect) " · ce message" else ""}")
                }
                SectionTitle("Motif")
                Schema.REPORT_REASONS.forEach { r -> CheckRow(reason == r, { reason = r }, reasonLabels[r] ?: r) }
                Spacer(Modifier.height(8.dp))
                TField(comment, { comment = it.take(ReportService.MAX_COMMENT) }, "Précisions (facultatif)", singleLine = false)
                Spacer(Modifier.height(8.dp))
                GlassCard(Modifier.fillMaxWidth()) {
                    SettingRow(
                        "Bloquer aussi $name",
                        if (linked) "Depuis ton téléphone principal (cet appareil est lié)" else "Nouvelle clé de boîte : il ne pourra plus rien t'envoyer",
                        trailing = { TSwitch(alsoBlock && !linked, { alsoBlock = it }, enabled = !linked) },
                    )
                }
                Spacer(Modifier.height(14.dp))
                result?.let { (msg, ok) ->
                    Text(msg, style = TType.Small.copy(color = if (ok) TColors.Jade else TColors.Danger))
                    Spacer(Modifier.height(10.dp))
                }
                if (result?.second == true) {
                    JadeButton("Terminé", Modifier.fillMaxWidth(), onClick = onBack)
                } else {
                    DangerButton(if (busy) "Envoi…" else "Envoyer le signalement", Modifier.fillMaxWidth()) {
                        if (busy) return@DangerButton
                        busy = true
                        scope.launch {
                            result = container.reports.submit(linkId, reason, comment, selected.toList(), alsoBlock, canBlockHere = !linked).fold(
                                { o ->
                                    buildString {
                                        append(if (o.withEvidence) "Signalement envoyé avec ${selected.size} message${if (selected.size > 1) "s" else ""} rescellé${if (selected.size > 1) "s" else ""}." else "Signalement envoyé (sans preuves).")
                                        if (o.skippedMedia > 0) append(" ${o.skippedMedia} pièce(s) jointe(s) trop volumineuse(s) non jointe(s).")
                                        if (o.blocked) append(" $name est bloqué.")
                                    } to true
                                },
                                { (it.message ?: "Signalement impossible pour le moment.") to false },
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
    SettingRow(
        "Livraison rapide",
        if (on) "Connexion maintenue : prévenu tout de suite. Consomme de la batterie (quelques % par jour) ; une notification discrète reste affichée."
        else "Désactivée : vérification toutes les 15 min, appli fermée (aucun serveur de notifications sur le forfait gratuit).",
        trailing = { TSwitch(on, { container.fastDelivery.set(context.applicationContext, it) }, enabled = container.transport.isRemote) },
    )
}
