@file:OptIn(ExperimentalLayoutApi::class)

package com.spiritua.tessera.ui.screens

import com.spiritua.tessera.security.InputRules
import com.spiritua.tessera.transport.firebase.FirebaseErrors
import com.spiritua.tessera.R
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.spiritua.tessera.i18n.Tr
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import com.spiritua.tessera.circles.CircleRules
import com.spiritua.tessera.circles.VaultPlain
import com.spiritua.tessera.circles.VaultRules
import com.spiritua.tessera.data.Contact
import com.spiritua.tessera.di.AppContainer
import com.spiritua.tessera.ui.components.Avatar
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.EncartOr
import com.spiritua.tessera.ui.components.GhostButton
import com.spiritua.tessera.ui.components.GlassCard
import com.spiritua.tessera.ui.components.JadeButton
import com.spiritua.tessera.ui.components.Pill
import com.spiritua.tessera.ui.components.TField
import com.spiritua.tessera.ui.components.TIcon
import com.spiritua.tessera.ui.components.TIcons
import com.spiritua.tessera.ui.nuit.ClesCoffre
import com.spiritua.tessera.ui.nuit.EnTeteRetour
import com.spiritua.tessera.ui.nuit.MargeCarte
import com.spiritua.tessera.ui.nuit.MessageEtat
import com.spiritua.tessera.ui.nuit.TitreSection
import com.spiritua.tessera.ui.theme.Fib
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private fun colorOf(uid: String) = teinteCercle(uid)

// ============================================================ Liste

@Composable
fun CirclesListScreen(container: AppContainer, onBack: () -> Unit, onOpen: (String) -> Unit, onNew: () -> Unit, onAppel: (String) -> Unit = {}) {
    val circles by container.circles.store.circles.collectAsStateWithLifecycle()
    val messages by container.circles.store.messages.collectAsStateWithLifecycle()
    val vaults by container.circles.store.vaults.collectAsStateWithLifecycle()
    val active = circles.filter { it.status == Circle.ACTIVE }
    val invited = circles.filter { it.status == Circle.INVITED }
    val me = container.account.state.collectAsStateWithLifecycle().value.uid
    val calm = stringResource(R.string.b3_cercle_calme)
    val sealed = stringResource(R.string.b3_cercle_message_scelle)
    val cited = stringResource(R.string.cr_cite)
    val items = active.map { c ->
        val members = pluralStringResource(R.plurals.n_members, c.members.size, c.members.size) +
            if (c.invited.isNotEmpty()) stringResource(R.string.n_invited_suffix, c.invited.size) else ""
        val last = messages.lastOrNull { it.circleId == c.id && !it.system }
        val waiting = messages.filter { it.circleId == c.id && it.awaits(me) }
        CercleUi(
            id = c.id,
            name = c.name,
            members = c.members.map { uid -> MembreUi(c.roster[uid]?.handle?.ifBlank { null } ?: "?", teinteCercle(uid), attend = waiting.any { it.from == uid }) },
            detail = members + " · " + if (waiting.any { me in it.info.mentions }) cited else if (last != null) sealed else calm,
            unread = waiting.isNotEmpty(),
            vault = vaults.firstOrNull { it.circleId == c.id }?.let { it.k to it.members.size },
        )
    }
    AvecPortraits(active) { CirclesListView(
        circles = items,
        invitedCount = invited.size,
        subtitle = stringResource(R.string.b3_cercles_sous_titre, CircleRules.MIN, CircleRules.MAX),
        canCreate = container.circles.available,
        onBack = onBack,
        onOpen = onOpen,
        onNew = onNew,
        appels = appelsEnCours(container, active) { c, _ -> c.name }.values.toList(),
        onAppel = onAppel,
    ) }
}

/** Sélection de liens actifs (cases à cocher). */
@Composable
internal fun ContactPicker(contacts: List<Contact>, selected: MutableList<String>, max: Int) {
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
                if (CircleRules.needsUpdateWarning(1, total)) { AvertissementVersion(); Spacer(Modifier.height(10.dp)) }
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

/** Au-delà de 8 personnes, une ancienne version refuse la composition : ce téléphone ne parlerait plus avec les nouveaux membres. */
@Composable
internal fun AvertissementVersion() = EncartOr {
    Text(stringResource(R.string.cr_plus_de_8, CircleRules.OLD_MAX), style = TType.Small.copy(color = TColors.OrTexte))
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
                if (n > VaultRules.MAX_MEMBERS) { Text(stringResource(R.string.coffre_membres_au_plus, VaultRules.MAX_MEMBERS), style = TType.Body); return@Column }
                TField(title, { title = it }, stringResource(R.string.titre_ex_code_portail), maxLength = InputRules.VAULT_TITLE_MAX)
                Spacer(Modifier.height(10.dp))
                TField(secret, { secret = it }, stringResource(R.string.contenu_secret), singleLine = false, imeAction = ImeAction.Default, maxLength = InputRules.VAULT_SECRET_MAX)
                Spacer(Modifier.height(14.dp))
                TitreSection(stringResource(R.string.cles_necessaires_sur, k, n))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
