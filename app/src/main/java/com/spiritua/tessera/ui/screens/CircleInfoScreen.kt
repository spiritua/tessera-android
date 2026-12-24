package com.spiritua.tessera.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spiritua.tessera.R
import com.spiritua.tessera.circles.CircleRules
import com.spiritua.tessera.circles.VaultRules
import com.spiritua.tessera.data.Contact
import com.spiritua.tessera.di.AppContainer
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.transport.firebase.FirebaseErrors
import com.spiritua.tessera.ui.components.Avatar
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.DangerButton
import com.spiritua.tessera.ui.components.GhostButton
import com.spiritua.tessera.ui.components.GlassCard
import com.spiritua.tessera.ui.components.JadeButton
import com.spiritua.tessera.ui.components.LinkButton
import com.spiritua.tessera.ui.components.Separateur
import com.spiritua.tessera.ui.components.TIcon
import com.spiritua.tessera.ui.components.TIcons
import com.spiritua.tessera.ui.nuit.EnTeteRetour
import com.spiritua.tessera.ui.nuit.MargeCarte
import com.spiritua.tessera.ui.nuit.MessageEtat
import com.spiritua.tessera.ui.nuit.TitreSection
import com.spiritua.tessera.ui.theme.Fib
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import kotlinx.coroutines.launch

/** Membre dans les infos du Cercle. */
class MembreInfoUi(
    val uid: String,
    val pseudo: String,
    val teinte: Color,
    /** Rôle, vérification, message en attente : « responsable · vérifié ». */
    val role: String,
    val alerte: Boolean = false,
    /** Un message de ce membre attend : sa fenêtre est allumée. */
    val attend: Boolean = false,
    /** Sa clé vient de la signature du responsable : numéros à comparer. */
    val aVerifier: Boolean = false,
    /** Proche dont la clé a changé : la vérification se fait dans sa fiche. */
    val fiche: Boolean = false,
    val excluable: Boolean = false,
)

class CoffreUi(val id: String, val titre: String, val k: Int, val n: Int, val perime: Boolean)

class ActionsInfos(
    val verifier: (String?) -> Unit = {},
    val verifie: (String) -> Unit = {},
    val fiche: (String) -> Unit = {},
    val exclure: (String) -> Unit = {},
    val coffre: (String) -> Unit = {},
    val nouveauCoffre: () -> Unit = {},
    val quitter: () -> Unit = {},
    val dissoudre: () -> Unit = {},
)

/** Infos du Cercle : tout ce qui n'est pas la conversation. */
@Composable
fun CircleInfoScreen(
    container: AppContainer, circleId: String, onBack: () -> Unit, onQuitte: () -> Unit,
    onVault: (String) -> Unit, onNewVault: () -> Unit, onContact: (String) -> Unit,
) {
    val engine = container.circles
    val circles by engine.store.circles.collectAsStateWithLifecycle()
    val messages by engine.store.messages.collectAsStateWithLifecycle()
    val vaults by engine.store.vaults.collectAsStateWithLifecycle()
    val contacts by container.vault.contacts.collectAsStateWithLifecycle()
    val c = circles.firstOrNull { it.id == circleId }
    val me = container.account.state.collectAsStateWithLifecycle().value.uid
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var inviter by remember { mutableStateOf(false) }
    val choisis = remember { mutableStateListOf<String>() }
    var verifie by remember { mutableStateOf<String?>(null) }

    fun act(block: suspend () -> Result<*>, ok: String?, apres: () -> Unit = {}) {
        if (busy) return
        busy = true
        scope.launch {
            val r = block()
            busy = false
            if (r.isSuccess) { status = ok; apres() } else status = FirebaseErrors.safe(r.exceptionOrNull(), Tr.s(R.string.action_impossible))
        }
    }

    if (c == null) {
        Backdrop { Column(Modifier.fillMaxSize()) { EnTeteRetour(stringResource(R.string.cercle), stringResource(R.string.tu_fais_plus_partie), onBack = onBack) } }
        return
    }
    val owner = c.owner == me
    val membres = c.members.map { uid ->
        val m = c.roster[uid]
        val contact = contacts.firstOrNull { it.uid == uid }
        val change = cleChangee(c, uid, contacts)
        val nonSigne = uid in c.unsigned
        val attend = messages.any { it.circleId == c.id && it.from == uid && it.awaits(me) }
        val tiers = uid != me && contact == null && !nonSigne && !change
        MembreInfoUi(
            uid, if (uid == me) stringResource(R.string.toi) else c.handleOf(uid), teinteCercle(uid),
            role = listOfNotNull(
                if (uid == c.owner) stringResource(R.string.b3_role_responsable) else null,
                if (change) stringResource(R.string.cle_securite_changee) else null,
                if (nonSigne) stringResource(R.string.membre_non_verifie) else null,
                if (tiers) stringResource(if (m?.verified == true) R.string.membre_verifie else R.string.membre_non_verifie) else null,
                if (attend) stringResource(R.string.cr_attend) else null,
            ).joinToString(" · ").ifEmpty { stringResource(R.string.b3_role_membre) },
            alerte = change || nonSigne,
            attend = attend,
            aVerifier = tiers && m?.verified != true && m?.ik?.isNotBlank() == true,
            fiche = contact?.keyChanged == true,
            excluable = owner && uid != me,
        )
    }
    // Pseudo réel pour l'image de profil : « Vous » n'en a pas.
    val portraits = c.members.associateWith { uid -> if (uid == me) container.account.state.value.handle else c.handleOf(uid) }

    AvecPortraits(listOf(c)) {
        CircleInfoView(
            nom = c.name,
            sousTitre = pluralStringResource(R.plurals.circle_members_owner, c.members.size, c.members.size, if (owner) stringResource(R.string.toi_lower) else c.handleOf(c.owner)),
            membres = membres,
            portraits = portraits,
            invites = c.invited.map { c.handleOf(it) },
            alertes = alertesCercle(c, me, contacts),
            coffres = vaults.filter { it.circleId == c.id }.map { v -> CoffreUi(v.id, v.title, v.k, v.members.size, v.members.toSet() != c.members.toSet()) },
            responsable = owner,
            numero = verifie?.let { uid -> remember(uid, c.roster[uid]?.ik) { uid to (engine.memberSafetyNumber(c.id, uid) ?: "—") } },
            etat = status,
            onBack = onBack,
            actions = ActionsInfos(
                verifier = { verifie = it },
                verifie = { uid -> engine.markMemberVerified(c.id, uid); verifie = null },
                fiche = onContact,
                exclure = { uid -> act({ engine.exclude(c.id, uid) }, Tr.s(R.string.est_exclu_serveur_lui_refuse, c.handleOf(uid))) },
                coffre = onVault,
                nouveauCoffre = onNewVault,
                quitter = { act({ engine.leave(c.id) }, null, onQuitte) },
                dissoudre = { act({ engine.dissolve(c.id) }, null, onQuitte) },
            ),
        ) {
            val occupes = c.members.size + c.invited.size
            if (owner && occupes < CircleRules.MAX) {
                if (!inviter) GhostButton(stringResource(R.string.inviter_liens), Modifier.fillMaxWidth()) { inviter = true }
                else {
                    val options = contacts.filter { it.status == Contact.ACTIVE && !it.blocked && it.uid !in c.members && it.uid !in c.invited }
                    ContactPicker(options, choisis, CircleRules.MAX - occupes)
                    if (CircleRules.needsUpdateWarning(occupes, occupes + choisis.size)) AvertissementVersion()
                    JadeButton(stringResource(R.string.envoyer_invitations), Modifier.fillMaxWidth(), enabled = choisis.isNotEmpty() && !busy) {
                        act({ engine.invite(c.id, choisis.toList()) }, Tr.s(R.string.invitations_scellees_envoyees)) { choisis.clear(); inviter = false }
                    }
                }
            }
        }
    }
}

@Composable
fun CircleInfoView(
    nom: String,
    sousTitre: String,
    membres: List<MembreInfoUi>,
    /** uid → pseudo servant à trouver l'image de profil. */
    portraits: Map<String, String>,
    invites: List<String>,
    alertes: List<String>,
    coffres: List<CoffreUi>,
    responsable: Boolean,
    /** Membre en cours de vérification et numéro de sécurité à comparer. */
    numero: Pair<String, String>?,
    etat: String?,
    onBack: () -> Unit,
    actions: ActionsInfos,
    invitations: @Composable ColumnScope.() -> Unit = {},
) {
    var exclure by remember { mutableStateOf<String?>(null) }
    var partir by remember { mutableStateOf(false) }
    Backdrop {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            EnTeteRetour(nom, sousTitre, onBack = onBack)
            Column(Modifier.padding(horizontal = MargeCarte, vertical = Fib.S13), verticalArrangement = Arrangement.spacedBy(Fib.S13)) {
                if (alertes.isNotEmpty()) GlassCard(Modifier.fillMaxWidth(), selected = true) { alertes.forEach { AlerteCercle(it) } }
                Box(Modifier.fillMaxWidth().clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
                    Constellation(membres.map { MembreUi(portraits[it.uid] ?: it.pseudo, it.teinte, it.attend) }, box = 178.dp, avatar = 46.dp)
                }
                TitreSection(stringResource(R.string.cr_membres))
                GlassCard(Modifier.fillMaxWidth(), padding = 0.dp) {
                    membres.forEachIndexed { i, m ->
                        if (i > 0) Separateur()
                        Membre(m, portraits[m.uid] ?: m.pseudo, numero?.takeIf { it.first == m.uid }?.second, exclure == m.uid, { exclure = it }, actions)
                    }
                }
                if (invites.isNotEmpty()) Text(stringResource(R.string.invites_pas_encore_membres) + invites.joinToString(", "), style = TType.Small)
                invitations()

                TitreSection(stringResource(R.string.coffres_cercle))
                if (coffres.isEmpty()) Text(stringResource(R.string.aucun_coffre_coffre_ne_ouvre), style = TType.Small)
                coffres.forEach { v ->
                    GlassCard(Modifier.fillMaxWidth(), onClick = { actions.coffre(v.id) }) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            TIcon(TIcons.Key, tint = TColors.Gold)
                            Column(Modifier.weight(1f)) {
                                Text(v.titre, style = TType.Heading)
                                Text(stringResource(R.string.cles_sur_pour_ouvrir, v.k, v.n), style = TType.Small)
                                if (v.perime) Text(stringResource(R.string.composition_change_recree_ce_coffre), style = TType.Small.copy(color = TColors.Gold))
                            }
                            TIcon(TIcons.Chevron, tint = TColors.Muted, size = 18.dp)
                        }
                    }
                }
                if (membres.size > VaultRules.MAX_MEMBERS) Text(stringResource(R.string.coffre_membres_au_plus, VaultRules.MAX_MEMBERS), style = TType.Small.copy(color = TColors.Gold))
                else if (membres.size >= 3) GhostButton(stringResource(R.string.nouveau_coffre), Modifier.fillMaxWidth(), onClick = actions.nouveauCoffre)

                etat?.let { MessageEtat(it) }
                Spacer(Modifier.height(Fib.S8))
                if (!partir) {
                    GhostButton(stringResource(if (responsable) R.string.quitter_cercle_passe_autre_membre else R.string.quitter_cercle), Modifier.fillMaxWidth(), color = TColors.Text2) { partir = true }
                } else {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.quitter, nom), style = TType.Heading)
                        Text(stringResource(R.string.tu_ne_pourras_plus_lire), style = TType.Body)
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            GhostButton(stringResource(R.string.annuler), Modifier.weight(1f)) { partir = false }
                            DangerButton(stringResource(R.string.quitter_2), Modifier.weight(1f), onClick = actions.quitter)
                        }
                        if (responsable) {
                            Spacer(Modifier.height(Fib.S8))
                            DangerButton(stringResource(R.string.dissoudre_cercle_pour_tous), Modifier.fillMaxWidth(), onClick = actions.dissoudre)
                        }
                    }
                }
                Spacer(Modifier.height(Fib.S21))
            }
        }
    }
}

@Composable
private fun Membre(m: MembreInfoUi, portrait: String, numero: String?, exclure: Boolean, onExclure: (String?) -> Unit, a: ActionsInfos) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 8.dp)) {
        Row(Modifier.heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.clearAndSetSemantics {}) { Avatar(portrait, m.teinte, size = 44.dp, allumee = m.attend) }
            Column(Modifier.weight(1f)) {
                Text(m.pseudo, style = TType.Label.copy(fontSize = TType.T16.fontSize))
                Text(m.role, style = TType.Small.copy(color = if (m.alerte) TColors.Gold else TColors.Texte2))
            }
            if (m.excluable && !exclure) LinkButton(stringResource(R.string.exclure), color = TColors.Danger) { onExclure(m.uid) }
        }
        if (m.fiche) LinkButton(stringResource(R.string.cr_voir_cle), color = TColors.Jade) { a.fiche(m.uid) }
        if (m.aVerifier && numero == null) LinkButton(stringResource(R.string.verifier_ce_membre), color = TColors.Jade) { a.verifier(m.uid) }
        if (numero != null) {
            Text(numero, style = TType.Label)
            Text(stringResource(R.string.verifier_membre_explication), style = TType.Small)
            Row(horizontalArrangement = Arrangement.spacedBy(21.dp)) {
                LinkButton(stringResource(R.string.annuler)) { a.verifier(null) }
                LinkButton(stringResource(R.string.numeros_correspondent), color = TColors.Jade) { a.verifie(m.uid) }
            }
        }
        if (exclure) {
            Text(stringResource(R.string.cr_exclure_confirmer, m.pseudo), style = TType.Small.copy(color = TColors.Texte2))
            Row(horizontalArrangement = Arrangement.spacedBy(21.dp)) {
                LinkButton(stringResource(R.string.annuler)) { onExclure(null) }
                LinkButton(stringResource(R.string.exclure), color = TColors.Danger) { onExclure(null); a.exclure(m.uid) }
            }
        }
    }
}
