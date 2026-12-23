package com.spiritua.tessera.ui.screens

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
    val members = listOf(stringResource(R.string.toi) to TColors.Jade, "Léa" to TColors.Gold, "Marc" to TColors.JadeLight, "Sami" to TColors.Steel, "Inès" to TColors.Lilac)
    Backdrop {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            TopBar(stringResource(R.string.demo_circle_name), stringResource(R.string.cercle_5_membres_acceptes_par), onBack = onBack)
            Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy((-10).dp)) {
                members.forEach { (n, c) -> Avatar(n, c, size = 44.dp) }
            }
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
    val colors = listOf(TColors.Jade, TColors.Gold, TColors.JadeLight, TColors.Steel, TColors.Lilac)
    // Vrai partage de Shamir : la clé du coffre (AES-256) est découpée en 5 parts, seuil 3.
    val secret = remember { MediaCipher.newKey() }
    val shares = remember { Shamir.split(secret, 5, 3) }
    val present = remember { mutableStateListOf(true, true, false, false, false) }
    var result by remember { mutableStateOf<String?>(null) }
    val count = present.count { it }
    Backdrop {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            TopBar(stringResource(R.string.coffre_sami), stringResource(R.string.coffre_plusieurs_cles), onBack = onBack)
            Box(Modifier.fillMaxWidth().height(300.dp), contentAlignment = Alignment.Center) {
                Rosette(Modifier.size(260.dp), alpha = 0.16f, rings = 4)
                Canvas(Modifier.size(224.dp)) {
                    drawCircle(TColors.Line, style = Stroke(1.5f))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("$count / 3", style = TType.Display.copy(color = if (count >= 3) TColors.Jade else TColors.Gold))
                    Text(stringResource(R.string.cles_2), style = TType.Small)
                }
                for (i in 0 until 5) {
                    val a = -Math.PI / 2 + i * 2 * Math.PI / 5
                    val on = present[i]
                    Column(
                        Modifier.offset((112 * cos(a)).dp, (112 * sin(a)).dp).clickable { present[i] = !present[i]; result = null },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier.size(52.dp).clip(CircleShape).background(if (on) colors[i] else TColors.Bg).border(1.5.dp, if (on) colors[i] else TColors.Line, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) { TIcon(TIcons.Key, tint = if (on) TColors.Bg else TColors.Dim) }
                        Text(names[i], style = TType.Small.copy(color = if (on) TColors.Text else TColors.Muted))
                    }
                }
            }
            Column(Modifier.padding(20.dp)) {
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
fun SettingsScreen(container: AppContainer, onBack: () -> Unit, onLexicon: () -> Unit, onLegal: () -> Unit = {}, onDeleteAccount: () -> Unit = {}) {
    val account by container.account.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var confirmWipe by remember { mutableStateOf(false) }
    var diagnostic by remember { mutableStateOf(false) }
    if (diagnostic) com.spiritua.tessera.ui.auth.SetupJournalDialog(onClose = { diagnostic = false })
    Backdrop {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            TopBar(stringResource(R.string.reglages), if (account.handle.isNotBlank()) "@${account.handle} · ${container.transport.label}" else container.transport.label, onBack = onBack)
            Column(Modifier.padding(horizontal = 20.dp)) {
                SectionTitle(stringResource(R.string.notifications))
                GlassCard(Modifier.fillMaxWidth()) {
                    SettingRow(stringResource(R.string.apercu_messages), stringResource(R.string.nouveau_message_scelle_rien_plus), stringResource(R.string.jamais), TColors.Gold)
                    SettingRow(stringResource(R.string.sourdine_2), stringResource(R.string.par_lien_ou_par_cercle), stringResource(R.string.sourdine_3, container.vault.links.value.count { it.muted }))
                    FastDeliverySetting(container)
                }
                SectionTitle(stringResource(R.string.np_ambiance))
                AmbianceSettings()
                SectionTitle(stringResource(R.string.confidentialite))
                GlassCard(Modifier.fillMaxWidth()) {
                    SettingRow(
                        stringResource(R.string.statut_lu),
                        stringResource(R.string.montrer_quand_j_ai_lu),
                        trailing = {
                            TSwitch(account.readStatusVisible, { v ->
                                container.account.update { it.copy(readStatusVisible = v) }
                                scope.launch {
                                    val ak = container.mailboxKeys.get(AccountSetup.KEY_ACCESS)
                                    if (ak != null) container.transport.configureMailbox(com.spiritua.tessera.domain.sha256(ak), v)
                                }
                            })
                        },
                    )
                    SettingRow(stringResource(R.string.ma_note_verrouillage), stringResource(R.string.entendue_sur_mes_vocaux_scelles), stringResource(R.string.bruit_brouille))
                    SettingRow(stringResource(R.string.revelation_sous_doigt), stringResource(R.string.images_textes_image_apparait_sous), trailing = {
                        TSwitch(account.peekReveal, { v -> container.account.update { it.copy(peekReveal = v) } })
                    })
                    SettingRow(stringResource(R.string.mode_ecriture_abrege), stringResource(R.string.bnjr_espace_bonjour), trailing = {
                        TSwitch(account.shorthandEnabled, { v -> container.account.update { it.copy(shorthandEnabled = v) } })
                    })
                    SettingRow(stringResource(R.string.dictionnaire_raccourcis), stringResource(R.string.consultable_seulement_20_094_raccourcis), stringResource(R.string.ouvrir), TColors.Jade, onClick = onLexicon)
                    SettingRow(stringResource(R.string.biometrie), stringResource(R.string.empreinte_ou_visage_plus_code), trailing = {
                        TSwitch(account.biometricEnabled, { v -> container.account.update { it.copy(biometricEnabled = v) } })
                    })
                    SettingRow(stringResource(R.string.effacement_apres_echecs), stringResource(R.string.effacement_apres_echecs_detail), trailing = {
                        TSwitch(account.wipeOnFails, { v -> container.account.update { it.copy(wipeOnFails = v) } })
                    })
                    if (com.spiritua.tessera.calls.CallConfig.hasTurn) {
                        SettingRow(stringResource(R.string.appels_toujours_relayer), stringResource(R.string.appels_toujours_relayer_detail), trailing = {
                            TSwitch(account.relayOnly, { v -> container.account.update { it.copy(relayOnly = v) } })
                        })
                    }
                }
                SectionTitle(stringResource(R.string.anti_capture_toujours_actif))
                GlassCard(Modifier.fillMaxWidth()) {
                    SettingRow(stringResource(R.string.captures_enregistrement_ecran), stringResource(R.string.bloques_dans_toute_appli), stringResource(R.string.bloque), TColors.Gold)
                    SettingRow(stringResource(R.string.capture_son), stringResource(R.string.vocaux_appels_proteges_autres_applis), stringResource(R.string.bloque), TColors.Gold)
                }
                SectionTitle(stringResource(R.string.appareils_fichiers))
                GlassCard(Modifier.fillMaxWidth()) {
                    SettingRow(
                        stringResource(R.string.appareils_lies),
                        stringResource(R.string.tablette_ou_2e_telephone_par),
                        "${1 + (container.deviceStore.mine.collectAsStateWithLifecycle().value?.devices?.size ?: 0)}",
                    )
                    SettingRow(stringResource(R.string.fichiers_pdf_documents), stringResource(R.string.memes_regles_lecture_limitee_24), stringResource(R.string.actives), TColors.JadeLight)
                }
                SectionTitle(stringResource(R.string.compte))
                GlassCard(Modifier.fillMaxWidth()) {
                    LanguageSetting()
                    SettingRow(stringResource(R.string.diag_reglage), stringResource(R.string.diag_reglage_detail), stringResource(R.string.diag_ouvrir), TColors.Jade, onClick = { diagnostic = true })
                    SettingRow(stringResource(R.string.informations_legales), stringResource(R.string.conditions_confidentialite_suppression_c), stringResource(R.string.ouvrir), TColors.Jade, onClick = onLegal)
                    SettingRow(stringResource(R.string.supprimer_mon_compte), stringResource(R.string.serveur_telephone_double_confirmation_co), stringResource(R.string.supprimer), TColors.Danger, onClick = onDeleteAccount)
                }
                Spacer(Modifier.height(12.dp))
                if (!confirmWipe) {
                    DangerButton(stringResource(R.string.se_deconnecter_tout_effacer_ce), Modifier.fillMaxWidth()) { confirmWipe = true }
                } else {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.tout_effacer), style = TType.Heading)
                        Text(stringResource(R.string.cles_code_messages_tout_sera), style = TType.Body)
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            GhostButton(stringResource(R.string.annuler), Modifier.weight(1f)) { confirmWipe = false }
                            DangerButton(stringResource(R.string.effacer), Modifier.weight(1f)) {
                                scope.launch { wipeThisDevice(container) }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(30.dp))
            }
        }
    }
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

// ============================================================ Emojis Luciole

@Composable
fun EmojiScreen(onBack: () -> Unit) {
    val all = remember { EmojiCatalog.all }
    Backdrop {
        Column(Modifier.fillMaxSize().navigationBarsPadding()) {
            TopBar(stringResource(R.string.emojis_luciole), stringResource(R.string.emojis_animes_jamais_brouilles, all.size), onBack = onBack)
            LazyVerticalGrid(GridCells.Adaptive(56.dp), Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
                items(all, key = { it.id }) { e ->
                    Box(Modifier.padding(4.dp).size(52.dp), contentAlignment = Alignment.Center) { EmojiGlyph(e, 46.dp) }
                }
            }
        }
    }
}

/** Réglages « Ambiance » : ciel vivant, parallaxe, vibrations (préférences d'affichage locales). */
@Composable
fun AmbianceSettings() {
    val living by com.spiritua.tessera.ui.theme.ambianceState(com.spiritua.tessera.ui.theme.Ambiance.livingSky)
    val parallax by com.spiritua.tessera.ui.theme.ambianceState(com.spiritua.tessera.ui.theme.Ambiance.parallax)
    val haptics by com.spiritua.tessera.ui.theme.ambianceState(com.spiritua.tessera.ui.theme.Ambiance.haptics)
    val motion = com.spiritua.tessera.ui.theme.motionAllowed()
    GlassCard(Modifier.fillMaxWidth()) {
        SettingRow(stringResource(R.string.np_ciel_vivant), stringResource(R.string.np_ciel_vivant_detail), trailing = {
            TSwitch(living, { com.spiritua.tessera.ui.theme.Ambiance.setLivingSky(it) }, enabled = motion, description = stringResource(R.string.np_ciel_vivant))
        })
        SettingRow(stringResource(R.string.np_parallaxe), stringResource(R.string.np_parallaxe_detail), trailing = {
            TSwitch(parallax, { com.spiritua.tessera.ui.theme.Ambiance.setParallax(it) }, enabled = motion && living, description = stringResource(R.string.np_parallaxe))
        })
        SettingRow(stringResource(R.string.np_vibrations), stringResource(R.string.np_vibrations_detail), trailing = {
            TSwitch(haptics, { com.spiritua.tessera.ui.theme.Ambiance.setHaptics(it) }, description = stringResource(R.string.np_vibrations))
        })
        if (!motion) Text(stringResource(R.string.np_animations_systeme), style = TType.Small, modifier = Modifier.padding(top = 5.dp))
    }
}
