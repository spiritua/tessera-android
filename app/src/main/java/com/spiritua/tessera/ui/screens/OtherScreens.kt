package com.spiritua.tessera.ui.screens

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
import com.spiritua.tessera.calls.CallEngine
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
    val members = listOf("Toi" to TColors.Jade, "Léa" to TColors.Gold, "Marc" to TColors.JadeLight, "Sami" to TColors.Steel, "Inès" to TColors.Lilac)
    Backdrop {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            TopBar("Les 5", "Cercle · 5 membres acceptés par tous", onBack = onBack)
            Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy((-10).dp)) {
                members.forEach { (n, c) -> Avatar(n, c, size = 44.dp) }
            }
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassCard(Modifier.fillMaxWidth()) {
                    Text("Léa", style = TType.Label)
                    Text("Qa7 mK2r zP9 tVx4 L0w Hn3", style = TType.Body.copy(fontFamily = FontFamily.Monospace, color = TColors.JadeLight))
                    Text("Texte scellé · lu par 3 sur 5", style = TType.Small)
                }
                GlassCard(Modifier.fillMaxWidth()) {
                    Text("Marc", style = TType.Label)
                    Text("Défi puzzle collectif · chacun a 6 pièces", style = TType.Body)
                    Text("2 membres ont commencé", style = TType.Small)
                }
                GlassCard(Modifier.fillMaxWidth(), onClick = onVault) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TIcon(TIcons.Key, tint = TColors.Gold)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Coffre de Sami", style = TType.Heading)
                            Text("Il faut 3 clés sur 5 pour l'ouvrir", style = TType.Small)
                            Text("2 clés données · donne la tienne", style = TType.Small.copy(color = TColors.Gold))
                        }
                        TIcon(TIcons.Chevron, tint = TColors.Muted, size = 18.dp)
                    }
                }
                GlassCard(Modifier.fillMaxWidth()) {
                    Text("Fresque du Cercle · 64 pièces", style = TType.Label)
                    Spacer(Modifier.height(8.dp))
                    MosaicMini(Modifier.fillMaxWidth().height(70.dp), placed = 29)
                }
                Spacer(Modifier.height(6.dp))
                JadeButton("Message au Cercle", Modifier.fillMaxWidth()) {}
            }
        }
    }
}

// ============================================================ Coffre à plusieurs clés (Shamir 3 sur 5)

@Composable
fun MultiKeyScreen(onBack: () -> Unit) {
    val names = listOf("Toi", "Léa", "Marc", "Sami", "Inès")
    val colors = listOf(TColors.Jade, TColors.Gold, TColors.JadeLight, TColors.Steel, TColors.Lilac)
    // Vrai partage de Shamir : la clé du coffre (AES-256) est découpée en 5 parts, seuil 3.
    val secret = remember { MediaCipher.newKey() }
    val shares = remember { Shamir.split(secret, 5, 3) }
    val present = remember { mutableStateListOf(true, true, false, false, false) }
    var result by remember { mutableStateOf<String?>(null) }
    val count = present.count { it }
    Backdrop {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            TopBar("Coffre de Sami", "Coffre à plusieurs clés", onBack = onBack)
            Box(Modifier.fillMaxWidth().height(300.dp), contentAlignment = Alignment.Center) {
                Rosette(Modifier.size(260.dp), alpha = 0.16f, rings = 4)
                Canvas(Modifier.size(224.dp)) {
                    drawCircle(TColors.Line, style = Stroke(1.5f))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("$count / 3", style = TType.Display.copy(color = if (count >= 3) TColors.Jade else TColors.Gold))
                    Text("clés", style = TType.Small)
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
                Text(if (count >= 3) "${names.filterIndexed { i, _ -> present[i] }.joinToString(", ")} : le coffre peut s'ouvrir." else "Touche les membres présents. Il manque ${3 - count} clé(s).", style = TType.Body.copy(color = TColors.Text))
                Spacer(Modifier.height(12.dp))
                GlassCard(Modifier.fillMaxWidth()) {
                    Text("Comment ça marche", style = TType.Label)
                    Text("La clé du coffre a été découpée en 5 morceaux, un par membre. Avec 3 morceaux, elle se reconstitue. Avec 2, elle reste fausse. Le serveur n'en a aucun.", style = TType.Body)
                }
                result?.let { Spacer(Modifier.height(10.dp)); Text(it, style = TType.Small.copy(color = if (it.startsWith("Ouvert")) TColors.JadeLight else TColors.Gold)) }
                Spacer(Modifier.height(16.dp))
                JadeButton("Ouvrir ensemble", Modifier.fillMaxWidth(), enabled = count >= 2) {
                    val chosen = shares.filterIndexed { i, _ -> present[i] }
                    val rebuilt = Shamir.combine(chosen)
                    result = if (rebuilt.contentEquals(secret)) "Ouvert : clé reconstituée avec $count parts."
                             else "Clé fausse avec $count parts : le coffre reste fermé."
                }
                Spacer(Modifier.height(8.dp))
                Text("Les 3 doivent rester connectés pendant l'ouverture.", style = TType.Small)
            }
        }
    }
}

// ============================================================ Appel

@Composable
fun CallScreen(container: AppContainer, name: String, video: Boolean, onBack: () -> Unit) {
    val state by container.calls.state.collectAsState()
    var elapsed by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        container.calls.startCall("", name, video)
        while (true) { delay(1000); elapsed++ }
    }
    Backdrop {
        Column(Modifier.fillMaxSize().navigationBarsPadding()) {
            TopBar(if (video) "Appel vidéo chiffré" else "Appel chiffré", null, onBack = { container.calls.hangUp(); onBack() })
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Rosette(Modifier.size(300.dp), alpha = 0.14f, rings = 4)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Avatar(name, TColors.Jade, size = 110.dp, ring = true)
                    Spacer(Modifier.height(16.dp))
                    Text(name, style = TType.Display)
                    Text("%02d:%02d".format(elapsed / 60, elapsed % 60), style = TType.Label.copy(color = TColors.Text2))
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill("Chiffré de bout en bout", TColors.Jade); Pill("Enregistrement bloqué", TColors.Gold)
                    }
                    if (state.phase == CallEngine.Phase.UNAVAILABLE) {
                        Spacer(Modifier.height(14.dp))
                        Text("Appels WebRTC : à venir (interface prête, moteur non branché).", style = TType.Small)
                    }
                }
            }
            Text(
                "Captures, enregistrement d'écran et capture du son par d'autres applis sont bloqués pendant tout l'appel.",
                style = TType.Small, modifier = Modifier.padding(horizontal = 24.dp),
            )
            Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                IconBubble(if (state.muted) TIcons.BellOff else TIcons.Mic) { container.calls.toggleMute() }
                IconBubble(TIcons.Video, tint = if (video) TColors.Jade else TColors.Text2) {}
                Box(
                    Modifier.size(60.dp).clip(CircleShape).background(TColors.Danger).clickable { container.calls.hangUp(); onBack() },
                    contentAlignment = Alignment.Center,
                ) { TIcon(TIcons.Phone, tint = Color.White) }
            }
        }
    }
}

// ============================================================ Options du contact (bloquer, signaler)

@Composable
fun ContactScreen(container: AppContainer, linkId: String, onBack: () -> Unit, onCall: (Boolean) -> Unit, onScanVerify: () -> Unit = {}) {
    val remote = container.transport.isRemote
    val links by container.vault.links.collectAsStateWithLifecycle()
    val contacts by container.vault.contacts.collectAsStateWithLifecycle()
    val contact = contacts.firstOrNull { it.uid == linkId }
    val link = links.firstOrNull { it.id == linkId }
    val name = link?.name?.let { if (remote) "@$it" else it } ?: contact?.handle?.let { "@$it" } ?: "Contact"
    var reportOpen by remember { mutableStateOf(false) }
    var reason by remember { mutableStateOf(Schema.REPORT_REASONS.first()) }
    var info by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val reasonLabels = mapOf(
        "spam" to "Spam", "harcelement" to "Harcèlement", "contenu_illegal" to "Contenu illégal",
        "usurpation" to "Usurpation d'identité", "mineur" to "Mise en danger d'un mineur", "autre" to "Autre",
    )
    Backdrop {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            TopBar("Options du contact", null, onBack = onBack)
            Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Avatar(name, Color(link?.color ?: 0xFF2ED3A0), size = 80.dp, ring = true)
                Spacer(Modifier.height(10.dp))
                Text(name, style = TType.Title)
                Text(
                    when {
                        contact?.keyChanged == true -> "Clé de sécurité changée"
                        link?.verified == true -> "Empreinte vérifiée"
                        else -> "Empreinte à vérifier"
                    },
                    style = TType.Small.copy(color = if (contact?.keyChanged == true) TColors.Gold else TColors.Jade),
                )
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GhostButton("Appel", Modifier.weight(1f)) { onCall(false) }
                    GhostButton("Vidéo", Modifier.weight(1f)) { onCall(true) }
                    GhostButton(if (link?.muted == true) "En sourdine" else "Sourdine", Modifier.weight(1f)) { container.vault.setMuted(linkId, link?.muted != true) }
                }
            }
            Column(Modifier.padding(horizontal = 20.dp)) {
                if (remote && contact != null) {
                    if (contact.keyChanged) {
                        KeyChangedBanner(container, linkId, onVerify = onScanVerify)
                        Spacer(Modifier.height(8.dp))
                    }
                    SectionTitle("Numéro de sécurité")
                    GlassCard(Modifier.fillMaxWidth(), selected = contact.verified) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TIcon(if (contact.verified) TIcons.Check else TIcons.Shield, tint = if (contact.verified) TColors.Gold else TColors.Text2, size = 18.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(if (contact.verified) "Vérifié en face à face" else "Non vérifié", style = TType.Label.copy(color = if (contact.verified) TColors.Gold else TColors.Text))
                        }
                        Spacer(Modifier.height(10.dp))
                        val number = remember(contact.ik) { container.messenger.safetyNumber(linkId) }
                        if (number != null) SafetyNumber(number) else Text("Indisponible.", style = TType.Small)
                        Spacer(Modifier.height(10.dp))
                        Text("Comparez ces 60 chiffres de vive voix (identiques sur vos deux téléphones), ou scannez son QR Tessera.", style = TType.Small)
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            GhostButton("Scanner son QR", Modifier.weight(1f), onClick = onScanVerify)
                            if (!contact.verified && !contact.keyChanged) {
                                GhostButton("Les chiffres correspondent", Modifier.weight(1f), color = TColors.Gold) {
                                    container.messenger.markVerified(linkId)
                                }
                            }
                        }
                    }
                } else if (!remote) {
                    SectionTitle("Dans cette conversation")
                    GlassCard(Modifier.fillMaxWidth()) {
                        SettingRow("Statut « lu »", "Le sien, tel qu'il le partage", "Masqué")
                        SettingRow("Fichiers échangés", "Mêmes règles : lecture limitée", "2 · effacés dans 23 h")
                        SettingRow("Note de verrouillage de $name", "Entendue sur ses vocaux scellés", "10 s")
                    }
                }
                SectionTitle("Sécurité")
                DangerButton("Bloquer $name", Modifier.fillMaxWidth()) {
                    if (remote) {
                        // Bloquer = nouvelle clé d'accès de boîte, remise aux AUTRES contacts : il ne peut plus rien déposer.
                        scope.launch {
                            info = container.messenger.block(linkId).fold(
                                { n -> "$name est bloqué. Ta boîte a une nouvelle clé d'accès, remise à $n autre${if (n > 1) "s" else ""} contact${if (n > 1) "s" else ""}." },
                                { "$name est bloqué, mais le changement de clé a échoué : réessaie avec du réseau." },
                            )
                        }
                    } else {
                        container.vault.block(linkId)
                        scope.launch { AccountSetup.rotateAccessKey(container) }
                        info = "$name est bloqué. Ta boîte a une nouvelle clé d'accès."
                    }
                }
                Spacer(Modifier.height(8.dp))
                DangerButton("Signaler $name", Modifier.fillMaxWidth()) { reportOpen = !reportOpen }
                if (reportOpen) {
                    Spacer(Modifier.height(12.dp))
                    GlassCard(Modifier.fillMaxWidth()) {
                        Text("Signaler, en gardant ton contrôle", style = TType.Heading)
                        Text("Personne chez Tessera ne peut lire vos messages. C'est toi qui choisis les messages à transmettre comme preuve : ils sont envoyés déchiffrés à l'équipe de modération, avec ta permission, et le contact est bloqué.", style = TType.Body)
                        Spacer(Modifier.height(10.dp))
                        Schema.REPORT_REASONS.forEach { r ->
                            CheckRow(reason == r, { reason = r }, reasonLabels[r] ?: r)
                        }
                        Spacer(Modifier.height(10.dp))
                        DangerButton("Envoyer le signalement", Modifier.fillMaxWidth()) {
                            scope.launch {
                                val res = container.transport.report(linkId, reason, null)
                                if (remote) container.messenger.block(linkId) else container.vault.block(linkId)
                                info = if (res.isSuccess) "Signalement envoyé. $name est bloqué." else "Signalement impossible pour le moment."
                                reportOpen = false
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text("Choix des messages à joindre comme preuve : à venir.", style = TType.Small)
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
    Backdrop {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            TopBar("Réglages", if (account.handle.isNotBlank()) "@${account.handle} · ${container.transport.label}" else container.transport.label, onBack = onBack)
            Column(Modifier.padding(horizontal = 20.dp)) {
                SectionTitle("Notifications")
                GlassCard(Modifier.fillMaxWidth()) {
                    SettingRow("Aperçu des messages", "« Nouveau message scellé », rien de plus", "Jamais", TColors.Gold)
                    SettingRow("Sourdine", "Par lien ou par Cercle", "${container.vault.links.value.count { it.muted }} en sourdine")
                    SettingRow("Vérification de la boîte", "Appli fermée : toutes les 15 min (pas de push sur le forfait gratuit)", "Active")
                }
                SectionTitle("Confidentialité")
                GlassCard(Modifier.fillMaxWidth()) {
                    SettingRow(
                        "Statut « lu »",
                        "Montrer quand j'ai lu. Masqué : personne ne peut te retirer un message, et tu ne peux pas retirer les tiens.",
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
                    SettingRow("Ma note de verrouillage", "Entendue sur mes vocaux scellés, 10 s", "Bruit brouillé")
                    SettingRow("Révélation sous le doigt", "Images, textes : l'image n'apparaît que sous ton doigt", trailing = {
                        TSwitch(account.peekReveal, { v -> container.account.update { it.copy(peekReveal = v) } })
                    })
                    SettingRow("Mode d'écriture abrégé", "bnjr + espace = bonjour", trailing = {
                        TSwitch(account.shorthandEnabled, { v -> container.account.update { it.copy(shorthandEnabled = v) } })
                    })
                    SettingRow("Dictionnaire des raccourcis", "Consultable seulement · 20 094 raccourcis", "Ouvrir", TColors.Jade, onClick = onLexicon)
                    SettingRow("Biométrie", "Empreinte ou visage, en plus du code", trailing = {
                        TSwitch(account.biometricEnabled, { v -> container.account.update { it.copy(biometricEnabled = v) } })
                    })
                }
                SectionTitle("Anti-capture · toujours actif")
                GlassCard(Modifier.fillMaxWidth()) {
                    SettingRow("Captures et enregistrement d'écran", "Bloqués dans toute l'appli", "Bloqué", TColors.Gold)
                    SettingRow("Capture du son", "Vocaux et appels protégés des autres applis", "Bloqué", TColors.Gold)
                }
                SectionTitle("Appareils et fichiers")
                GlassCard(Modifier.fillMaxWidth()) {
                    SettingRow("Appareils liés", "Ajout par QR code : à venir", "1")
                    SettingRow("Fichiers (PDF, documents)", "Mêmes règles : lecture limitée, 24 h", "Activés", TColors.JadeLight)
                }
                SectionTitle("Compte")
                GlassCard(Modifier.fillMaxWidth()) {
                    SettingRow("Informations légales", "Conditions, confidentialité, suppression du compte", "Ouvrir", TColors.Jade, onClick = onLegal)
                    SettingRow("Supprimer mon compte", "Serveur et téléphone · double confirmation et code", "Supprimer", TColors.Danger, onClick = onDeleteAccount)
                }
                Spacer(Modifier.height(12.dp))
                if (!confirmWipe) {
                    DangerButton("Se déconnecter et tout effacer de ce téléphone", Modifier.fillMaxWidth()) { confirmWipe = true }
                } else {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Text("Tout effacer ?", style = TType.Heading)
                        Text("Clés, code, messages : tout sera détruit sur ce téléphone. Action définitive.", style = TType.Body)
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            GhostButton("Annuler", Modifier.weight(1f)) { confirmWipe = false }
                            DangerButton("Effacer", Modifier.weight(1f)) {
                                scope.launch {
                                    container.transport.signOut()
                                    container.crypto.wipe()
                                    container.mailboxKeys.wipe()
                                    container.vault.wipe()
                                    container.account.signOutAndWipe()
                                }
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
            TopBar("Écriture abrégée", engine?.let { "${it.size} raccourcis · consultation seulement" } ?: "Chargement…", onBack = onBack)
            Box(Modifier.padding(horizontal = 20.dp)) { TField(query, { query = it }, "Chercher un raccourci ou un mot", leading = TIcons.Search) }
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

// ============================================================ Emojis Tessera

@Composable
fun EmojiScreen(onBack: () -> Unit) {
    val all = remember { EmojiCatalog.all }
    Backdrop {
        Column(Modifier.fillMaxSize().navigationBarsPadding()) {
            TopBar("Emojis Tessera", "${all.size} emojis animés · jamais brouillés", onBack = onBack)
            LazyVerticalGrid(GridCells.Adaptive(56.dp), Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
                items(all, key = { it.id }) { e ->
                    Box(Modifier.padding(4.dp).size(52.dp), contentAlignment = Alignment.Center) { EmojiGlyph(e, 46.dp) }
                }
            }
        }
    }
}
