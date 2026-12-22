package com.spiritua.tessera.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spiritua.tessera.circles.Circle
import com.spiritua.tessera.circles.CircleMessage
import com.spiritua.tessera.circles.CircleRules
import com.spiritua.tessera.circles.VaultPlain
import com.spiritua.tessera.data.Contact
import com.spiritua.tessera.di.AppContainer
import com.spiritua.tessera.ui.components.Avatar
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.DangerButton
import com.spiritua.tessera.ui.components.GhostButton
import com.spiritua.tessera.ui.components.GlassCard
import com.spiritua.tessera.ui.components.JadeButton
import com.spiritua.tessera.ui.components.Pill
import com.spiritua.tessera.ui.components.SectionTitle
import com.spiritua.tessera.ui.components.TField
import com.spiritua.tessera.ui.components.TIcon
import com.spiritua.tessera.ui.components.TIcons
import com.spiritua.tessera.ui.components.TopBar
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val CIRCLE_PALETTE = listOf(TColors.Jade, TColors.Gold, TColors.JadeLight, TColors.Steel, TColors.Lilac)
private fun colorOf(uid: String) = CIRCLE_PALETTE[(uid.hashCode() and 0x7fffffff) % CIRCLE_PALETTE.size]
private fun circleTime(t: Long) = SimpleDateFormat("HH:mm", Locale.FRANCE).format(Date(t))

// ============================================================ Liste

@Composable
fun CirclesListScreen(container: AppContainer, onBack: () -> Unit, onOpen: (String) -> Unit, onNew: () -> Unit) {
    val circles by container.circles.store.circles.collectAsStateWithLifecycle()
    val active = circles.filter { it.status == Circle.ACTIVE }
    val invited = circles.filter { it.status == Circle.INVITED }
    Backdrop {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            TopBar("Cercles", "Groupes de 3 à 8 · chiffrés de bout en bout", onBack = onBack)
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (active.isEmpty() && invited.isEmpty()) {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Text("Aucun Cercle", style = TType.Heading)
                        Text("Un Cercle réunit 3 à 8 de tes liens. Chaque message est scellé pour chaque membre ; le serveur ne voit qu'une liste de comptes. Un coffre de Cercle ne s'ouvre qu'à plusieurs.", style = TType.Body)
                    }
                }
                if (invited.isNotEmpty()) {
                    Text("${invited.size} invitation${if (invited.size > 1) "s" else ""} en attente : voir l'onglet Demandes.", style = TType.Small.copy(color = TColors.Gold))
                }
                active.forEach { c ->
                    GlassCard(Modifier.fillMaxWidth(), onClick = { onOpen(c.id) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TIcon(TIcons.Users, tint = TColors.Lilac)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(c.name, style = TType.Heading)
                                Text("${c.members.size} membres${if (c.invited.isNotEmpty()) " · ${c.invited.size} invité(s)" else ""}", style = TType.Small)
                            }
                            TIcon(TIcons.Chevron, tint = TColors.Muted, size = 18.dp)
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                JadeButton("Nouveau Cercle", Modifier.fillMaxWidth(), enabled = container.circles.available, onClick = onNew)
            }
        }
    }
}

/** Sélection de liens actifs (cases à cocher). */
@Composable
private fun ContactPicker(contacts: List<Contact>, selected: MutableList<String>, max: Int) {
    if (contacts.isEmpty()) Text("Aucun lien disponible.", style = TType.Small)
    contacts.forEach { c ->
        val on = c.uid in selected
        GlassCard(Modifier.fillMaxWidth(), selected = on, onClick = {
            if (on) selected.remove(c.uid) else if (selected.size < max) selected.add(c.uid)
        }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(c.handle, colorOf(c.uid), size = 34.dp)
                Spacer(Modifier.width(12.dp))
                Text("@${c.handle}", style = TType.Label, modifier = Modifier.weight(1f))
                if (on) TIcon(TIcons.Check, tint = TColors.Jade)
            }
        }
        Spacer(Modifier.height(6.dp))
    }
}

// ============================================================ Création

@Composable
fun CircleNewScreen(container: AppContainer, onBack: () -> Unit, onCreated: (String) -> Unit) {
    val contacts by container.vault.contacts.collectAsStateWithLifecycle()
    val options = contacts.filter { it.status == Contact.ACTIVE && !it.blocked }
    val selected = remember { mutableStateListOf<String>() }
    var name by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val total = selected.size + 1
    Backdrop {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            TopBar("Nouveau Cercle", "3 à 8 personnes, toi compris", onBack = onBack)
            Column(Modifier.padding(20.dp)) {
                TField(name, { name = it.take(40) }, "Nom du Cercle (vu seulement par ses membres)", imeAction = ImeAction.Done)
                Spacer(Modifier.height(14.dp))
                SectionTitle("Inviter ($total / ${CircleRules.MAX})")
                ContactPicker(options, selected, CircleRules.MAX - 1)
                Spacer(Modifier.height(10.dp))
                Text("Chaque invité reçoit une invitation scellée et choisit de rejoindre ou non. Tu seras responsable du Cercle : toi seul invites et exclus.", style = TType.Small)
                Spacer(Modifier.height(12.dp))
                JadeButton(
                    if (busy) "Création…" else "Créer le Cercle",
                    Modifier.fillMaxWidth(),
                    enabled = !busy && name.isNotBlank() && total in CircleRules.MIN..CircleRules.MAX,
                ) {
                    busy = true
                    scope.launch {
                        val r = container.circles.create(name, selected.toList())
                        busy = false
                        r.onSuccess(onCreated).onFailure { status = it.message ?: "Création impossible." }
                    }
                }
                status?.let { Spacer(Modifier.height(8.dp)); Text(it, style = TType.Small.copy(color = TColors.Gold)) }
            }
        }
    }
}

// ============================================================ Cercle : composition, messages, coffres

@Composable
fun CircleRoomScreen(container: AppContainer, circleId: String, onBack: () -> Unit, onVault: (String) -> Unit, onNewVault: () -> Unit) {
    val engine = container.circles
    val circles by engine.store.circles.collectAsStateWithLifecycle()
    val allMessages by engine.store.messages.collectAsStateWithLifecycle()
    val vaults by engine.store.vaults.collectAsStateWithLifecycle()
    val contacts by container.vault.contacts.collectAsStateWithLifecycle()
    val c = circles.firstOrNull { it.id == circleId }
    val me = container.account.state.value.uid
    val scope = rememberCoroutineScope()
    var draft by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var showInvite by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    val inviteSel = remember { mutableStateListOf<String>() }

    fun act(block: suspend () -> Result<*>, ok: String?, after: () -> Unit = {}) {
        if (busy) return
        busy = true
        scope.launch {
            val r = block()
            busy = false
            if (r.isSuccess) { status = ok; after() } else status = r.exceptionOrNull()?.message ?: "Action impossible."
        }
    }

    Backdrop {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            if (c == null) {
                TopBar("Cercle", "Tu n'en fais plus partie", onBack = onBack)
                return@Column
            }
            val owner = c.owner == me
            TopBar(c.name, "${c.members.size} membres · responsable ${if (owner) "toi" else c.handleOf(c.owner)}", onBack = onBack)
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // ---- Composition visible
                GlassCard(Modifier.fillMaxWidth()) {
                    Text("Composition", style = TType.Label)
                    Spacer(Modifier.height(6.dp))
                    c.members.forEach { uid ->
                        val m = c.roster[uid]
                        Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Avatar(m?.handle?.ifBlank { "?" } ?: "?", colorOf(uid), size = 30.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(if (uid == me) "Toi" else c.handleOf(uid), style = TType.Label)
                                Text(
                                    listOfNotNull(
                                        if (uid == c.owner) "responsable" else null,
                                        if (m?.keyChanged == true) "clé de sécurité changée" else null,
                                    ).joinToString(" · ").ifEmpty { "membre" },
                                    style = TType.Small.copy(color = if (m?.keyChanged == true) TColors.Gold else TColors.Muted),
                                )
                            }
                            if (owner && uid != me) {
                                Text("Exclure", style = TType.Small.copy(color = TColors.Danger), modifier = Modifier.clickable {
                                    act({ engine.exclude(c.id, uid) }, "${c.handleOf(uid)} est exclu : le serveur lui refuse désormais lecture et écriture.")
                                })
                            }
                        }
                    }
                    if (c.invited.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text("Invités (pas encore membres) : " + c.invited.joinToString(", ") { c.handleOf(it) }, style = TType.Small)
                    }
                }
                if (owner && c.members.size + c.invited.size < CircleRules.MAX) {
                    if (!showInvite) {
                        GhostButton("Inviter des liens", Modifier.fillMaxWidth()) { showInvite = true }
                    } else {
                        val options = contacts.filter { it.status == Contact.ACTIVE && !it.blocked && it.uid !in c.members && it.uid !in c.invited }
                        ContactPicker(options, inviteSel, CircleRules.MAX - c.members.size - c.invited.size)
                        JadeButton("Envoyer les invitations", Modifier.fillMaxWidth(), enabled = inviteSel.isNotEmpty() && !busy) {
                            act({ engine.invite(c.id, inviteSel.toList()) }, "Invitations scellées envoyées.") { inviteSel.clear(); showInvite = false }
                        }
                    }
                }

                // ---- Coffres
                SectionTitle("Coffres du Cercle")
                val mine = vaults.filter { it.circleId == c.id }
                if (mine.isEmpty()) Text("Aucun coffre. Un coffre ne s'ouvre que si plusieurs membres donnent leur clé.", style = TType.Small)
                mine.forEach { v ->
                    GlassCard(Modifier.fillMaxWidth(), onClick = { onVault(v.id) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TIcon(TIcons.Key, tint = TColors.Gold)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(v.title, style = TType.Heading)
                                Text("${v.k} clés sur ${v.members.size} pour l'ouvrir", style = TType.Small)
                                if (v.members.toSet() != c.members.toSet()) Text("La composition a changé : recrée ce coffre.", style = TType.Small.copy(color = TColors.Gold))
                            }
                            TIcon(TIcons.Chevron, tint = TColors.Muted, size = 18.dp)
                        }
                    }
                }
                if (c.members.size >= 3) GhostButton("Nouveau coffre", Modifier.fillMaxWidth(), onClick = onNewVault)

                // ---- Messages
                SectionTitle("Messages (24 h)")
                val msgs = allMessages.filter { it.circleId == c.id }
                if (msgs.isEmpty()) Text("Aucun message. Chaque message est scellé séparément pour chaque membre.", style = TType.Small)
                msgs.forEach { m -> CircleMessageRow(c, m, me) }
                Spacer(Modifier.height(4.dp))
                TField(draft, { draft = it.take(4000) }, "Message au Cercle", singleLine = false, imeAction = ImeAction.Default)
                JadeButton(if (busy) "Scellement…" else "Sceller pour ${c.members.size - 1} membre${if (c.members.size > 2) "s" else ""}", Modifier.fillMaxWidth(), enabled = draft.isNotBlank() && !busy) {
                    val t = draft
                    act({ engine.sendText(c.id, t) }, null) { draft = "" }
                }
                status?.let { Text(it, style = TType.Small.copy(color = TColors.Gold)) }

                // ---- Départ, dissolution
                Spacer(Modifier.height(10.dp))
                if (!confirmLeave) {
                    GhostButton(if (owner) "Quitter (le Cercle passe à un autre membre)" else "Quitter le Cercle", Modifier.fillMaxWidth(), color = TColors.Text2) { confirmLeave = true }
                } else {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Text("Quitter « ${c.name} » ?", style = TType.Heading)
                        Text("Tu ne pourras plus lire ni écrire ici. Tes messages du Cercle seront effacés de ce téléphone.", style = TType.Body)
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            GhostButton("Annuler", Modifier.weight(1f)) { confirmLeave = false }
                            DangerButton("Quitter", Modifier.weight(1f)) { act({ engine.leave(c.id) }, null, onBack) }
                        }
                        if (owner) {
                            Spacer(Modifier.height(8.dp))
                            DangerButton("Dissoudre le Cercle pour tous", Modifier.fillMaxWidth()) { act({ engine.dissolve(c.id) }, null, onBack) }
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

/** Message de Cercle : scellé ; un toucher l'ouvre 30 s (déchiffré en mémoire), puis il se rebrouille. */
@Composable
private fun CircleMessageRow(c: Circle, m: CircleMessage, me: String) {
    var shown by remember(m.id) { mutableStateOf<String?>(null) }
    var left by remember(m.id) { mutableIntStateOf(0) }
    LaunchedEffect(shown) {
        if (shown != null) {
            left = 30
            while (left > 0) { delay(1000); left-- }
            shown = null
        }
    }
    val scope = rememberCoroutineScope()
    if (m.system) {
        val text = remember(m.id) { runCatching { String(m.media?.open() ?: ByteArray(0), Charsets.UTF_8) }.getOrDefault("") }
        Text(text, style = TType.Small.copy(color = TColors.Muted), modifier = Modifier.padding(vertical = 2.dp))
        return
    }
    GlassCard(Modifier.fillMaxWidth(), onClick = {
        if (shown == null) scope.launch {
            shown = withContext(Dispatchers.Default) { runCatching { String(m.media?.open() ?: ByteArray(0), Charsets.UTF_8) }.getOrNull() }
        } else shown = null
    }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (m.from == me) "Toi" else c.handleOf(m.from), style = TType.Label, modifier = Modifier.weight(1f))
            Text(circleTime(m.sentAt) + if (shown != null) " · $left s" else "", style = TType.Small)
        }
        Spacer(Modifier.height(4.dp))
        val s = shown
        if (s != null) Text(s, style = TType.Body.copy(color = TColors.Text))
        else Text("Texte scellé · touche pour ouvrir 30 s", style = TType.Small.copy(color = TColors.JadeLight))
    }
}

// ============================================================ Coffre : création

@Composable
fun VaultNewScreen(container: AppContainer, circleId: String, onBack: () -> Unit, onCreated: (String) -> Unit) {
    val c = container.circles.store.circle(circleId)
    var title by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    val n = c?.members?.size ?: 0
    var k by remember { mutableIntStateOf(minOf(3, n).coerceAtLeast(2)) }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Backdrop {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            TopBar("Nouveau coffre", c?.name ?: "", onBack = onBack)
            Column(Modifier.padding(20.dp)) {
                if (c == null || n < 3) { Text("Il faut un Cercle d'au moins 3 membres.", style = TType.Body); return@Column }
                TField(title, { title = it.take(60) }, "Titre (ex. Code du portail)")
                Spacer(Modifier.height(10.dp))
                TField(secret, { secret = it.take(3000) }, "Contenu secret", singleLine = false, imeAction = ImeAction.Default)
                Spacer(Modifier.height(14.dp))
                SectionTitle("Clés nécessaires : $k sur $n")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (i in 2..n) {
                        GhostButton("$i", color = if (i == k) TColors.Jade else TColors.Text2) { k = i }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("La clé du coffre est découpée en $n parts (partage de secret de Shamir), une par membre, scellée pour lui seul. Le serveur garde le contenu chiffré mais aucune part. Avec ${k - 1} parts, la clé reste fausse.", style = TType.Small)
                Spacer(Modifier.height(12.dp))
                JadeButton(if (busy) "Découpage et envoi…" else "Créer le coffre", Modifier.fillMaxWidth(), enabled = !busy && title.isNotBlank() && secret.isNotBlank()) {
                    busy = true
                    scope.launch {
                        val r = container.circles.createVault(circleId, title, secret, k)
                        busy = false
                        r.onSuccess { secret = ""; onCreated(it) }.onFailure { status = it.message ?: "Création impossible." }
                    }
                }
                status?.let { Spacer(Modifier.height(8.dp)); Text(it, style = TType.Small.copy(color = TColors.Gold)) }
            }
        }
    }
}

// ============================================================ Coffre : ouverture à plusieurs

@Composable
fun VaultScreen(container: AppContainer, vaultId: String, onBack: () -> Unit) {
    val engine = container.circles
    val vaults by engine.store.vaults.collectAsStateWithLifecycle()
    val opens by engine.store.opens.collectAsStateWithLifecycle()
    val v = vaults.firstOrNull { it.id == vaultId }
    val activity = LocalContext.current as? FragmentActivity
    val me = container.account.state.value.uid
    val scope = rememberCoroutineScope()
    var keys by remember { mutableIntStateOf(0) }
    var waiting by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var opened by remember { mutableStateOf<VaultPlain?>(null) }
    var left by remember { mutableIntStateOf(0) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    LaunchedEffect(opened) {
        if (opened != null) {
            left = 60
            while (left > 0) { delay(1000); left-- }
            opened = null
        }
    }
    Backdrop {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            if (v == null) { TopBar("Coffre", "Supprimé ou inconnu", onBack = onBack); return@Column }
            val circle = engine.store.circle(v.circleId)
            TopBar(v.title, "Coffre à plusieurs clés · ${v.k} sur ${v.members.size}", onBack = onBack)
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassCard(Modifier.fillMaxWidth()) {
                    Text("Détenteurs d'une part", style = TType.Label)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        v.members.forEach { uid -> Pill(if (uid == me) "toi" else (circle?.handleOf(uid) ?: "membre"), colorOf(uid)) }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Ta part reste sur ce téléphone. Pour ouvrir, ${v.k - 1} autre(s) membre(s) doivent donner la leur dans les 10 minutes. Chaque part est vérifiée (engagement publié à la création) ; une part rejouée ou falsifiée est rejetée.", style = TType.Small)
                }
                val o = opened
                if (o != null) {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Text(o.title, style = TType.Heading.copy(color = TColors.JadeLight))
                        Spacer(Modifier.height(6.dp))
                        Text(o.text, style = TType.Body.copy(color = TColors.Text))
                        Spacer(Modifier.height(6.dp))
                        Text("Se referme dans $left s · clé effacée de la mémoire", style = TType.Small)
                    }
                    GhostButton("Refermer", Modifier.fillMaxWidth()) { opened = null }
                } else if (waiting) {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Text("$keys / ${v.k} clés", style = TType.Display.copy(color = if (keys >= v.k) TColors.Jade else TColors.Gold))
                        Text("Les membres ont été prévenus. En attente de leurs parts…", style = TType.Small)
                    }
                } else {
                    JadeButton("Demander l'ouverture", Modifier.fillMaxWidth()) {
                        withUnlock(container, activity, onOk = {
                            waiting = true
                            status = null
                            scope.launch {
                                val req = engine.requestOpen(v.id)
                                val r = req.getOrNull()
                                if (r == null) { waiting = false; status = req.exceptionOrNull()?.message; return@launch }
                                val res = engine.awaitOpening(r.openId) { got, _, note -> keys = got; if (note != null) status = note }
                                waiting = false
                                res.onSuccess { opened = it; status = "Ouvert grâce à $keys clés." }
                                    .onFailure { status = it.message ?: "Ouverture impossible." }
                            }
                        })
                    }
                }
                val others = opens.filter { it.vaultId == v.id && it.by != me && !it.given && !it.refused && now < it.expiresAt }
                others.forEach { req ->
                    GlassCard(Modifier.fillMaxWidth()) {
                        Text("${circle?.handleOf(req.by) ?: "Un membre"} demande à ouvrir ce coffre", style = TType.Label)
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            JadeButton("Donner ma clé", Modifier.weight(1f)) {
                                withUnlock(container, activity, onOk = {
                                    scope.launch {
                                        val r = engine.givePart(req.openId)
                                        status = if (r.isSuccess) "Ta part est scellée pour ${circle?.handleOf(req.by) ?: "le demandeur"} seulement." else r.exceptionOrNull()?.message
                                    }
                                })
                            }
                            GhostButton("Ignorer", Modifier.weight(1f)) { engine.refusePart(req.openId) }
                        }
                    }
                }
                status?.let { Text(it, style = TType.Small.copy(color = TColors.Gold)) }
                Spacer(Modifier.height(10.dp))
                GhostButton("Supprimer ce coffre (pour tous)", Modifier.fillMaxWidth(), color = TColors.Text2) {
                    scope.launch { engine.deleteVault(v.id).onSuccess { onBack() }.onFailure { status = it.message } }
                }
            }
        }
    }
}
