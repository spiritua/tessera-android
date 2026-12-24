package com.spiritua.tessera.ui.screens

import com.spiritua.tessera.ui.emoji.EmojiOnly
import com.spiritua.tessera.ui.emoji.EmojiOnlyView
import com.spiritua.tessera.ui.emoji.rememberEmojiCatalog
import com.spiritua.tessera.security.InputRules
import com.spiritua.tessera.transport.firebase.FirebaseErrors
import com.spiritua.tessera.R
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.spiritua.tessera.i18n.Tr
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
import com.spiritua.tessera.ui.components.TField
import com.spiritua.tessera.ui.components.TIcon
import com.spiritua.tessera.ui.components.TriTexte
import com.spiritua.tessera.ui.components.TIcons
import com.spiritua.tessera.ui.nuit.ClesCoffre
import com.spiritua.tessera.ui.nuit.EnTeteRetour
import com.spiritua.tessera.ui.nuit.MargeCarte
import com.spiritua.tessera.ui.nuit.MessageEtat
import com.spiritua.tessera.ui.nuit.TitreSection
import com.spiritua.tessera.ui.theme.Fib
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun colorOf(uid: String) = teinteCercle(uid)
private fun circleTime(t: Long) = SimpleDateFormat("HH:mm", Locale.FRANCE).format(Date(t))

// ============================================================ Liste

@Composable
fun CirclesListScreen(container: AppContainer, onBack: () -> Unit, onOpen: (String) -> Unit, onNew: () -> Unit) {
    val circles by container.circles.store.circles.collectAsStateWithLifecycle()
    val messages by container.circles.store.messages.collectAsStateWithLifecycle()
    val vaults by container.circles.store.vaults.collectAsStateWithLifecycle()
    val active = circles.filter { it.status == Circle.ACTIVE }
    val invited = circles.filter { it.status == Circle.INVITED }
    val calm = stringResource(R.string.b3_cercle_calme)
    val sealed = stringResource(R.string.b3_cercle_message_scelle)
    val items = active.map { c ->
        val members = pluralStringResource(R.plurals.n_members, c.members.size, c.members.size) +
            if (c.invited.isNotEmpty()) stringResource(R.string.n_invited_suffix, c.invited.size) else ""
        val last = messages.lastOrNull { it.circleId == c.id && !it.system }
        CercleUi(
            id = c.id,
            name = c.name,
            members = c.members.map { uid -> MembreUi(c.roster[uid]?.handle?.ifBlank { null } ?: "?", teinteCercle(uid)) },
            detail = members + " · " + if (last != null) sealed else calm,
            vault = vaults.firstOrNull { it.circleId == c.id }?.let { it.k to it.members.size },
        )
    }
    CirclesListView(
        circles = items,
        invitedCount = invited.size,
        subtitle = stringResource(R.string.b3_cercles_sous_titre, CircleRules.MIN, CircleRules.MAX),
        canCreate = container.circles.available,
        onBack = onBack,
        onOpen = onOpen,
        onNew = onNew,
    )
}

/** Sélection de liens actifs (cases à cocher). */
@Composable
private fun ContactPicker(contacts: List<Contact>, selected: MutableList<String>, max: Int) {
    if (contacts.isEmpty()) Text(stringResource(R.string.aucun_lien_disponible), style = TType.Small)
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
            EnTeteRetour(stringResource(R.string.nouveau_cercle), stringResource(R.string.n3_8_personnes_toi_compris), onBack = onBack)
            Column(Modifier.padding(horizontal = MargeCarte, vertical = Fib.S13)) {
                TField(name, { name = it }, stringResource(R.string.nom_cercle_vu_seulement_par), imeAction = ImeAction.Done, maxLength = InputRules.CIRCLE_NAME_MAX)
                Spacer(Modifier.height(14.dp))
                TitreSection(stringResource(R.string.invite_count, total, CircleRules.MAX))
                ContactPicker(options, selected, CircleRules.MAX - 1)
                Spacer(Modifier.height(10.dp))
                Text(stringResource(R.string.chaque_invite_recoit_invitation_scellee), style = TType.Small)
                Spacer(Modifier.height(12.dp))
                JadeButton(
                    if (busy) stringResource(R.string.creation) else stringResource(R.string.creer_cercle),
                    Modifier.fillMaxWidth(),
                    enabled = !busy && name.isNotBlank() && total in CircleRules.MIN..CircleRules.MAX,
                ) {
                    busy = true
                    scope.launch {
                        val r = container.circles.create(name, selected.toList())
                        busy = false
                        r.onSuccess(onCreated).onFailure { status = FirebaseErrors.safe(it, Tr.s(R.string.creation_impossible)) }
                    }
                }
                status?.let { MessageEtat(it) }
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
    var verifying by remember { mutableStateOf<String?>(null) }

    fun act(block: suspend () -> Result<*>, ok: String?, after: () -> Unit = {}) {
        if (busy) return
        busy = true
        scope.launch {
            val r = block()
            busy = false
            if (r.isSuccess) { status = ok; after() } else status = FirebaseErrors.safe(r.exceptionOrNull(), Tr.s(R.string.action_impossible))
        }
    }

    Backdrop {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            if (c == null) {
                EnTeteRetour(stringResource(R.string.cercle), stringResource(R.string.tu_fais_plus_partie), onBack = onBack)
                return@Column
            }
            val owner = c.owner == me
            EnTeteRetour(c.name, pluralStringResource(R.plurals.circle_members_owner, c.members.size, c.members.size, if (owner) stringResource(R.string.toi_lower) else c.handleOf(c.owner)), onBack = onBack)
            Column(Modifier.padding(horizontal = MargeCarte), verticalArrangement = Arrangement.spacedBy(Fib.S13)) {
                // ---- Composition visible
                GlassCard(Modifier.fillMaxWidth(), reflet = true) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Constellation(c.members.map { uid -> MembreUi(c.roster[uid]?.handle?.ifBlank { null } ?: "?", colorOf(uid)) }, box = 150.dp, avatar = 40.dp)
                    }
                    Spacer(Modifier.height(Fib.S8))
                    Text(stringResource(R.string.composition), style = TType.Label)
                    Spacer(Modifier.height(6.dp))
                    c.members.forEach { uid ->
                        val m = c.roster[uid]
                        Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Avatar(m?.handle?.ifBlank { "?" } ?: "?", colorOf(uid), size = 30.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(if (uid == me) stringResource(R.string.toi) else c.handleOf(uid), style = TType.Label)
                                val isContact = contacts.any { it.uid == uid }
                                val unsignedHere = uid in c.unsigned
                                listOfNotNull(
                                    if (uid == c.owner) stringResource(R.string.b3_role_responsable) else null,
                                    if (m?.keyChanged == true) stringResource(R.string.cle_securite_changee) else null,
                                    if (unsignedHere) stringResource(R.string.membre_non_verifie) else null,
                                    if (uid != me && !isContact && !unsignedHere && m?.keyChanged != true) {
                                        if (m?.verified == true) stringResource(R.string.membre_verifie) else stringResource(R.string.membre_non_verifie)
                                    } else null,
                                ).joinToString(" · ").ifEmpty { stringResource(R.string.b3_role_membre) }.let { label ->
                                    Text(
                                        label,
                                        style = TType.Small.copy(color = if (m?.keyChanged == true || unsignedHere) TColors.Gold else TColors.Muted),
                                    )
                                }
                                // Membre qui n'est pas un contact : sa clé vient de la signature du responsable (AUD-03).
                                if (uid != me && !isContact && !unsignedHere && m?.verified != true && m?.ik?.isNotBlank() == true) {
                                    Text(stringResource(R.string.verifier_ce_membre), style = TType.Small.copy(color = TColors.Jade), modifier = Modifier.clickable { verifying = uid })
                                }
                                if (verifying == uid) {
                                    val number = remember(uid, m?.ik) { engine.memberSafetyNumber(c.id, uid) }
                                    Text(number ?: "—", style = TType.Label)
                                    Text(stringResource(R.string.verifier_membre_explication), style = TType.Small)
                                    Text(stringResource(R.string.numeros_correspondent), style = TType.Small.copy(color = TColors.Jade), modifier = Modifier.clickable {
                                        engine.markMemberVerified(c.id, uid); verifying = null
                                    })
                                }
                            }
                            if (owner && uid != me) {
                                Text(stringResource(R.string.exclure), style = TType.Small.copy(color = TColors.Danger), modifier = Modifier.clickable {
                                    act({ engine.exclude(c.id, uid) }, Tr.s(R.string.est_exclu_serveur_lui_refuse, c.handleOf(uid)))
                                })
                            }
                        }
                    }
                    if (c.invited.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(stringResource(R.string.invites_pas_encore_membres) + c.invited.joinToString(", ") { c.handleOf(it) }, style = TType.Small)
                    }
                }
                // Alertes de composition (AUD-03)
                if (c.sr.isBlank() && !owner) {
                    GlassCard(Modifier.fillMaxWidth(), selected = true) {
                        Text(stringResource(R.string.composition_non_signee_banniere), style = TType.Small.copy(color = TColors.Gold))
                    }
                }
                if (c.unsigned.isNotEmpty()) {
                    GlassCard(Modifier.fillMaxWidth(), selected = true) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TIcon(TIcons.Alert, tint = TColors.Gold)
                            Spacer(Modifier.width(10.dp))
                            Text(stringResource(R.string.membres_non_signes_banniere, c.unsigned.joinToString(", ") { c.handleOf(it) }), style = TType.Small.copy(color = TColors.Gold))
                        }
                    }
                }
                if (owner && c.members.size + c.invited.size < CircleRules.MAX) {
                    if (!showInvite) {
                        GhostButton(stringResource(R.string.inviter_liens), Modifier.fillMaxWidth()) { showInvite = true }
                    } else {
                        val options = contacts.filter { it.status == Contact.ACTIVE && !it.blocked && it.uid !in c.members && it.uid !in c.invited }
                        ContactPicker(options, inviteSel, CircleRules.MAX - c.members.size - c.invited.size)
                        JadeButton(stringResource(R.string.envoyer_invitations), Modifier.fillMaxWidth(), enabled = inviteSel.isNotEmpty() && !busy) {
                            act({ engine.invite(c.id, inviteSel.toList()) }, Tr.s(R.string.invitations_scellees_envoyees)) { inviteSel.clear(); showInvite = false }
                        }
                    }
                }

                // ---- Coffres
                TitreSection(stringResource(R.string.coffres_cercle))
                val mine = vaults.filter { it.circleId == c.id }
                if (mine.isEmpty()) Text(stringResource(R.string.aucun_coffre_coffre_ne_ouvre), style = TType.Small)
                mine.forEach { v ->
                    GlassCard(Modifier.fillMaxWidth(), onClick = { onVault(v.id) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TIcon(TIcons.Key, tint = TColors.Gold)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(v.title, style = TType.Heading)
                                Text(stringResource(R.string.cles_sur_pour_ouvrir, v.k, v.members.size), style = TType.Small)
                                if (v.members.toSet() != c.members.toSet()) Text(stringResource(R.string.composition_change_recree_ce_coffre), style = TType.Small.copy(color = TColors.Gold))
                            }
                            TIcon(TIcons.Chevron, tint = TColors.Muted, size = 18.dp)
                        }
                    }
                }
                if (c.members.size >= 3) GhostButton(stringResource(R.string.nouveau_coffre), Modifier.fillMaxWidth(), onClick = onNewVault)

                // ---- Messages
                TitreSection(stringResource(R.string.b3_messages_24h))
                val msgs = allMessages.filter { it.circleId == c.id }
                if (msgs.isEmpty()) Text(stringResource(R.string.aucun_message_chaque_message_est), style = TType.Small)
                msgs.forEach { m -> CircleMessageRow(c, m, me) }
                Spacer(Modifier.height(4.dp))
                TField(draft, { draft = it }, stringResource(R.string.message_au_cercle), singleLine = false, imeAction = ImeAction.Default, maxLength = InputRules.MESSAGE_MAX, emojis = true)
                JadeButton(if (busy) stringResource(R.string.scellement) else pluralStringResource(R.plurals.seal_for_members, c.members.size - 1, c.members.size - 1), Modifier.fillMaxWidth(), enabled = draft.isNotBlank() && !busy) {
                    val t = draft
                    act({ engine.sendText(c.id, t) }, null) { draft = "" }
                }
                status?.let { MessageEtat(it) }

                // ---- Départ, dissolution
                Spacer(Modifier.height(10.dp))
                if (!confirmLeave) {
                    GhostButton(if (owner) stringResource(R.string.quitter_cercle_passe_autre_membre) else stringResource(R.string.quitter_cercle), Modifier.fillMaxWidth(), color = TColors.Text2) { confirmLeave = true }
                } else {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.quitter, c.name), style = TType.Heading)
                        Text(stringResource(R.string.tu_ne_pourras_plus_lire), style = TType.Body)
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            GhostButton(stringResource(R.string.annuler), Modifier.weight(1f)) { confirmLeave = false }
                            DangerButton(stringResource(R.string.quitter_2), Modifier.weight(1f)) { act({ engine.leave(c.id) }, null, onBack) }
                        }
                        if (owner) {
                            Spacer(Modifier.height(8.dp))
                            DangerButton(stringResource(R.string.dissoudre_cercle_pour_tous), Modifier.fillMaxWidth()) { act({ engine.dissolve(c.id) }, null, onBack) }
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
    val simple = LocalModeSimple.current.actif
    suspend fun lire(): String? = withContext(Dispatchers.Default) {
        // Pièce jointe ou sondage : pas encore d'écran ; ne jamais afficher la description brute (elle porte la clé).
        if (m.info.kind != com.spiritua.tessera.circles.CircleMessageInfo.TEXT) return@withContext com.spiritua.tessera.i18n.Tr.s(R.string.contenu_cercle_prochaine_version)
        runCatching { InputRules.displayText(String(m.media?.open() ?: ByteArray(0), Charsets.UTF_8)) }.getOrNull()
    }
    // Mode simple : lisible en permanence ; retour en sécurité : tout se remélange aussitôt.
    LaunchedEffect(simple) { if (!m.system) shown = if (simple) lire() else null }
    LaunchedEffect(shown, simple) {
        if (shown != null && !simple) {
            left = 30
            while (left > 0) { delay(1000); left-- }
            shown = null
        }
    }
    Surveiller(shown != null && !simple && !m.system) { shown = null }
    val scope = rememberCoroutineScope()
    if (m.system) {
        val text = remember(m.id) { runCatching { InputRules.displayText(String(m.media?.open() ?: ByteArray(0), Charsets.UTF_8)) }.getOrDefault("") }
        Text(text, style = TType.Small.copy(color = TColors.Muted), modifier = Modifier.padding(vertical = 2.dp))
        return
    }
    // Uniquement des emojis : dessinés directement après déchiffrement local, jamais brouillés.
    val catalog = rememberEmojiCatalog()
    val emojis = remember(m.id, catalog) { EmojiOnly.of(m.media) }
    if (emojis != null) {
        GlassCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (m.from == me) stringResource(R.string.toi) else c.handleOf(m.from), style = TType.Label, modifier = Modifier.weight(1f))
                Text(circleTime(m.sentAt), style = TType.Small)
            }
            Spacer(Modifier.height(4.dp))
            EmojiOnlyView(emojis)
        }
        return
    }
    GlassCard(Modifier.fillMaxWidth(), onClick = {
        if (shown == null) scope.launch { shown = lire() } else if (!simple) shown = null
    }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (m.from == me) stringResource(R.string.toi) else c.handleOf(m.from), style = TType.Label, modifier = Modifier.weight(1f))
            Text(circleTime(m.sentAt) + if (shown != null && !simple) stringResource(R.string.s, left) else "", style = TType.Small)
        }
        Spacer(Modifier.height(4.dp))
        TriTexte(m.media?.ciphertext ?: ByteArray(0), shown, Modifier.fillMaxWidth(), TType.Body)
        if (shown == null) Text(stringResource(R.string.texte_scelle_touche_pour_ouvrir), style = TType.Small.copy(color = TColors.JadeLight))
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
            EnTeteRetour(stringResource(R.string.nouveau_coffre), c?.name ?: "", onBack = onBack)
            Column(Modifier.padding(horizontal = MargeCarte, vertical = Fib.S13)) {
                if (c == null || n < 3) { Text(stringResource(R.string.il_faut_cercle_au_moins), style = TType.Body); return@Column }
                TField(title, { title = it }, stringResource(R.string.titre_ex_code_portail), maxLength = InputRules.VAULT_TITLE_MAX)
                Spacer(Modifier.height(10.dp))
                TField(secret, { secret = it }, stringResource(R.string.contenu_secret), singleLine = false, imeAction = ImeAction.Default, maxLength = InputRules.VAULT_SECRET_MAX)
                Spacer(Modifier.height(14.dp))
                TitreSection(stringResource(R.string.cles_necessaires_sur, k, n))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (i in 2..n) {
                        GhostButton("$i", color = if (i == k) TColors.Jade else TColors.Text2) { k = i }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.cle_coffre_est_decoupee_parts, n, k - 1), style = TType.Small)
                Spacer(Modifier.height(12.dp))
                JadeButton(if (busy) stringResource(R.string.decoupage_envoi) else stringResource(R.string.creer_coffre), Modifier.fillMaxWidth(), enabled = !busy && title.isNotBlank() && secret.isNotBlank()) {
                    busy = true
                    scope.launch {
                        val r = container.circles.createVault(circleId, title, secret, k)
                        busy = false
                        r.onSuccess { secret = ""; onCreated(it) }.onFailure { status = FirebaseErrors.safe(it, Tr.s(R.string.creation_impossible)) }
                    }
                }
                status?.let { MessageEtat(it) }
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
            if (v == null) { EnTeteRetour(stringResource(R.string.coffre), stringResource(R.string.supprime_ou_inconnu), onBack = onBack); return@Column }
            val circle = engine.store.circle(v.circleId)
            EnTeteRetour(v.title, stringResource(R.string.coffre_plusieurs_cles_sur, v.k, v.members.size), onBack = onBack)
            Column(Modifier.padding(horizontal = MargeCarte, vertical = Fib.S13), verticalArrangement = Arrangement.spacedBy(Fib.S13)) {
                GlassCard(Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.detenteurs_part), style = TType.Label)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        v.members.forEach { uid -> Pill(if (uid == me) stringResource(R.string.toi_lower) else (circle?.handleOf(uid) ?: stringResource(R.string.membre_lower)), TColors.Zinc2) }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.part_reste_sur_ce_telephone, v.k - 1), style = TType.Small)
                }
                val o = opened
                if (o != null) {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Text(o.title, style = TType.Heading.copy(color = TColors.JadeLight))
                        Spacer(Modifier.height(6.dp))
                        Text(o.text, style = TType.Body.copy(color = TColors.Text))
                        Spacer(Modifier.height(6.dp))
                        Text(stringResource(R.string.se_referme_dans_cle_effacee, left), style = TType.Small)
                    }
                    GhostButton(stringResource(R.string.refermer), Modifier.fillMaxWidth()) { opened = null }
                } else if (waiting) {
                    GlassCard(Modifier.fillMaxWidth()) {
                        ClesCoffre(keys, v.k, stringResource(R.string.cles, keys, v.k))
                        Spacer(Modifier.height(Fib.S8))
                        Text(stringResource(R.string.membres_ont_ete_prevenus_attente), style = TType.Small)
                    }
                } else {
                    JadeButton(stringResource(R.string.demander_ouverture), Modifier.fillMaxWidth()) {
                        withUnlock(container, activity, onOk = {
                            waiting = true
                            status = null
                            scope.launch {
                                val req = engine.requestOpen(v.id)
                                val r = req.getOrNull()
                                if (r == null) { waiting = false; status = FirebaseErrors.safe(req.exceptionOrNull(), Tr.s(R.string.ouverture_impossible)); return@launch }
                                val res = engine.awaitOpening(r.openId) { got, _, note -> keys = got; if (note != null) status = note }
                                waiting = false
                                res.onSuccess { opened = it; status = Tr.s(R.string.ouvert_grace_cles, keys) }
                                    .onFailure { status = FirebaseErrors.safe(it, Tr.s(R.string.ouverture_impossible)) }
                            }
                        })
                    }
                }
                val others = opens.filter { it.vaultId == v.id && it.by != me && !it.given && !it.refused && now < it.expiresAt }
                others.forEach { req ->
                    GlassCard(Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.vault_open_request, circle?.handleOf(req.by) ?: stringResource(R.string.un_membre_cap)), style = TType.Label)
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            JadeButton(stringResource(R.string.donner_ma_cle), Modifier.weight(1f)) {
                                withUnlock(container, activity, onOk = {
                                    scope.launch {
                                        val r = engine.givePart(req.openId)
                                        status = if (r.isSuccess) Tr.s(R.string.vault_share_sealed_for, circle?.handleOf(req.by) ?: Tr.s(R.string.le_demandeur)) else r.exceptionOrNull()?.message
                                    }
                                })
                            }
                            GhostButton(stringResource(R.string.ignorer), Modifier.weight(1f)) { engine.refusePart(req.openId) }
                        }
                    }
                }
                status?.let { MessageEtat(it) }
                Spacer(Modifier.height(10.dp))
                GhostButton(stringResource(R.string.supprimer_ce_coffre_pour_tous), Modifier.fillMaxWidth(), color = TColors.Text2) {
                    scope.launch { engine.deleteVault(v.id).onSuccess { onBack() }.onFailure { status = FirebaseErrors.safe(it, Tr.s(R.string.action_impossible)) } }
                }
            }
        }
    }
}
