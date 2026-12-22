package com.spiritua.tessera.ui.screens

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
                Text("Tessera", style = TType.Display)
            }
            Pill("Bouclier 92", TColors.Gold)
            Spacer(Modifier.width(10.dp))
            Box(Modifier.size(40.dp).clip(CircleShape).background(TColors.Card).clickable(onClick = onSettings), contentAlignment = Alignment.Center) {
                TIcon(TIcons.Gear, tint = TColors.Text2, size = 20.dp)
            }
        }
        if (!container.transport.isRemote) {
            Spacer(Modifier.height(8.dp)); Pill("Mode démo hors ligne · données de démonstration", TColors.Gold)
        }
        Spacer(Modifier.height(16.dp))
        GlassCard(Modifier.fillMaxWidth()) {
            Box {
                Rosette(Modifier.size(150.dp).align(Alignment.CenterEnd), alpha = 0.14f)
                Column {
                    Text("Ton coffre", style = TType.Title)
                    val sealed = links.sumOf { it.badge }
                    Text("$sealed messages scellés t'attendent.", style = TType.Body)
                    Spacer(Modifier.height(12.dp))
                    Text(if (account.handle.isNotBlank()) "@${account.handle}" else "", style = TType.Small.copy(color = TColors.Jade))
                }
            }
        }
        if (incoming.isNotEmpty()) {
            SectionTitle("Demandes de contact")
            incoming.forEach { ContactRequestCard(container, it) }
        }
        if (!remote) {
        Spacer(Modifier.height(12.dp))
        GlassCard(Modifier.fillMaxWidth(), onClick = onMosaic) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MosaicMini(Modifier.size(84.dp))
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("Mosaïque avec Léa", style = TType.Heading)
                    Text("68 % posée", style = TType.Body)
                    Text("+4 pièces aujourd'hui", style = TType.Small.copy(color = TColors.Gold))
                }
                TIcon(TIcons.Chevron, tint = TColors.Muted, size = 18.dp)
            }
        }
        }
        SectionTitle("Tes liens")
        val visible = links.filterNot { it.blocked }
        if (remote && visible.isEmpty()) {
            GlassCard(Modifier.fillMaxWidth()) {
                Text("Aucun lien pour l'instant", style = TType.Heading)
                Text("Ajoute quelqu'un en face à face (QR, lien vérifié) ou par son @pseudo exact.", style = TType.Body)
            }
            Spacer(Modifier.height(10.dp))
        }
        visible.forEach { LinkRow(it, remote) { onLink(it.id) }; Spacer(Modifier.height(10.dp)) }
        if (remote) {
            JadeButton("Ajouter un lien", Modifier.fillMaxWidth(), onClick = onAddContact)
            Spacer(Modifier.height(10.dp))
            CirclesHomeCards(container, onCircle = onCircle, onRequests = onRequests)
        }
        if (!remote) {
        GlassCard(Modifier.fillMaxWidth(), onClick = onCircle) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TIcon(TIcons.Users, tint = TColors.Lilac)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Cercle « Les 5 »", style = TType.Label)
                    Text("Coffre de Sami · 2 clés sur 3", style = TType.Small)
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
                    Text("${requests.first().from} demande à partager une de tes photos", style = TType.Label, modifier = Modifier.weight(1f))
                    Text("Voir", style = TType.Label.copy(color = TColors.Jade))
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
        Text("MOSAÏQUE DU LIEN", style = TType.Caps, modifier = Modifier.padding(top = 14.dp))
        Text("Toi & Léa", style = TType.Display)
        Text("depuis le 2 novembre", style = TType.Small)
        Spacer(Modifier.height(16.dp))
        GlassCard(Modifier.fillMaxWidth()) {
            Text("Fresque n° 1 : « Marée haute »", style = TType.Label)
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
            StatCard("$placed", "pièces posées", Modifier.weight(1f))
            StatCard("${120 - placed}", "avant la fin", Modifier.weight(1f))
            StatCard("3", "sceaux gagnés", Modifier.weight(1f), TColors.Gold)
        }
        Spacer(Modifier.height(12.dp))
        Text("Chaque message scellé entre vous pose une pièce. La fresque n'existe que sur vos deux téléphones : le serveur ne la voit jamais.", style = TType.Body)
        SectionTitle("Sceaux du lien")
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(Triple("Comète", TColors.Jade, 1f), Triple("Marée", TColors.JadeLight, 1f), Triple("Aube", TColors.Gold, 1f), Triple("Fresque 2", TColors.Steel, 0.4f)).forEach { (n, c, o) ->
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
        Text("DEMANDES DE PARTAGE", style = TType.Caps, modifier = Modifier.padding(top = 14.dp))
        Text("Demandes", style = TType.Display)
        Text("Rien ne circule sans ton accord, et rien ne sort de Tessera.", style = TType.Body)
        Spacer(Modifier.height(12.dp))
        val remote = container.transport.isRemote
        if (!remote) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Reçues · ${requests.size}", TColors.Jade)
                Pill("Envoyées · 2", TColors.Text2)
            }
        }
        Spacer(Modifier.height(14.dp))
        if (incoming.isNotEmpty()) {
            SectionTitle("Demandes de contact")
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
                        Text("veut transférer ${r.what}", style = TType.Small)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Vers", style = TType.Small); Spacer(Modifier.width(8.dp))
                    Avatar(r.to, TColors.Steel, size = 26.dp); Spacer(Modifier.width(6.dp))
                    Text(r.to, style = TType.Label)
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Pill("${r.to} uniquement", TColors.Text2); Pill("1 seule fois", TColors.Text2)
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Pill("valable 10 min", TColors.Gold); Pill("dans Tessera uniquement", TColors.Jade)
                }
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    JadeButton("Autoriser", Modifier.weight(1f)) {
                        container.vault.answerRequest(r.id, true)
                        done = "Autorisation signée envoyée. ${r.from} peut transférer à ${r.to}, une fois."
                    }
                    GhostButton("Refuser", Modifier.weight(1f)) {
                        container.vault.answerRequest(r.id, false)
                        done = "Refus envoyé. La photo reste entre vous."
                    }
                }
            }
        }
        done?.let { Spacer(Modifier.height(10.dp)); GlassCard(Modifier.fillMaxWidth()) { Text(it, style = TType.Body.copy(color = TColors.JadeLight)) } }
        if (!remote) SectionTitle("Journal des autorisations")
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
        Text("Ton bouclier", style = TType.Display)
        Spacer(Modifier.height(14.dp))
        GlassCard(Modifier.fillMaxWidth()) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Rosette(Modifier.size(190.dp), alpha = 0.2f, rings = 4)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("92", style = TType.Display.copy(fontSize = 64.sp, color = TColors.Gold))
                    Text("sur 100", style = TType.Small)
                }
            }
            Text("Ton coffre est solide.", style = TType.Heading)
            Text("2 gestes pour atteindre 100.", style = TType.Body)
        }
        SectionTitle("À faire")
        TodoRow("Vérifier l'empreinte de Sami en face à face", "+5")
        TodoRow("Activer la sauvegarde chiffrée", "+3")
        SectionTitle("Actif")
        listOf(
            "Biométrie forte + code" to "Exigés à chaque ouverture",
            "Clé neuve à chaque message" to "Double Ratchet (protocole Signal, PQXDH + Kyber)",
            "Anti-capture" to "Captures et enregistrement bloqués",
            "Clé matérielle" to if (KeystoreVault.isStrongBoxBacked) "Puce StrongBox" else "Android Keystore (TEE)",
            "Appareils signés" to if (container.devices.isLinked) "Appareil lié n° ${container.deviceStore.deviceId()}" else "Ce téléphone (principal)",
        ).forEach { (t, d) ->
            Row(Modifier.padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(28.dp).clip(CircleShape).background(TColors.Jade.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) { TIcon(TIcons.Check, tint = TColors.Jade, size = 16.dp) }
                Spacer(Modifier.width(12.dp))
                Column { Text(t, style = TType.Label); Text(d, style = TType.Small) }
            }
        }
        DevicesCard(container, onLink = onLinkDevice)
        SectionTitle("Vérifications")
        GlassCard(Modifier.fillMaxWidth()) {
            Text("Mon empreinte de sécurité", style = TType.Label)
            Text(fingerprint ?: "À comparer en face à face avec tes contacts.", style = TType.Body.copy(color = if (fingerprint != null) TColors.Jade else TColors.Text2))
            Spacer(Modifier.height(10.dp))
            GhostButton("Afficher mon empreinte", Modifier.fillMaxWidth()) {
                scope.launch {
                    fingerprint = withContext(Dispatchers.Default) {
                        runCatching { container.crypto.ensureIdentity(); container.crypto.fingerprint() }.getOrElse { "Indisponible" }
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        GlassCard(Modifier.fillMaxWidth()) {
            Text("Auto-test du chiffrement", style = TType.Label)
            Text("Session PQXDH, Double Ratchet, AES-256-GCM, Shamir 3/5 et signatures, entièrement sur ce téléphone.", style = TType.Small)
            report?.let { r ->
                Spacer(Modifier.height(8.dp))
                r.lines.forEach { Text("• $it", style = TType.Small.copy(color = if (r.ok) TColors.JadeLight else TColors.Danger)) }
            }
            Spacer(Modifier.height(10.dp))
            JadeButton(if (running) "Test en cours…" else "Lancer l'auto-test", Modifier.fillMaxWidth(), enabled = !running) {
                running = true
                scope.launch {
                    report = withContext(Dispatchers.Default) { ProtocolSelfTest.run() }
                    running = false
                }
            }
        }
        SectionTitle("Outils")
        GhostButton("Dictionnaire d'écriture abrégée", Modifier.fillMaxWidth(), onClick = onLexicon)
        Spacer(Modifier.height(8.dp))
        GhostButton("Emojis Tessera", Modifier.fillMaxWidth(), onClick = onEmoji)
        Spacer(Modifier.height(8.dp))
        GhostButton("Réglages", Modifier.fillMaxWidth(), onClick = onSettings)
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
