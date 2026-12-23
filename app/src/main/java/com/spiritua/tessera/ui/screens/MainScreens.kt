package com.spiritua.tessera.ui.screens

import com.spiritua.tessera.R
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.spiritua.tessera.i18n.Tr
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spiritua.tessera.crypto.signal.ProtocolSelfTest
import com.spiritua.tessera.data.Contact
import com.spiritua.tessera.data.Link
import com.spiritua.tessera.di.AppContainer
import com.spiritua.tessera.security.KeystoreVault
import com.spiritua.tessera.ui.components.Avatar
import com.spiritua.tessera.ui.components.GlassCard
import com.spiritua.tessera.ui.components.GhostButton
import com.spiritua.tessera.ui.components.JadeButton
import com.spiritua.tessera.ui.components.Pill
import com.spiritua.tessera.ui.components.Rosette
import com.spiritua.tessera.ui.components.SectionTitle
import com.spiritua.tessera.ui.components.TIcon
import com.spiritua.tessera.ui.components.TIcons
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val PALETTE = listOf(TColors.Jade, TColors.JadeLight, TColors.Steel, TColors.Gold, TColors.Lilac)

/** Colonne défilante commune aux onglets (laisse la place à la capsule de navigation). */
@Composable
fun TabColumn(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 120.dp),
    ) { content() }
}

// ============================================================ 1 · Coffre (accueil)

@Composable
fun HomeScreen(container: AppContainer, onLink: (String) -> Unit, onRequests: () -> Unit, onSettings: () -> Unit, onCircle: () -> Unit, onMosaic: () -> Unit, onAddContact: () -> Unit = {}) {
    val remote = container.transport.isRemote
    val links by container.vault.links.collectAsStateWithLifecycle()
    val contacts by container.vault.contacts.collectAsStateWithLifecycle()
    val incoming = contacts.filter { it.status == Contact.RECEIVED && !it.blocked }
    val requests by container.vault.requests.collectAsStateWithLifecycle()
    val account by container.account.state.collectAsStateWithLifecycle()
    TabColumn {
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("COFFRE", style = TType.Caps)
                Text("Luciole", style = TType.Display)
            }
            Pill(stringResource(R.string.shield_score, 92), TColors.Gold)
            Spacer(Modifier.width(10.dp))
            Box(Modifier.size(40.dp).clip(CircleShape).background(TColors.Card).clickable(onClick = onSettings), contentAlignment = Alignment.Center) {
                TIcon(TIcons.Gear, tint = TColors.Text2, size = 20.dp)
            }
        }
        if (!container.transport.isRemote) {
            Spacer(Modifier.height(8.dp)); Pill(stringResource(R.string.mode_demo_hors_ligne_donnees), TColors.Gold)
        }
        Spacer(Modifier.height(16.dp))
        GlassCard(Modifier.fillMaxWidth()) {
            Box {
                Rosette(Modifier.size(150.dp).align(Alignment.CenterEnd), alpha = 0.14f)
                Column {
                    Text(stringResource(R.string.coffre_2), style = TType.Title)
                    val sealed = links.sumOf { it.badge }
                    Text(pluralStringResource(R.plurals.sealed_waiting, sealed, sealed), style = TType.Body)
                    Spacer(Modifier.height(12.dp))
                    Text(if (account.handle.isNotBlank()) "@${account.handle}" else "", style = TType.Small.copy(color = TColors.Jade))
                }
            }
        }
        if (incoming.isNotEmpty()) {
            SectionTitle(stringResource(R.string.demandes_contact))
            incoming.forEach { ContactRequestCard(container, it) }
        }
        if (!remote) {
        Spacer(Modifier.height(12.dp))
        GlassCard(Modifier.fillMaxWidth(), onClick = onMosaic) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MosaicMini(Modifier.size(84.dp))
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.mosaique_avec_lea), style = TType.Heading)
                    Text(stringResource(R.string.n68_posee), style = TType.Body)
                    Text(stringResource(R.string.n4_pieces_aujourd_hui), style = TType.Small.copy(color = TColors.Gold))
                }
                TIcon(TIcons.Chevron, tint = TColors.Muted, size = 18.dp)
            }
        }
        }
        SectionTitle(stringResource(R.string.liens))
        val visible = links.filterNot { it.blocked }
        if (remote && visible.isEmpty()) {
            GlassCard(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.aucun_lien_pour_instant), style = TType.Heading)
                Text(stringResource(R.string.ajoute_quelqu_face_face_qr), style = TType.Body)
            }
            Spacer(Modifier.height(10.dp))
        }
        visible.forEach { LinkRow(it, remote) { onLink(it.id) }; Spacer(Modifier.height(10.dp)) }
        if (remote) {
            JadeButton(stringResource(R.string.ajouter_lien), Modifier.fillMaxWidth(), onClick = onAddContact)
            Spacer(Modifier.height(10.dp))
            CirclesHomeCards(container, onCircle = onCircle, onRequests = onRequests)
        }
        if (!remote) {
        GlassCard(Modifier.fillMaxWidth(), onClick = onCircle) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TIcon(TIcons.Users, tint = TColors.Lilac)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.cercle_5), style = TType.Label)
                    Text(stringResource(R.string.coffre_sami_2_cles_sur), style = TType.Small)
                }
                TIcon(TIcons.Chevron, tint = TColors.Muted, size = 18.dp)
            }
        }
        }
        if (requests.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            GlassCard(Modifier.fillMaxWidth(), onClick = onRequests) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TIcon(TIcons.Requests, tint = TColors.Gold)
                    Spacer(Modifier.width(12.dp))
                    Text(stringResource(R.string.demande_partager_photos, requests.first().from), style = TType.Label, modifier = Modifier.weight(1f))
                    Text(stringResource(R.string.voir), style = TType.Label.copy(color = TColors.Jade))
                }
            }
        }
    }
}

@Composable
fun LinkRow(link: Link, remote: Boolean = false, onClick: () -> Unit) {
    GlassCard(Modifier.fillMaxWidth(), radius = 20.dp, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(link.name, Color(link.color), ring = link.badge > 0)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (remote) "@${link.name}" else link.name, style = TType.Heading)
                    if (remote && link.verified) { Spacer(Modifier.width(6.dp)); TIcon(TIcons.Check, tint = TColors.Gold, size = 14.dp) }
                    if (link.keyChanged) { Spacer(Modifier.width(6.dp)); TIcon(TIcons.Alert, tint = TColors.Gold, size = 15.dp) }
                    if (link.muted) { Spacer(Modifier.width(6.dp)); TIcon(TIcons.BellOff, tint = TColors.Muted, size = 14.dp) }
                }
                Text(link.state, style = TType.Small)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(link.time, style = TType.Small)
                if (link.badge > 0) {
                    Spacer(Modifier.height(4.dp))
                    Box(Modifier.size(22.dp).clip(CircleShape).background(TColors.Jade), contentAlignment = Alignment.Center) {
                        Text("${link.badge}", style = TType.Small.copy(color = TColors.Bg, fontWeight = FontWeight.ExtraBold))
                    }
                }
            }
        }
    }
}

@Composable
fun MosaicMini(modifier: Modifier = Modifier, placed: Int = 33) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        for (r in 0 until 6) Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            for (c in 0 until 8) {
                val i = r * 8 + c
                Box(Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(2.dp)).background(if (i < placed) PALETTE[(i * 7 + (i shr 3)) % 5] else TColors.Line))
            }
        }
    }
}

// ============================================================ 5 · Mosaïque du lien

@Composable
fun MosaicScreen(container: AppContainer) {
    val placed by container.vault.mosaicPlaced.collectAsStateWithLifecycle()
    TabColumn {
        Text(stringResource(R.string.mosaique_lien), style = TType.Caps, modifier = Modifier.padding(top = 14.dp))
        Text(stringResource(R.string.toi_lea), style = TType.Display)
        Text(stringResource(R.string.depuis_2_novembre), style = TType.Small)
        Spacer(Modifier.height(16.dp))
        GlassCard(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.fresque_1_maree_haute), style = TType.Label)
            Spacer(Modifier.height(10.dp))
            Column(Modifier.fillMaxWidth().aspectRatio(12f / 9f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                for (r in 0 until 9) Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    for (c in 0 until 12) {
                        val i = r * 12 + c
                        val sky = r < 4
                        val sun = (r - 3) * (r - 3) + (c - 8) * (c - 8) < 3.2
                        val sea = r >= 6
                        val col = when {
                            sun -> Color(0xFFE8D29A)
                            sky -> if (r < 1) Color(0xFF13271F) else if (r < 3) Color(0xFF1F6B52) else TColors.Jade
                            sea -> if (r < 8) Color(0xFF2F6FB8) else Color(0xFF1E4C86)
                            else -> Color(0xFF1E2321)
                        }
                        val isPlaced = ((i * 37) % 120) < placed
                        Box(Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(2.dp)).background(if (isPlaced) col else TColors.Line.copy(alpha = 0.5f)))
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatCard("$placed", stringResource(R.string.pieces_posees), Modifier.weight(1f))
            StatCard("${120 - placed}", stringResource(R.string.avant_fin), Modifier.weight(1f))
            StatCard("3", stringResource(R.string.sceaux_gagnes), Modifier.weight(1f), TColors.Gold)
        }
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.chaque_message_scelle_entre_vous), style = TType.Body)
        SectionTitle(stringResource(R.string.sceaux_lien))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(Triple(stringResource(R.string.comete), TColors.Jade, 1f), Triple(stringResource(R.string.maree), TColors.JadeLight, 1f), Triple(stringResource(R.string.aube), TColors.Gold, 1f), Triple(stringResource(R.string.mural_n, 2), TColors.Steel, 0.4f)).forEach { (n, c, o) ->
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                    Box(Modifier.size(54.dp).clip(CircleShape).background(c.copy(alpha = 0.16f * o)).border(1.5.dp, c.copy(alpha = o), CircleShape), contentAlignment = Alignment.Center) {
                        TIcon(TIcons.Piece, tint = c.copy(alpha = o))
                    }
                    Text(n, style = TType.Small)
                }
            }
        }
    }
}

@Composable
fun StatCard(value: String, label: String, modifier: Modifier = Modifier, color: Color = TColors.Jade) {
    GlassCard(modifier, radius = 18.dp) {
        Text(value, style = TType.Title.copy(color = color, fontSize = 28.sp))
        Text(label, style = TType.Small)
    }
}

// ============================================================ 6 · Demandes de partage

@Composable
fun RequestsScreen(container: AppContainer) {
    val requests by container.vault.requests.collectAsStateWithLifecycle()
    val contacts by container.vault.contacts.collectAsStateWithLifecycle()
    val incoming = contacts.filter { it.status == Contact.RECEIVED && !it.blocked }
    val logs by container.vault.logs.collectAsStateWithLifecycle()
    var done by remember { mutableStateOf<String?>(null) }
    TabColumn {
        Text(stringResource(R.string.demandes_partage), style = TType.Caps, modifier = Modifier.padding(top = 14.dp))
        Text(stringResource(R.string.demandes), style = TType.Display)
        Text(stringResource(R.string.rien_ne_circule_sans_accord), style = TType.Body)
        Spacer(Modifier.height(12.dp))
        val remote = container.transport.isRemote
        if (!remote) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill(stringResource(R.string.recues, requests.size), TColors.Jade)
                Pill(stringResource(R.string.envoyees_2), TColors.Text2)
            }
        }
        Spacer(Modifier.height(14.dp))
        if (incoming.isNotEmpty()) {
            SectionTitle(stringResource(R.string.demandes_contact))
            incoming.forEach { ContactRequestCard(container, it) }
        }
        // Mode serveur : vraies demandes (partage, Cercles, coffres) et vrai journal.
        if (remote) CirclesRequestsSection(container)
        if (!remote) requests.forEach { r ->
            GlassCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(r.from, TColors.JadeLight, size = 40.dp)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(r.from, style = TType.Heading)
                        Text(stringResource(R.string.veut_transferer, r.what), style = TType.Small)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.vers), style = TType.Small); Spacer(Modifier.width(8.dp))
                    Avatar(r.to, TColors.Steel, size = 26.dp); Spacer(Modifier.width(6.dp))
                    Text(r.to, style = TType.Label)
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Pill(stringResource(R.string.only_recipient, r.to), TColors.Text2); Pill(stringResource(R.string.n1_seule_fois), TColors.Text2)
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Pill(stringResource(R.string.valable_10_min), TColors.Gold); Pill(stringResource(R.string.dans_luciole_uniquement), TColors.Jade)
                }
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    JadeButton(stringResource(R.string.autoriser), Modifier.weight(1f)) {
                        container.vault.answerRequest(r.id, true)
                        done = Tr.s(R.string.autorisation_signee_envoyee_peut_transfe, r.from, r.to)
                    }
                    GhostButton(stringResource(R.string.refuser), Modifier.weight(1f)) {
                        container.vault.answerRequest(r.id, false)
                        done = Tr.s(R.string.refus_envoye_photo_reste_entre)
                    }
                }
            }
        }
        done?.let { Spacer(Modifier.height(10.dp)); GlassCard(Modifier.fillMaxWidth()) { Text(it, style = TType.Body.copy(color = TColors.JadeLight)) } }
        if (!remote) SectionTitle(stringResource(R.string.journal_autorisations))
        if (!remote) logs.forEach { l ->
            Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.Top) {
                Box(Modifier.padding(top = 5.dp).size(8.dp).clip(CircleShape).background(Color(l.color)))
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(l.title, style = TType.Label)
                    Text(l.detail, style = TType.Small)
                }
            }
        }
    }
}

// ============================================================ 7 · Bouclier (sécurité)

@Composable
fun ShieldScreen(container: AppContainer, onSettings: () -> Unit, onLexicon: () -> Unit, onEmoji: () -> Unit, onLinkDevice: () -> Unit = {}) {
    var report by remember { mutableStateOf<ProtocolSelfTest.Report?>(null) }
    var running by remember { mutableStateOf(false) }
    var fingerprint by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    TabColumn {
        Text("BOUCLIER", style = TType.Caps, modifier = Modifier.padding(top = 14.dp))
        Text(stringResource(R.string.bouclier_2), style = TType.Display)
        Spacer(Modifier.height(14.dp))
        GlassCard(Modifier.fillMaxWidth()) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Rosette(Modifier.size(190.dp), alpha = 0.2f, rings = 4)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("92", style = TType.Display.copy(fontSize = 64.sp, color = TColors.Gold))
                    Text(stringResource(R.string.out_of_100), style = TType.Small)
                }
            }
            Text(stringResource(R.string.coffre_est_solide), style = TType.Heading)
            Text(stringResource(R.string.n2_gestes_pour_atteindre_100), style = TType.Body)
        }
        SectionTitle(stringResource(R.string.faire))
        TodoRow(stringResource(R.string.verifier_empreinte_sami_face_face), "+5")
        TodoRow(stringResource(R.string.activer_sauvegarde_chiffree), "+3")
        SectionTitle(stringResource(R.string.actif))
        listOf(
            stringResource(R.string.biometrie_forte_code) to stringResource(R.string.exiges_chaque_ouverture),
            stringResource(R.string.cle_neuve_chaque_message) to stringResource(R.string.double_ratchet_protocole_signal_pqxdh),
            "Anti-capture" to stringResource(R.string.captures_enregistrement_bloques),
            stringResource(R.string.cle_materielle) to if (KeystoreVault.isStrongBoxBacked) stringResource(R.string.puce_strongbox) else stringResource(R.string.android_keystore_tee),
            stringResource(R.string.appareils_signes) to if (container.devices.isLinked) stringResource(R.string.appareil_lie_2, container.deviceStore.deviceId()) else stringResource(R.string.ce_telephone_principal_2),
        ).forEach { (t, d) ->
            Row(Modifier.padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(28.dp).clip(CircleShape).background(TColors.Jade.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) { TIcon(TIcons.Check, tint = TColors.Jade, size = 16.dp) }
                Spacer(Modifier.width(12.dp))
                Column { Text(t, style = TType.Label); Text(d, style = TType.Small) }
            }
        }
        DevicesCard(container, onLink = onLinkDevice)
        SectionTitle(stringResource(R.string.verifications))
        GlassCard(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.mon_empreinte_securite), style = TType.Label)
            Text(fingerprint ?: stringResource(R.string.comparer_face_face_avec_contacts), style = TType.Body.copy(color = if (fingerprint != null) TColors.Jade else TColors.Text2))
            Spacer(Modifier.height(10.dp))
            GhostButton(stringResource(R.string.afficher_mon_empreinte), Modifier.fillMaxWidth()) {
                scope.launch {
                    fingerprint = withContext(Dispatchers.Default) {
                        runCatching { container.crypto.ensureIdentity(); container.crypto.fingerprint() }.getOrElse { Tr.s(R.string.indisponible) }
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        GlassCard(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.auto_test_chiffrement), style = TType.Label)
            Text(stringResource(R.string.session_pqxdh_double_ratchet_aes), style = TType.Small)
            report?.let { r ->
                Spacer(Modifier.height(8.dp))
                r.lines.forEach { Text("• $it", style = TType.Small.copy(color = if (r.ok) TColors.JadeLight else TColors.Danger)) }
            }
            Spacer(Modifier.height(10.dp))
            JadeButton(if (running) stringResource(R.string.test_cours) else stringResource(R.string.lancer_auto_test), Modifier.fillMaxWidth(), enabled = !running) {
                running = true
                scope.launch {
                    report = withContext(Dispatchers.Default) { ProtocolSelfTest.run() }
                    running = false
                }
            }
        }
        SectionTitle(stringResource(R.string.outils))
        GhostButton(stringResource(R.string.dictionnaire_ecriture_abregee), Modifier.fillMaxWidth(), onClick = onLexicon)
        Spacer(Modifier.height(8.dp))
        GhostButton(stringResource(R.string.emojis_luciole), Modifier.fillMaxWidth(), onClick = onEmoji)
        Spacer(Modifier.height(8.dp))
        GhostButton(stringResource(R.string.reglages), Modifier.fillMaxWidth(), onClick = onSettings)
    }
}

@Composable
private fun TodoRow(text: String, gain: String) {
    GlassCard(Modifier.fillMaxWidth().padding(bottom = 8.dp), radius = 18.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text, style = TType.Label, modifier = Modifier.weight(1f))
            Pill(gain, TColors.Gold)
        }
    }
}
