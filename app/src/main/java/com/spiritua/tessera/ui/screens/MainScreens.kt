package com.spiritua.tessera.ui.screens

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.geometry.Offset
import com.spiritua.tessera.ui.components.navBarBottom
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
import com.spiritua.tessera.ui.nuit.CarteListe
import com.spiritua.tessera.ui.nuit.Sep
import com.spiritua.tessera.ui.nuit.TitreSection
import com.spiritua.tessera.ui.theme.Fib
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import androidx.compose.ui.platform.LocalContext
import com.spiritua.tessera.data.ChatMessage
import com.spiritua.tessera.data.Kind
import com.spiritua.tessera.ui.components.Essaim
import com.spiritua.tessera.ui.components.Flight
import com.spiritua.tessera.ui.components.LucioleFlightLayer
import com.spiritua.tessera.ui.components.SkyMath
import com.spiritua.tessera.ui.components.VilleLumiere
import com.spiritua.tessera.ui.components.VilleMath
import com.spiritua.tessera.ui.theme.motionAllowed
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val PALETTE = listOf(TColors.Jade, TColors.JadeLight, TColors.Steel, TColors.Gold, TColors.Lilac)

/** Colonne défilante commune aux onglets (laisse la place à la capsule de navigation). */
@Composable
fun TabColumn(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 21.dp).navBarBottom(),
    ) { content() }
}

// ============================================================ 1 · Conversations (accueil, Nuit de Paris planche 06)

@Composable
fun HomeScreen(container: AppContainer, onLink: (String) -> Unit, onRequests: () -> Unit, onSettings: () -> Unit, onCircle: () -> Unit, onMosaic: () -> Unit, onAddContact: () -> Unit = {}, onAnneau: (String, androidx.compose.ui.geometry.Rect?) -> Unit = { _, _ -> }) {
    val remote = container.transport.isRemote
    val links by container.vault.links.collectAsStateWithLifecycle()
    val contacts by container.vault.contacts.collectAsStateWithLifecycle()
    val messages by container.vault.messages.collectAsStateWithLifecycle()
    val incoming = contacts.filter { it.status == Contact.RECEIVED && !it.blocked }
    val requests by container.vault.requests.collectAsStateWithLifecycle()
    val account by container.account.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    remember { Essaim.init(context) }
    var query by remember { mutableStateOf("") }
    val now = System.currentTimeMillis()
    // Petit Anneau de chaque contact (docs/FLEURS.md) : téléphone principal, contacts acceptés.
    val etatFleurs by container.fleurs.etat.collectAsStateWithLifecycle()
    val maintenant = com.spiritua.tessera.ui.fleurs.rememberMaintenant()
    val avecAnneau = if (remote && !container.devices.isLinked) contacts.filter { it.status == Contact.ACTIVE && !it.blocked }.map { it.uid }.toSet() else emptySet()
    val visible = links.filterNot { it.blocked }
    val rows = visible.filter { matchesQuery(it.name, query) }.map { l ->
        convRow(l, messages.lastOrNull { it.linkId == l.id }, remote, if (l.id in avecAnneau) container.fleurs.anneau(l.id, etatFleurs, maintenant) else null)
    }
    val swarm = Essaim.latestToday(now)?.let { latest ->
        visible.firstOrNull { Essaim.keyOf(it.id) == latest.key }?.let { SwarmUi(it.name, latest.count) }
    }
    val evening = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY).let { it >= 18 || it < 5 }
    // Une fenêtre allumée dans Paris = un message t'attend. À l'arrivée d'un message, la luciole part de la fenêtre du
    // proche et l'apporte dans la liste.
    val nonLus = visible.filter { it.badge > 0 }.map { it.id }
    val fenetres = remember { mutableMapOf<String, Offset>() }
    val dejaVus = remember { mutableSetOf<String>().apply { addAll(nonLus) } }
    var vol by remember { mutableStateOf<Flight?>(null) }
    val anime = motionAllowed()
    LaunchedEffect(nonLus) {
        VilleLumiere.attendues = nonLus.map { VilleMath.fenetreDe(it) }.toSet()
        val nouveau = nonLus.firstOrNull { it !in dejaVus }
        dejaVus.clear(); dejaVus.addAll(nonLus)
        val place = nouveau?.let { fenetres[it] }
        if (anime && nouveau != null && place != null) {
            val i = VilleMath.fenetreDe(nouveau)
            VilleLumiere.visiter(i)
            vol = Flight(System.nanoTime(), place, golden = false, depuis = i, arrivee = place)
        }
    }
    Box(Modifier.fillMaxSize()) {
    ConversationListView(
        onFenetre = { id, p -> fenetres[id] = p },
        greeting = b1Greeting(account.handle, evening),
        dateLine = b1DateLine(now) + if (LocalModeSimple.current.actif) " · " + stringResource(R.string.mode_simple) else "",
        meInitial = account.handle.ifBlank { "L" },
        query = query,
        onQuery = { query = it },
        proches = visible.take(5).map { ProcheUi(it.id, it.name, Color(it.color), it.badge > 0) },
        showAdd = remote,
        onAdd = onAddContact,
        onProche = onLink,
        rows = rows,
        onRow = onLink,
        onAnneau = onAnneau,
        onProfile = onSettings,
        endLine = stringResource(if (evening) R.string.b1_c_est_tout_soir else R.string.b1_c_est_tout_jour),
        swarm = swarm,
        top = {
            if (!remote) { Spacer(Modifier.height(8.dp)); Pill(stringResource(R.string.mode_demo_hors_ligne_donnees), TColors.Gold) }
            if (incoming.isNotEmpty()) {
                SectionTitle(stringResource(R.string.demandes_contact))
                incoming.forEach { ContactRequestCard(container, it) }
            }
        },
        empty = {
            if (query.isNotBlank()) {
                Text(stringResource(R.string.b1_aucun_resultat, query), style = TType.T13, modifier = Modifier.padding(horizontal = 8.dp, vertical = 13.dp))
            } else if (remote) {
                GlassCard(Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.aucun_lien_pour_instant), style = TType.Heading)
                    Text(stringResource(R.string.ajoute_quelqu_face_face_qr), style = TType.Body)
                    Spacer(Modifier.height(13.dp))
                    JadeButton(stringResource(R.string.ajouter_lien), Modifier.fillMaxWidth(), onClick = onAddContact)
                }
            }
        },
        bottom = {
            if (remote) {
                Spacer(Modifier.height(13.dp))
                CirclesHomeCards(container, onCircle = onCircle, onRequests = onRequests)
            } else {
                Spacer(Modifier.height(13.dp))
                GlassCard(Modifier.fillMaxWidth(), onClick = onMosaic) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MosaicMini(Modifier.size(64.dp))
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.mosaique_avec_lea), style = TType.Heading)
                            Text(stringResource(R.string.n68_posee), style = TType.Body)
                        }
                        TIcon(TIcons.Chevron, tint = TColors.Muted, size = 18.dp)
                    }
                }
                Spacer(Modifier.height(13.dp))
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
                Spacer(Modifier.height(13.dp))
                GlassCard(Modifier.fillMaxWidth(), onClick = onRequests) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TIcon(TIcons.Requests, tint = TColors.Gold)
                        Spacer(Modifier.width(12.dp))
                        Text(stringResource(R.string.demande_partager_photos, requests.first().from), style = TType.Label, modifier = Modifier.weight(1f))
                        Text(stringResource(R.string.voir), style = TType.Label.copy(color = TColors.Jade))
                    }
                }
            }
            // Espaces sortis de la barre d'onglets (Mosaïque, Demandes de partage) : toujours ouverts d'ici.
            Spacer(Modifier.height(13.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton(stringResource(R.string.mosaique), Modifier.weight(1f), color = TColors.Texte2, height = 44.dp, onClick = onMosaic)
                GhostButton(stringResource(R.string.nav_demandes_partage), Modifier.weight(1f), color = TColors.Texte2, height = 44.dp, onClick = onRequests)
            }
        },
    )
    LucioleFlightLayer(vol, onDone = { f -> if (vol?.id == f.id) vol = null })
    }
}

/** « Bonsoir, Camille » (pseudo du compte). */
@Composable
fun b1Greeting(name: String, evening: Boolean): String =
    if (name.isBlank()) stringResource(if (evening) R.string.b1_salut_soir_seul else R.string.b1_salut_jour_seul)
    else stringResource(if (evening) R.string.b1_salut_soir else R.string.b1_salut_jour, name.replaceFirstChar { it.titlecase(Locale.getDefault()) })

/** « Mardi 23 décembre · lune croissante » : la Lune comme lumière du décor, jamais comme signe. */
@Composable
fun b1DateLine(now: Long): String {
    val day = SimpleDateFormat("EEEE d MMMM", Locale.getDefault()).format(Date(now)).replaceFirstChar { it.titlecase(Locale.getDefault()) }
    val age = SkyMath.moonAge(now)
    val ill = SkyMath.illumination(age)
    val moon = stringResource(
        when {
            ill > 0.97f -> R.string.b1_pleine_lune
            ill < 0.03f -> R.string.b1_nouvelle_lune
            SkyMath.waxing(age) -> R.string.b1_lune_croissante
            else -> R.string.b1_lune_decroissante
        },
    )
    return stringResource(R.string.b1_date_lune, day, moon)
}

/** Ligne de la liste : aperçu sans contenu (scellé, vocal, retiré), heure, lueur si non lu. */
@Composable
private fun convRow(l: Link, last: ChatMessage?, remote: Boolean, anneau: com.spiritua.tessera.fleurs.AnneauVu? = null): ConvRowUi {
    val (preview, kind) = when {
        l.badge > 0 -> stringResource(R.string.b1_nouveau_scelle) to PreviewKind.Scelle
        last == null -> l.state to PreviewKind.Simple
        last.retracted -> stringResource(R.string.message_retire) to PreviewKind.Retire
        last.fromMe -> stringResource(if (last.openedByPeer) R.string.b1_vous_scelle_lu else R.string.b1_vous_scelle) to PreviewKind.Simple
        last.kind == Kind.VOICE -> stringResource(R.string.b1_vocal_scelle) to PreviewKind.Vocal
        last.kind == Kind.IMAGE || last.kind == Kind.VIDEO -> stringResource(R.string.b1_photo_scellee) to PreviewKind.Simple
        last.kind == Kind.FILE -> stringResource(R.string.b1_fichier_scelle) to PreviewKind.Simple
        else -> l.state to PreviewKind.Simple
    }
    val time = l.time.ifBlank { last?.let { b1hhmm(it.sentAt) } ?: "" }
    return ConvRowUi(l.id, if (remote) "@${l.name}" else l.name, Color(l.color), preview, kind, time, l.badge > 0, l.muted, l.keyChanged, anneau)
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

// ============================================================ 7 · Bouclier (sécurité) — planche « Bouclier »

@Composable
fun ShieldScreen(container: AppContainer, onSettings: () -> Unit, onLexicon: () -> Unit, onEmoji: () -> Unit, onLinkDevice: () -> Unit = {}) {
    var report by remember { mutableStateOf<ProtocolSelfTest.Report?>(null) }
    var running by remember { mutableStateOf(false) }
    var fingerprint by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val account by container.account.state.collectAsStateWithLifecycle()
    val mine by container.deviceStore.mine.collectAsStateWithLifecycle()
    val checkedAt = mine?.checkedAt ?: 0L
    val constatSauvegarde = constatSauvegarde(container)
    val nothing = if (constatSauvegarde?.ok == false) stringResource(R.string.sauv_bouclier_verifier) else stringResource(R.string.b3_rien_a_faire)
    val heroDetail = if (checkedAt > 0L) {
        val ago = android.text.format.DateUtils.getRelativeTimeSpanString(checkedAt, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS).toString()
        stringResource(R.string.b3_dernier_controle, ago) + " " + nothing
    } else nothing
    ShieldView(
        heroTitle = stringResource(R.string.b3_tout_est_scelle),
        heroDetail = heroDetail,
        checks = listOfNotNull(
            ConstatUi(stringResource(R.string.b3_chiffrement_bout_en_bout), "Signal"),
            ConstatUi(stringResource(R.string.captures_enregistrement_bloques)),
            ConstatUi(stringResource(R.string.b3_verrouillage_sortie)),
            ConstatUi(if (account.biometricEnabled) stringResource(R.string.b3_code_empreinte) else stringResource(R.string.b3_code_seul)),
            ConstatUi(stringResource(R.string.cle_materielle), if (KeystoreVault.isStrongBoxBacked) "StrongBox" else "TEE"),
            ConstatUi(stringResource(R.string.b3_efface_24h), stringResource(R.string.b3_partout), clock = true),
            constatSauvegarde,
        ),
        devices = { DevicesCard(container, onLink = onLinkDevice) },
        extra = {
            TitreSection(stringResource(R.string.verifications))
            GlassCard(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.mon_empreinte_securite), style = TType.T15)
                Text(
                    fingerprint ?: stringResource(R.string.comparer_face_face_avec_contacts),
                    style = TType.T13.copy(color = if (fingerprint != null) TColors.Lueur else TColors.Texte2),
                    modifier = Modifier.padding(top = 3.dp),
                )
                Spacer(Modifier.height(Fib.S13))
                GhostButton(stringResource(R.string.afficher_mon_empreinte), Modifier.fillMaxWidth(), height = 48.dp) {
                    scope.launch {
                        fingerprint = withContext(Dispatchers.Default) {
                            runCatching { container.crypto.ensureIdentity(); container.crypto.fingerprint() }.getOrElse { Tr.s(R.string.indisponible) }
                        }
                    }
                }
            }
            Spacer(Modifier.height(Fib.S13))
            GlassCard(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.auto_test_chiffrement), style = TType.T15)
                Text(stringResource(R.string.session_pqxdh_double_ratchet_aes), style = TType.T13, modifier = Modifier.padding(top = 3.dp))
                report?.let { r ->
                    Spacer(Modifier.height(Fib.S8))
                    r.lines.forEach { Text("• $it", style = TType.Aide.copy(color = if (r.ok) TColors.Lueur else TColors.DangerVif)) }
                }
                Spacer(Modifier.height(Fib.S13))
                GhostButton(if (running) stringResource(R.string.test_cours) else stringResource(R.string.lancer_auto_test), Modifier.fillMaxWidth(), enabled = !running, height = 48.dp) {
                    running = true
                    scope.launch {
                        report = withContext(Dispatchers.Default) { ProtocolSelfTest.run() }
                        running = false
                    }
                }
            }
            TitreSection(stringResource(R.string.outils))
            CarteListe {
                OutilLigne(stringResource(R.string.dictionnaire_ecriture_abregee), onLexicon)
                Sep()
                OutilLigne(stringResource(R.string.emojis_luciole), onEmoji)
                Sep()
                OutilLigne(stringResource(R.string.reglages), onSettings)
            }
        },
    )
}
