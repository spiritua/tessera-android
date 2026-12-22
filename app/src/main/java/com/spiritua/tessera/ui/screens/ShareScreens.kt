package com.spiritua.tessera.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spiritua.tessera.circles.Circle
import com.spiritua.tessera.circles.ShareAsk
import com.spiritua.tessera.data.Contact
import com.spiritua.tessera.di.AppContainer
import com.spiritua.tessera.security.BiometricGate
import com.spiritua.tessera.ui.components.Avatar
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.GhostButton
import com.spiritua.tessera.ui.components.GlassCard
import com.spiritua.tessera.ui.components.JadeButton
import com.spiritua.tessera.ui.components.Pill
import com.spiritua.tessera.ui.components.SectionTitle
import com.spiritua.tessera.ui.components.TIcon
import com.spiritua.tessera.ui.components.TIcons
import com.spiritua.tessera.ui.components.TopBar
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Biométrie (si activée et disponible) avant une action sensible : donner une part, jouer un défi… */
fun withUnlock(container: AppContainer, activity: FragmentActivity?, onOk: () -> Unit, onCancel: () -> Unit = {}) {
    val a = activity
    if (a != null && container.account.state.value.biometricEnabled && BiometricGate.isAvailable(a)) {
        BiometricGate.prompt(a) { ok -> if (ok) onOk() else onCancel() }
    } else {
        onOk()
    }
}

private fun minutesLeft(until: Long, now: Long): String {
    val s = ((until - now) / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

// ============================================================ Accueil (mode serveur)

@Composable
fun CirclesHomeCards(container: AppContainer, onCircle: () -> Unit, onRequests: () -> Unit) {
    val engine = container.circles
    val circles by engine.store.circles.collectAsStateWithLifecycle()
    val challenges by engine.store.challenges.collectAsStateWithLifecycle()
    val incoming by engine.store.incoming.collectAsStateWithLifecycle()
    val opens by engine.store.opens.collectAsStateWithLifecycle()
    val active = circles.filter { it.status == Circle.ACTIVE }
    val invited = circles.count { it.status == Circle.INVITED }
    GlassCard(Modifier.fillMaxWidth(), onClick = onCircle) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TIcon(TIcons.Users, tint = TColors.Lilac)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(if (active.isEmpty()) "Cercles" else "Cercles · ${active.size}", style = TType.Label)
                Text(
                    when {
                        invited > 0 -> "$invited invitation${if (invited > 1) "s" else ""} en attente"
                        active.isEmpty() -> "Groupes de 3 à 8, coffre à plusieurs clés"
                        else -> active.take(3).joinToString(" · ") { it.name }
                    },
                    style = TType.Small,
                )
            }
            TIcon(TIcons.Chevron, tint = TColors.Muted, size = 18.dp)
        }
    }
    val toPlay = challenges.count { !it.fromMe && it.solvedMs == null }
    val me = container.account.state.value.uid
    val pending = incoming.count { it.state == ShareAsk.PENDING } + invited +
        opens.count { it.by != me && !it.given && !it.refused && it.expiresAt > System.currentTimeMillis() }
    if (toPlay > 0 || pending > 0) {
        Spacer(Modifier.height(10.dp))
        GlassCard(Modifier.fillMaxWidth(), onClick = onRequests) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TIcon(TIcons.Requests, tint = TColors.Gold)
                Spacer(Modifier.width(12.dp))
                Text(
                    listOfNotNull(
                        if (toPlay > 0) "$toPlay défi${if (toPlay > 1) "s" else ""} à relever (dans la conversation)" else null,
                        if (pending > 0) "$pending demande${if (pending > 1) "s" else ""} à traiter" else null,
                    ).joinToString(" · "),
                    style = TType.Label, modifier = Modifier.weight(1f),
                )
                Text("Voir", style = TType.Label.copy(color = TColors.Jade))
            }
        }
    }
}

// ============================================================ Demandes (mode serveur)

@Composable
fun CirclesRequestsSection(container: AppContainer) {
    val engine = container.circles
    val activity = LocalContext.current as? FragmentActivity
    val circles by engine.store.circles.collectAsStateWithLifecycle()
    val incoming by engine.store.incoming.collectAsStateWithLifecycle()
    val asks by engine.store.asks.collectAsStateWithLifecycle()
    val opens by engine.store.opens.collectAsStateWithLifecycle()
    val vaults by engine.store.vaults.collectAsStateWithLifecycle()
    val logs by engine.store.logs.collectAsStateWithLifecycle()
    val me = container.account.state.value.uid
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }

    fun act(block: suspend () -> Result<*>, ok: String) {
        if (busy) return
        busy = true
        scope.launch {
            val r = block()
            status = if (r.isSuccess) ok else (r.exceptionOrNull()?.message ?: "Action impossible.")
            busy = false
        }
    }
    fun name(uid: String) = container.vault.contact(uid)?.handle?.let { "@$it" } ?: "un membre"

    val pendingIn = incoming.filter { it.state == ShareAsk.PENDING }
    val invites = circles.filter { it.status == Circle.INVITED }
    val asksOpen = opens.filter { it.by != me && !it.given && !it.refused && now < it.expiresAt }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Pill("Reçues · ${pendingIn.size + invites.size + asksOpen.size}", TColors.Jade)
        Pill("Envoyées · ${asks.size}", TColors.Text2)
    }
    Spacer(Modifier.height(12.dp))

    if (invites.isNotEmpty()) {
        SectionTitle("Invitations aux Cercles")
        invites.forEach { c ->
            GlassCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TIcon(TIcons.Users, tint = TColors.Lilac)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("« ${c.name} »", style = TType.Heading)
                        Text("Invité par ${name(c.invitedBy)} · ${c.members.size + c.invited.size} personnes", style = TType.Small)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("Composition : " + (c.members + c.invited).joinToString(", ") { if (it == me) "toi" else c.handleOf(it) }, style = TType.Small)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    JadeButton("Rejoindre", Modifier.weight(1f), enabled = !busy) { act({ engine.accept(c.id) }, "Tu as rejoint « ${c.name} ».") }
                    GhostButton("Décliner", Modifier.weight(1f)) { act({ engine.decline(c.id) }, "Invitation déclinée.") }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }

    if (asksOpen.isNotEmpty()) {
        SectionTitle("Ouvertures de coffre")
        asksOpen.forEach { o ->
            val v = vaults.firstOrNull { it.id == o.vaultId } ?: return@forEach
            val c = circles.firstOrNull { it.id == v.circleId }
            GlassCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TIcon(TIcons.Key, tint = TColors.Gold)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("${c?.handleOf(o.by) ?: name(o.by)} veut ouvrir « ${v.title} »", style = TType.Heading)
                        Text("Il faut ${v.k} clés sur ${v.members.size} · reste ${minutesLeft(o.expiresAt, now)}", style = TType.Small)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    JadeButton("Donner ma clé", Modifier.weight(1f), enabled = !busy) {
                        withUnlock(container, activity, onOk = { act({ engine.givePart(o.openId) }, "Ta part a été scellée pour ${c?.handleOf(o.by) ?: "le demandeur"}, et pour lui seul.") })
                    }
                    GhostButton("Ignorer", Modifier.weight(1f)) { engine.refusePart(o.openId) }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }

    if (pendingIn.isNotEmpty()) {
        SectionTitle("Demandes de partage")
        pendingIn.forEach { r ->
            GlassCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(name(r.requester), TColors.JadeLight, size = 40.dp)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(name(r.requester), style = TType.Heading)
                        Text("veut transférer un de tes messages", style = TType.Small)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Vers", style = TType.Small); Spacer(Modifier.width(8.dp))
                    Avatar(r.recipientHandle, TColors.Steel, size = 26.dp); Spacer(Modifier.width(6.dp))
                    Text("@${r.recipientHandle}", style = TType.Label)
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Pill("@${r.recipientHandle} uniquement", TColors.Text2); Pill("1 seule fois", TColors.Text2)
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Pill("valable 10 min", TColors.Gold); Pill("dans Tessera uniquement", TColors.Jade)
                }
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    JadeButton("Autoriser", Modifier.weight(1f), enabled = !busy) {
                        withUnlock(container, activity, onOk = { act({ engine.shares.allow(r.id) }, "Autorisation signée envoyée : ${name(r.requester)} peut transférer à @${r.recipientHandle}, une fois.") })
                    }
                    GhostButton("Refuser", Modifier.weight(1f)) { act({ engine.shares.refuse(r.id) }, "Refus envoyé. Le message reste entre vous.") }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }

    if (asks.isNotEmpty()) {
        SectionTitle("Mes demandes de partage")
        asks.sortedByDescending { it.createdAt }.forEach { a ->
            GlassCard(Modifier.fillMaxWidth()) {
                Text("Message de ${name(a.author)} → ${name(a.recipient)}", style = TType.Label)
                val (label, color) = when (a.state) {
                    ShareAsk.PENDING -> "En attente de l'accord de ${name(a.author)}" to TColors.Text2
                    ShareAsk.GRANTED -> if (now < a.expiresAt) "Autorisé · reste ${minutesLeft(a.expiresAt, now)}" to TColors.JadeLight else "Autorisation expirée" to TColors.Muted
                    ShareAsk.REFUSED -> "Refusé par l'auteur" to TColors.Muted
                    ShareAsk.USED -> "Transféré · autorisation consommée" to TColors.Jade
                    else -> "Échec (autorisation invalide, expirée ou déjà utilisée)" to TColors.Gold
                }
                Text(label, style = TType.Small.copy(color = color))
                if (a.state == ShareAsk.GRANTED && now < a.expiresAt) {
                    Spacer(Modifier.height(10.dp))
                    JadeButton("Transférer maintenant", Modifier.fillMaxWidth(), enabled = !busy) {
                        act({ engine.shares.forward(a.id) }, "Transféré. L'autorisation ne pourra plus servir.")
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }

    status?.let {
        Spacer(Modifier.height(8.dp))
        GlassCard(Modifier.fillMaxWidth()) { Text(it, style = TType.Body.copy(color = TColors.JadeLight)) }
    }

    SectionTitle("Journal des autorisations")
    if (logs.isEmpty()) Text("Rien pour l'instant. Le journal s'efface après 24 h.", style = TType.Small)
    logs.take(40).forEach { l ->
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

// ============================================================ Demander à partager un message reçu

@Composable
fun ShareAskScreen(container: AppContainer, messageId: String, onBack: () -> Unit, onDone: () -> Unit) {
    val m = remember(messageId) { container.vault.message(messageId) }
    val contacts by container.vault.contacts.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var chosen by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    Backdrop {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            val author = m?.let { container.vault.contact(it.linkId)?.handle }?.let { "@$it" } ?: "l'auteur"
            TopBar("Partager", "Avec l'accord signé de $author", onBack = onBack)
            Column(Modifier.padding(20.dp)) {
                if (m == null || m.fromMe || m.serverId == null || m.media == null) {
                    Text("Ce message ne peut pas être partagé (le tien, effacé ou retiré).", style = TType.Body)
                    return@Column
                }
                Text("Choisis UN destinataire. $author recevra ta demande et décidera. S'il accepte : une seule fois, vers cette personne seulement, dans les 10 minutes, et rien ne sort de Tessera.", style = TType.Body)
                Spacer(Modifier.height(14.dp))
                val options = contacts.filter { it.status == Contact.ACTIVE && !it.blocked && it.uid != m.linkId }
                if (options.isEmpty()) Text("Aucun autre lien actif.", style = TType.Small)
                options.forEach { c ->
                    GlassCard(Modifier.fillMaxWidth(), selected = chosen == c.uid, onClick = { chosen = c.uid }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Avatar(c.handle, TColors.Steel, size = 34.dp)
                            Spacer(Modifier.width(12.dp))
                            Text("@${c.handle}", style = TType.Label, modifier = Modifier.weight(1f))
                            if (chosen == c.uid) TIcon(TIcons.Check, tint = TColors.Jade)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                Spacer(Modifier.height(10.dp))
                JadeButton("Demander l'accord de $author", Modifier.fillMaxWidth(), enabled = chosen != null && !busy) {
                    val to = chosen ?: return@JadeButton
                    busy = true
                    scope.launch {
                        val r = container.circles.shares.ask(m.id, to)
                        busy = false
                        if (r.isSuccess) onDone() else status = r.exceptionOrNull()?.message ?: "Demande impossible."
                    }
                }
                status?.let { Spacer(Modifier.height(10.dp)); Text(it, style = TType.Small.copy(color = TColors.Gold)) }
            }
        }
    }
}
