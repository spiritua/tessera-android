package com.spiritua.tessera.ui.screens

import com.spiritua.tessera.ui.components.navBarBottom
import com.spiritua.tessera.security.InputRules
import com.spiritua.tessera.R
import androidx.compose.ui.res.stringResource
import com.spiritua.tessera.i18n.Tr
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spiritua.tessera.crypto.MediaCipher
import com.spiritua.tessera.crypto.Shamir
import com.spiritua.tessera.di.AppContainer
import com.spiritua.tessera.lex.ShorthandEngine
import com.spiritua.tessera.transport.Schema
import com.spiritua.tessera.ui.auth.AccountSetup
import com.spiritua.tessera.ui.components.Avatar
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.DangerButton
import com.spiritua.tessera.ui.components.GhostButton
import com.spiritua.tessera.ui.components.GlassCard
import com.spiritua.tessera.ui.components.JadeButton
import com.spiritua.tessera.ui.components.LuciolePoint
import com.spiritua.tessera.ui.components.Pill
import com.spiritua.tessera.ui.components.Rosette
import com.spiritua.tessera.ui.components.SectionTitle
import com.spiritua.tessera.ui.components.SettingRow
import com.spiritua.tessera.ui.components.TField
import com.spiritua.tessera.ui.components.TIcon
import com.spiritua.tessera.ui.components.TIcons
import com.spiritua.tessera.ui.components.TSwitch
import com.spiritua.tessera.ui.components.TopBar
import com.spiritua.tessera.ui.emoji.EmojiCatalog
import com.spiritua.tessera.ui.emoji.EmojiPicker
import com.spiritua.tessera.ui.emoji.LucioleEmoji
import com.spiritua.tessera.ui.emoji.emojiEnglish
import com.spiritua.tessera.ui.emoji.rememberEmojiCatalog
import com.spiritua.tessera.ui.emoji.EmojiGlyph
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

// ============================================================ 8 · Cercle (groupe)

@Composable
fun CircleScreen(onBack: () -> Unit, onVault: () -> Unit) {
    val members = listOf(stringResource(R.string.toi), "Léa", "Marc", "Sami", "Inès").map { MembreUi(it, teinteCercle(it)) }
    Backdrop {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().navBarBottom()) {
            com.spiritua.tessera.ui.nuit.EnTeteRetour(stringResource(R.string.demo_circle_name), stringResource(R.string.cercle_5_membres_acceptes_par), onBack = onBack)
            GlassCard(Modifier.fillMaxWidth().padding(horizontal = 13.dp).padding(top = 13.dp), reflet = true, padding = 21.dp, onClick = onVault) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Constellation(members)
                    com.spiritua.tessera.ui.nuit.ClesCoffre(3, 5, stringResource(R.string.b3_coffre_cles, 3, 5), Modifier.padding(top = 13.dp))
                }
            }
            Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
                GlassCard(Modifier.fillMaxWidth()) {
                    Text("Léa", style = TType.Label)
                    Text("Qa7 mK2r zP9 tVx4 L0w Hn3", style = TType.Body.copy(fontFamily = FontFamily.Monospace, color = TColors.JadeLight))
                    Text(stringResource(R.string.texte_scelle_lu_par_3), style = TType.Small)
                }
                GlassCard(Modifier.fillMaxWidth()) {
                    Text("Marc", style = TType.Label)
                    Text(stringResource(R.string.defi_puzzle_collectif_chacun_6), style = TType.Body)
                    Text(stringResource(R.string.n2_membres_ont_commence), style = TType.Small)
                }
                GlassCard(Modifier.fillMaxWidth(), onClick = onVault) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TIcon(TIcons.Key, tint = TColors.Gold)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.coffre_sami), style = TType.Heading)
                            Text(stringResource(R.string.il_faut_3_cles_sur), style = TType.Small)
                            Text(stringResource(R.string.n2_cles_donnees_donne_tienne), style = TType.Small.copy(color = TColors.Gold))
                        }
                        TIcon(TIcons.Chevron, tint = TColors.Muted, size = 18.dp)
                    }
                }
                GlassCard(Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.fresque_cercle_64_pieces), style = TType.Label)
                    Spacer(Modifier.height(8.dp))
                    MosaicMini(Modifier.fillMaxWidth().height(70.dp), placed = 29)
                }
                Spacer(Modifier.height(6.dp))
                JadeButton(stringResource(R.string.message_au_cercle), Modifier.fillMaxWidth()) {}
            }
        }
    }
}

// ============================================================ Coffre à plusieurs clés (Shamir 3 sur 5)

@Composable
fun MultiKeyScreen(onBack: () -> Unit) {
    val names = listOf(stringResource(R.string.toi), "Léa", "Marc", "Sami", "Inès")
    val colors = names.map { TColors.Or }
    // Vrai partage de Shamir : la clé du coffre (AES-256) est découpée en 5 parts, seuil 3.
    val secret = remember { MediaCipher.newKey() }
    val shares = remember { Shamir.split(secret, 5, 3) }
    val present = remember { mutableStateListOf(true, true, false, false, false) }
    var result by remember { mutableStateOf<String?>(null) }
    val count = present.count { it }
    Backdrop {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            com.spiritua.tessera.ui.nuit.EnTeteRetour(stringResource(R.string.coffre_sami), stringResource(R.string.coffre_plusieurs_cles), onBack = onBack)
            Box(Modifier.fillMaxWidth().height(300.dp), contentAlignment = Alignment.Center) {
                Rosette(Modifier.size(260.dp), color = TColors.Or, alpha = 0.10f, rings = 4)
                Canvas(Modifier.size(224.dp)) {
                    drawCircle(TColors.Or.copy(alpha = 0.28f), style = Stroke(1.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(1.dp.toPx(), 7.dp.toPx()))))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    LuciolePoint(breathe = true, gold = count >= 3)
                }
                for (i in 0 until 5) {
                    val a = -Math.PI / 2 + i * 2 * Math.PI / 5
                    val on = present[i]
                    Column(
                        Modifier.offset((112 * cos(a)).dp, (112 * sin(a)).dp).clickable { present[i] = !present[i]; result = null },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier.size(52.dp).clip(CircleShape).background(if (on) colors[i].copy(alpha = 0.18f) else TColors.Nuit0).border(1.dp, if (on) colors[i].copy(alpha = 0.6f) else TColors.Zinc2.copy(alpha = 0.3f), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) { TIcon(com.spiritua.tessera.ui.nuit.CLE, tint = if (on) TColors.Or else TColors.Zinc, size = 22.dp, stroke = 2f) }
                        Text(names[i], style = TType.Small.copy(color = if (on) TColors.Text else TColors.Muted))
                    }
                }
            }
            Column(Modifier.padding(horizontal = 13.dp)) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    com.spiritua.tessera.ui.nuit.ClesCoffre(count, 5, stringResource(R.string.b3_cles_presentes, count, 3))
                }
                Spacer(Modifier.height(13.dp))
                Text(if (count >= 3) stringResource(R.string.coffre_peut_ouvrir, names.filterIndexed { i, _ -> present[i] }.joinToString(", ")) else stringResource(R.string.touche_membres_presents_il_manque, 3 - count), style = TType.Body.copy(color = TColors.Text))
                Spacer(Modifier.height(12.dp))
                GlassCard(Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.comment_ca_marche), style = TType.Label)
                    Text(stringResource(R.string.cle_coffre_ete_decoupee_5), style = TType.Body)
                }
                result?.let { Spacer(Modifier.height(10.dp)); Text(it, style = TType.Small.copy(color = if (it.startsWith(stringResource(R.string.ouvert_2))) TColors.JadeLight else TColors.Gold)) }
                Spacer(Modifier.height(16.dp))
                JadeButton(stringResource(R.string.ouvrir_ensemble), Modifier.fillMaxWidth(), enabled = count >= 2) {
                    val chosen = shares.filterIndexed { i, _ -> present[i] }
                    val rebuilt = Shamir.combine(chosen)
                    result = if (rebuilt.contentEquals(secret)) Tr.s(R.string.ouvert_cle_reconstituee_avec_parts, count)
                             else Tr.s(R.string.cle_fausse_avec_parts_coffre, count)
                }
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.n3_doivent_rester_connectes_pendant), style = TType.Small)
            }
        }
    }
}

// ============================================================ Options du contact (bloquer, signaler)

@Composable
fun ContactScreen(container: AppContainer, linkId: String, onBack: () -> Unit, onCall: (Boolean) -> Unit, onScanVerify: () -> Unit = {}, onReport: (() -> Unit)? = null) {
    val remote = container.transport.isRemote
    val links by container.vault.links.collectAsStateWithLifecycle()
    val contacts by container.vault.contacts.collectAsStateWithLifecycle()
    val contact = contacts.firstOrNull { it.uid == linkId }
    val link = links.firstOrNull { it.id == linkId }
    val name = link?.name?.let { if (remote) "@$it" else it } ?: contact?.handle?.let { "@$it" } ?: stringResource(R.string.contact)
    var reportOpen by remember { mutableStateOf(false) }
    var reason by remember { mutableStateOf(Schema.REPORT_REASONS.first()) }
    var info by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val reasonLabels = mapOf(
        "spam" to stringResource(R.string.spam), "harcelement" to stringResource(R.string.harcelement), "contenu_illegal" to stringResource(R.string.contenu_illegal),
        "usurpation" to stringResource(R.string.usurpation_identite), "mineur" to stringResource(R.string.mise_danger_mineur), "autre" to stringResource(R.string.autre_2),
    )
    Backdrop {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            TopBar(stringResource(R.string.options_contact), null, onBack = onBack)
            Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Avatar(name, Color(link?.color ?: 0xFF2ED3A0), size = 80.dp, ring = true)
                Spacer(Modifier.height(10.dp))
                Text(name, style = TType.Title)
                Text(
                    when {
                        contact?.keyChanged == true -> stringResource(R.string.cle_securite_changee_2)
                        link?.verified == true -> stringResource(R.string.empreinte_verifiee)
                        else -> stringResource(R.string.empreinte_verifier)
                    },
                    style = TType.Small.copy(color = if (contact?.keyChanged == true) TColors.Gold else TColors.Jade),
                )
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GhostButton(stringResource(R.string.appel), Modifier.weight(1f)) { onCall(false) }
                    GhostButton(stringResource(R.string.video), Modifier.weight(1f)) { onCall(true) }
                    GhostButton(if (link?.muted == true) stringResource(R.string.sourdine) else stringResource(R.string.sourdine_2), Modifier.weight(1f)) { container.vault.setMuted(linkId, link?.muted != true) }
                }
            }
            Column(Modifier.padding(horizontal = 20.dp)) {
                if (remote && contact != null) {
                    if (contact.keyChanged) {
                        KeyChangedBanner(container, linkId, onVerify = onScanVerify)
                        Spacer(Modifier.height(8.dp))
                    }
                    SectionTitle(stringResource(R.string.numero_securite))
                    GlassCard(Modifier.fillMaxWidth(), selected = contact.verified) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TIcon(if (contact.verified) TIcons.Check else TIcons.Shield, tint = if (contact.verified) TColors.Gold else TColors.Text2, size = 18.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(if (contact.verified) stringResource(R.string.verifie_face_face) else stringResource(R.string.non_verifie), style = TType.Label.copy(color = if (contact.verified) TColors.Gold else TColors.Text))
                        }
                        Spacer(Modifier.height(10.dp))
                        val number = remember(contact.ik) { container.messenger.safetyNumber(linkId) }
                        if (number != null) SafetyNumber(number) else Text(stringResource(R.string.indisponible_2), style = TType.Small)
                        Spacer(Modifier.height(10.dp))
                        Text(stringResource(R.string.comparez_ces_60_chiffres_vive), style = TType.Small)
                        ContactDevicesLine(container, linkId)
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            GhostButton(stringResource(R.string.scanner_son_qr), Modifier.weight(1f), onClick = onScanVerify)
                            if (!contact.verified && !contact.keyChanged) {
                                GhostButton(stringResource(R.string.chiffres_correspondent), Modifier.weight(1f), color = TColors.Gold) {
                                    container.messenger.markVerified(linkId)
                                }
                            }
                        }
                    }
                } else if (!remote) {
                    SectionTitle(stringResource(R.string.dans_cette_conversation))
                    GlassCard(Modifier.fillMaxWidth()) {
                        SettingRow(stringResource(R.string.statut_lu), stringResource(R.string.sien_tel_il_partage), stringResource(R.string.masque))
                        SettingRow(stringResource(R.string.fichiers_echanges), stringResource(R.string.memes_regles_lecture_limitee), stringResource(R.string.n2_effaces_dans_23_h))
                        SettingRow(stringResource(R.string.note_verrouillage, name), stringResource(R.string.entendue_sur_ses_vocaux_scelles), "10 s")
                    }
                }
                SectionTitle(stringResource(R.string.securite))
                DangerButton(stringResource(R.string.bloquer, name), Modifier.fillMaxWidth()) {
                    if (remote && container.devices.isLinked) {
                        info = Tr.s(R.string.cet_appareil_est_lie_bloque, name)
                    } else if (remote) {
                        // Bloquer = nouvelle clé d'accès de boîte, remise aux AUTRES contacts : il ne peut plus rien déposer.
                        scope.launch {
                            info = container.messenger.block(linkId).fold(
                                { n -> Tr.p(R.plurals.blocked_new_key_sent, n, name, n) },
                                { Tr.s(R.string.est_bloque_mais_changement_cle, name) },
                            )
                        }
                    } else {
                        container.vault.block(linkId)
                        scope.launch { AccountSetup.rotateAccessKey(container) }
                        info = Tr.s(R.string.est_bloque_boite_nouvelle_cle, name)
                    }
                }
                Spacer(Modifier.height(8.dp))
                DangerButton(stringResource(R.string.signaler, name), Modifier.fillMaxWidth()) { if (remote && onReport != null) onReport() else reportOpen = !reportOpen }
                if (reportOpen) {
                    Spacer(Modifier.height(12.dp))
                    GlassCard(Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.signaler_gardant_controle), style = TType.Heading)
                        Text(stringResource(R.string.personne_chez_luciole_ne_peut_2), style = TType.Body)
                        Spacer(Modifier.height(10.dp))
                        Schema.REPORT_REASONS.forEach { r ->
                            CheckRow(reason == r, { reason = r }, reasonLabels[r] ?: r)
                        }
                        Spacer(Modifier.height(10.dp))
                        DangerButton(stringResource(R.string.envoyer_signalement), Modifier.fillMaxWidth()) {
                            scope.launch {
                                val res = container.transport.report(linkId, reason, null)
                                if (remote) container.messenger.block(linkId) else container.vault.block(linkId)
                                info = if (res.isSuccess) Tr.s(R.string.signalement_envoye_est_bloque, name) else Tr.s(R.string.signalement_impossible_pour_moment)
                                reportOpen = false
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(stringResource(R.string.choix_messages_joindre_comme_preuve), style = TType.Small)
                    }
                }
                info?.let { Spacer(Modifier.height(12.dp)); Text(it, style = TType.Small.copy(color = TColors.Gold)) }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

// ============================================================ Réglages

@Composable
fun SettingsScreen(container: AppContainer, onBack: () -> Unit, onLexicon: () -> Unit, onLegal: () -> Unit = {}, onDeleteAccount: () -> Unit = {}, onQr: (() -> Unit)? = null, onGuide: () -> Unit = {}, onAnimal: () -> Unit = {}, onSauvegarde: () -> Unit = {}) {
    val account by container.account.state.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    val modeSimple = LocalModeSimple.current
    // Le Guetteur ne s'active qu'une fois la caméra autorisée.
    val demanderCamera = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok ->
        container.sessionLock.endExternal()
        if (ok) container.account.update { it.copy(guetteur = true) }
        else android.widget.Toast.makeText(context, com.spiritua.tessera.i18n.Tr.s(R.string.guetteur_sans_camera), android.widget.Toast.LENGTH_LONG).show()
    }
    val mine by container.deviceStore.mine.collectAsStateWithLifecycle()
    val relaisPret by container.relais.disponible.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(Unit) { container.relais.obtenir() }
    val scope = rememberCoroutineScope()
    var confirmWipe by remember { mutableStateOf(false) }
    var diagnostic by remember { mutableStateOf(false) }
    if (diagnostic) com.spiritua.tessera.ui.auth.SetupJournalDialog(onClose = { diagnostic = false })
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()?.substringBefore('-') ?: ""
    }
    val sauvegarde = etatSauvegardeCourt(container)
    SettingsView(
        ui = ReglagesUi(
            name = account.handle.ifBlank { container.transport.label },
            subtitle = when {
                account.handle.isBlank() -> container.transport.label
                container.transport.isRemote -> "@${account.handle}"
                else -> "@${account.handle} · ${container.transport.label}"
            },
            readVisible = account.readStatusVisible,
            shorthand = account.shorthandEnabled,
            peek = account.peekReveal,
            biometric = account.biometricEnabled,
            wipeOnFails = account.wipeOnFails,
            // Visible aussi quand le relais manque mais que l'option est active : les appels sont alors refusés, il faut pouvoir la couper.
            relayOnly = if (relaisPret || account.relayOnly) account.relayOnly else null,
            relaisPret = relaisPret,
            mutedCount = container.vault.links.value.count { it.muted },
            devicesCount = 1 + (mine?.devices?.size ?: 0),
            version = version,
            canShowQr = onQr != null,
            simple = LocalModeSimple.current.actif,
            guetteur = account.guetteur && cameraAutorisee(context),
            guetteurSensibilite = account.guetteurSensibilite,
            sauvegarde = sauvegarde?.first,
            sauvegardeAVerifier = sauvegarde?.second == true,
            frappe = account.frappe.takeIf { container.frappe != null && !container.devices.isLinked },
        ),
        a = ReglagesActions(
            onBack = onBack,
            onQr = { onQr?.invoke() },
            onReadVisible = { v ->
                container.account.update { it.copy(readStatusVisible = v) }
                scope.launch {
                    val ak = container.mailboxKeys.get(AccountSetup.KEY_ACCESS)
                    if (ak != null) container.transport.configureMailbox(com.spiritua.tessera.domain.sha256(ak), v)
                }
            },
            onShorthand = { v -> container.account.update { it.copy(shorthandEnabled = v) } },
            onPeek = { v -> container.account.update { it.copy(peekReveal = v) } },
            onBiometric = { v -> container.account.update { it.copy(biometricEnabled = v) } },
            onWipeOnFails = { v -> container.account.update { it.copy(wipeOnFails = v) } },
            onRelayOnly = { v -> container.account.update { it.copy(relayOnly = v) } },
            onLexicon = onLexicon,
            onDiagnostic = { diagnostic = true },
            onLegal = onLegal,
            onDeleteAccount = onDeleteAccount,
            onWipe = { scope.launch { wipeThisDevice(container) } },
            onGuide = onGuide,
            onAnimal = onAnimal,
            onSauvegarde = onSauvegarde,
            onFrappe = { v ->
                val f = container.frappe
                if (!v) f?.regler(false)
                else if (f != null) scope.launch {
                    f.allumer().onFailure {
                        val texte = com.spiritua.tessera.transport.firebase.FirebaseErrors.safe(it, com.spiritua.tessera.i18n.Tr.s(R.string.reglage_frappe_reseau))
                        android.widget.Toast.makeText(context, texte, android.widget.Toast.LENGTH_LONG).show()
                    }
                }
            },
            onSimple = { modeSimple.basculer() },
            onGuetteur = { v ->
                if (v && !cameraAutorisee(context)) {
                    container.sessionLock.beginExternal()
                    demanderCamera.launch(android.Manifest.permission.CAMERA)
                } else container.account.update { it.copy(guetteur = v) }
            },
            onGuetteurSensibilite = { s -> container.account.update { it.copy(guetteurSensibilite = s) } },
        ),
        ambiance = { AmbianceSettings() },
        language = { LanguageSetting() },
        fastDelivery = { FastDeliverySetting(container) },
        confirmWipe = confirmWipe,
        onConfirmWipe = { confirmWipe = it },
    )
}

// ============================================================ Dictionnaire (consultation seulement)

@Composable
fun LexiconScreen(container: AppContainer, onBack: () -> Unit) {
    val engine by produceState<ShorthandEngine?>(null) { value = runCatching { container.shorthand.get() }.getOrNull() }
    var query by remember { mutableStateOf("") }
    val results = remember(engine, query) { engine?.search(query, 60) ?: emptyList() }
    Backdrop {
        Column(Modifier.fillMaxSize().navigationBarsPadding()) {
            TopBar(stringResource(R.string.ecriture_abregee), engine?.let { stringResource(R.string.raccourcis_consultation_seulement, it.size) } ?: stringResource(R.string.chargement), onBack = onBack)
            Box(Modifier.padding(horizontal = 20.dp)) { TField(query, { query = it }, stringResource(R.string.chercher_raccourci_ou_mot), leading = TIcons.Search, maxLength = InputRules.SEARCH_MAX) }
            Spacer(Modifier.height(10.dp))
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
                items(results, key = { it.shortcut }) { e ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(e.shortcut, style = TType.Label.copy(color = if (e.common) TColors.Jade else TColors.Text, fontFamily = FontFamily.Monospace), modifier = Modifier.width(110.dp))
                        Text(e.full, style = TType.Body.copy(color = TColors.Text), modifier = Modifier.weight(1f))
                        if (e.common) Pill("courant", TColors.Jade)
                    }
                }
            }
        }
    }
}

// ============================================================ Emojis Luzelle

@Composable
fun EmojiScreen(onBack: () -> Unit) {
    if (!rememberEmojiCatalog()) return
    var picked by remember { mutableStateOf<LucioleEmoji?>(null) }
    val en = emojiEnglish()
    Backdrop {
        Column(Modifier.fillMaxSize().navigationBarsPadding()) {
            TopBar(stringResource(R.string.emojis_luciole), stringResource(R.string.emojis_animes_jamais_brouilles, EmojiCatalog.all.size), onBack = onBack)
            picked?.let { e ->
                Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    EmojiGlyph(e, 72.dp)
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text(e.name(en), style = TType.Label)
                        Text(e.token, style = TType.Small)
                    }
                }
            }
            EmojiPicker(onPick = { picked = it }, modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp).weight(1f), height = androidx.compose.ui.unit.Dp.Unspecified)
        }
    }
}

/** Réglages « Ambiance » : ciel vivant, parallaxe, vibrations (préférences d'affichage locales) ; « Réduire les animations » suit Android. */
@Composable
fun AmbianceSettings() {
    val living by com.spiritua.tessera.ui.theme.ambianceState(com.spiritua.tessera.ui.theme.Ambiance.livingSky)
    val parallax by com.spiritua.tessera.ui.theme.ambianceState(com.spiritua.tessera.ui.theme.Ambiance.parallax)
    val haptics by com.spiritua.tessera.ui.theme.ambianceState(com.spiritua.tessera.ui.theme.Ambiance.haptics)
    val motion = com.spiritua.tessera.ui.theme.motionAllowed()
    com.spiritua.tessera.ui.nuit.CarteListe {
        com.spiritua.tessera.ui.nuit.LigneReglage(stringResource(R.string.np_ciel_vivant), stringResource(R.string.np_ciel_vivant_detail), trailing = {
            TSwitch(living, { com.spiritua.tessera.ui.theme.Ambiance.setLivingSky(it) }, enabled = motion, description = stringResource(R.string.np_ciel_vivant))
        })
        com.spiritua.tessera.ui.nuit.Sep()
        com.spiritua.tessera.ui.nuit.LigneReglage(stringResource(R.string.np_parallaxe), stringResource(R.string.np_parallaxe_detail), trailing = {
            TSwitch(parallax, { com.spiritua.tessera.ui.theme.Ambiance.setParallax(it) }, enabled = motion && living, description = stringResource(R.string.np_parallaxe))
        })
        com.spiritua.tessera.ui.nuit.Sep()
        com.spiritua.tessera.ui.nuit.LigneReglage(stringResource(R.string.np_vibrations), trailing = {
            TSwitch(haptics, { com.spiritua.tessera.ui.theme.Ambiance.setHaptics(it) }, description = stringResource(R.string.np_vibrations))
        })
        com.spiritua.tessera.ui.nuit.Sep()
        // Lecture seule : l'interrupteur reflète « Supprimer les animations » d'Android.
        com.spiritua.tessera.ui.nuit.LigneReglage(
            stringResource(R.string.b3_reduire_animations),
            if (motion) stringResource(R.string.b3_reduire_animations_detail) else stringResource(R.string.np_animations_systeme),
            trailing = { TSwitch(!motion, {}, enabled = false, description = stringResource(R.string.b3_reduire_animations)) },
        )
    }
}
