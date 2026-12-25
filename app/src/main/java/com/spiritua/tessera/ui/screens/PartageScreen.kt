package com.spiritua.tessera.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spiritua.tessera.R
import com.spiritua.tessera.circles.Circle
import com.spiritua.tessera.data.Contact
import com.spiritua.tessera.di.AppContainer
import com.spiritua.tessera.domain.ReadMode
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.messaging.Fonctions
import com.spiritua.tessera.partage.Destination
import com.spiritua.tessera.partage.PartageEntrant
import com.spiritua.tessera.transport.firebase.FirebaseErrors
import com.spiritua.tessera.ui.components.Avatar
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.GhostButton
import com.spiritua.tessera.ui.components.GlassCard
import com.spiritua.tessera.ui.components.LueurButton
import com.spiritua.tessera.ui.components.TIcon
import com.spiritua.tessera.ui.components.TIcons
import com.spiritua.tessera.ui.components.Toits
import com.spiritua.tessera.ui.nuit.EnTeteRetour
import com.spiritua.tessera.ui.nuit.MargeCarte
import com.spiritua.tessera.ui.nuit.MessageEtat
import com.spiritua.tessera.ui.theme.Ambiance
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import kotlinx.coroutines.launch

// ============================================================ Partager vers Luzelle depuis une autre appli

/** Proche ou Cercle proposé. [allumee] : un message de lui attend, comme partout ailleurs. */
class DestinataireUi(val destination: Destination, val nom: String, val couleur: Color, val allumee: Boolean = false)

sealed interface EtapePartage {
    data object Chargement : EtapePartage
    data object Choix : EtapePartage
    class Envoi(val faits: Int, val total: Int) : EtapePartage
    /** [echecs] : une ligne par envoi manqué. */
    class Fini(val envoyes: Int, val total: Int, val echecs: List<String>) : EtapePartage
    class Impossible(val texte: String) : EtapePartage
}

@Composable
fun PartageScreen(container: AppContainer, onBack: () -> Unit) {
    val numero by container.partage.numero.collectAsStateWithLifecycle()
    val contacts by container.vault.contacts.collectAsStateWithLifecycle()
    val liens by container.vault.links.collectAsStateWithLifecycle()
    val cercles by container.circles.store.circles.collectAsStateWithLifecycle()
    var etape by remember { mutableStateOf<EtapePartage>(EtapePartage.Chargement) }
    var contenu by remember { mutableStateOf<PartageEntrant.Contenu?>(null) }
    val apercus = remember { mutableStateMapOf<Int, Bitmap>() }
    val choisis = remember { mutableStateListOf<Destination>() }
    var mode by remember { mutableStateOf(ReadMode.MURMURE) }
    val scope = rememberCoroutineScope()
    val view = LocalView.current

    LaunchedEffect(numero) {
        if (!container.partage.disponible.value) {
            // Rien n'attend (retour arrière, recréation) : l'écran n'a rien à montrer.
            if (contenu == null) etape = EtapePartage.Impossible(Tr.s(R.string.partage_expire))
            return@LaunchedEffect
        }
        apercus.clear()
        choisis.clear()
        etape = EtapePartage.Chargement
        container.partage.contenu().fold(
            { c ->
                contenu = c
                etape = if (c.elements.isEmpty()) EtapePartage.Impossible(Tr.s(R.string.partage_refuse)) else EtapePartage.Choix
                c.elements.forEachIndexed { i, e -> if (e.type == PartageEntrant.Type.PHOTO) container.partage.apercu(i)?.let { apercus[i] = it } }
            },
            { etape = EtapePartage.Impossible(FirebaseErrors.safe(it, Tr.s(R.string.partage_refuse))) },
        )
    }
    val envoi = etape is EtapePartage.Envoi
    // Un écran qui s'éteint verrouille l'appli et arrêterait l'envoi.
    DisposableEffect(envoi) { view.keepScreenOn = envoi; onDispose { view.keepScreenOn = false } }
    fun quitter() { container.partage.oublier(); onBack() }
    BackHandler { if (!envoi) quitter() }

    val destinataires = remember(contacts, liens, cercles) {
        contacts.filter { it.status == Contact.ACTIVE && !it.blocked && !it.keyChanged && it.ak != null }.map { c ->
            val lien = liens.firstOrNull { it.id == c.uid }
            DestinataireUi(Destination.Contact(c.uid), "@${c.handle}", Color(lien?.color ?: 0xFF5E6E85), allumee = (lien?.badge ?: 0) > 0)
        } + (if (container.devices.isLinked) emptyList() else cercles.filter { it.status == Circle.ACTIVE }.map { DestinataireUi(Destination.Cercle(it.id), it.name, teinteCercle(it.id)) })
    }
    fun nomDe(d: Destination) = destinataires.firstOrNull { it.destination == d }?.nom ?: Tr.s(R.string.contact)
    val anciens = remember(contacts, cercles, choisis.toList(), contenu) {
        if (contenu?.elements.orEmpty().all { it.type == PartageEntrant.Type.TEXTE }) emptyList()
        else choisis.filterIsInstance<Destination.Cercle>().flatMap { container.circles.pasAJour(it.id, Fonctions.CONTENUS_CERCLE) }.distinct()
    }
    PartageView(
        etape = etape, elements = contenu?.elements.orEmpty(), refuses = contenu?.refuses ?: 0, apercus = apercus,
        destinataires = destinataires, choisis = choisis.toSet(), mode = mode,
        onBack = { if (!envoi) quitter() },
        onChoisir = { d -> if (d in choisis) choisis.remove(d) else if (choisis.size < PartageEntrant.MAX_DESTINATIONS) choisis.add(d) },
        onMode = { mode = it },
        onEnvoyer = {
            val elements = contenu?.elements.orEmpty()
            val vers = choisis.filter { d -> destinataires.any { it.destination == d } }
            if (vers.isNotEmpty() && !envoi) {
                val total = elements.size * vers.size
                etape = EtapePartage.Envoi(0, total)
                scope.launch {
                    etape = container.partage.envoyer(vers, mode) { n, t -> etape = EtapePartage.Envoi(n, t) }.fold(
                        { b ->
                            Ambiance.soft(view)
                            EtapePartage.Fini(b.envoyes, total, b.echecs.map { e -> Tr.s(R.string.partage_echec_ligne, nomElement(elements.getOrNull(e.index)), nomDe(e.destination), FirebaseErrors.safe(e.cause, Tr.s(R.string.envoi_impossible))) })
                        },
                        { EtapePartage.Impossible(FirebaseErrors.safe(it, Tr.s(R.string.envoi_impossible))) },
                    )
                }
            }
        },
        onTerminer = { quitter() },
        anciens = anciens,
    )
}

private fun nomElement(e: PartageEntrant.Element?): String = when (e?.type) {
    null -> Tr.s(R.string.fichier)
    PartageEntrant.Type.TEXTE -> Tr.s(R.string.texte)
    PartageEntrant.Type.PHOTO -> e.nom ?: Tr.s(R.string.photo)
    PartageEntrant.Type.VIDEO -> e.nom ?: Tr.s(R.string.video)
    PartageEntrant.Type.FICHIER -> e.nom ?: Tr.s(R.string.fichier)
}

/** Écran sans dépendance (captures). */
@Composable
fun PartageView(
    etape: EtapePartage,
    elements: List<PartageEntrant.Element>,
    refuses: Int,
    apercus: Map<Int, Bitmap>,
    destinataires: List<DestinataireUi>,
    choisis: Set<Destination>,
    mode: ReadMode,
    onBack: () -> Unit,
    onChoisir: (Destination) -> Unit,
    onMode: (ReadMode) -> Unit,
    onEnvoyer: () -> Unit,
    onTerminer: () -> Unit,
    /** Membres des Cercles choisis dont l'appli est peut-être trop ancienne pour ces éléments. */
    anciens: List<String> = emptyList(),
) {
    val seul = elements.singleOrNull()?.type
    val titre = when (seul) {
        PartageEntrant.Type.PHOTO -> stringResource(R.string.partage_titre_photo)
        PartageEntrant.Type.VIDEO -> stringResource(R.string.partage_titre_video)
        PartageEntrant.Type.FICHIER -> stringResource(R.string.partage_titre_fichier)
        PartageEntrant.Type.TEXTE -> stringResource(R.string.partage_titre_texte)
        null -> if (elements.isEmpty()) stringResource(R.string.partager) else stringResource(R.string.partage_titre_plusieurs, elements.size)
    }
    val galerie = elements.isNotEmpty() && elements.all { it.type == PartageEntrant.Type.PHOTO || it.type == PartageEntrant.Type.VIDEO }
    Backdrop(toits = Toits.Conversation, lune = false) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val hautApercu = (maxHeight * 0.24f).coerceIn(96.dp, 230.dp)
            Column(Modifier.fillMaxSize().navigationBarsPadding()) {
                EnTeteRetour(titre, stringResource(if (galerie) R.string.partage_sous_titre_galerie else R.string.partage_sous_titre), onBack = onBack)
                when (etape) {
                    EtapePartage.Chargement -> MessageEtat(stringResource(R.string.chargement), modifier = Modifier.padding(horizontal = MargeCarte, vertical = 13.dp))
                    is EtapePartage.Impossible -> Bilan(etape.texte, emptyList(), onTerminer)
                    is EtapePartage.Fini -> Bilan(
                        if (etape.echecs.isEmpty()) stringResource(R.string.partage_fini) else stringResource(R.string.partage_fini_partiel, etape.envoyes, etape.total),
                        etape.echecs, onTerminer,
                    )
                    EtapePartage.Choix, is EtapePartage.Envoi -> {
                        val libre = etape is EtapePartage.Choix
                        LazyColumn(
                            Modifier.weight(1f).fillMaxWidth(),
                            contentPadding = PaddingValues(start = MargeCarte, end = MargeCarte, top = 13.dp, bottom = 13.dp),
                        ) {
                            item(key = "apercu") { Apercu(elements, apercus, hautApercu) }
                            if (refuses > 0) item(key = "refuses") { MessageEtat(stringResource(R.string.partage_refuses, refuses)) }
                            if (destinataires.isEmpty()) item(key = "personne") {
                                GlassCard(Modifier.padding(top = 10.dp).fillMaxWidth()) { Text(stringResource(R.string.partage_personne), style = TType.Body) }
                            }
                            // Une seule carte de verre, dessinée ligne par ligne : la liste reste légère avec beaucoup de proches.
                            itemsIndexed(destinataires, key = { _, d -> d.destination.toString() }) { i, d ->
                                LigneDestinataire(d, d.destination in choisis, libre, i == 0, i == destinataires.lastIndex) { onChoisir(d.destination) }
                            }
                        }
                        Column(Modifier.padding(start = MargeCarte, end = MargeCarte, bottom = 13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (etape is EtapePartage.Envoi) Progression(etape)
                            else {
                                ChoixMode(mode, onMode)
                                if (anciens.isNotEmpty()) AvertissementVersion(stringResource(R.string.version_ancienne_cercle, anciens.joinToString(", ")), Modifier)
                                LueurButton(
                                    if (choisis.isEmpty()) stringResource(R.string.partage_choisir) else stringResource(R.string.partage_envoyer, choisis.size),
                                    Modifier.fillMaxWidth(), enabled = choisis.isNotEmpty(), onClick = onEnvoyer,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Apercu(elements: List<PartageEntrant.Element>, apercus: Map<Int, Bitmap>, haut: Dp) {
    val forme = RoundedCornerShape(20.dp)
    val seul = elements.singleOrNull()
    when {
        seul == null -> Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            elements.forEachIndexed { i, e -> Vignette(e, apercus[i], Modifier.size(112.dp).clip(forme)) }
        }
        seul.type == PartageEntrant.Type.TEXTE -> GlassCard(Modifier.fillMaxWidth()) {
            Text(seul.texte.orEmpty(), style = TType.T16, maxLines = 5, overflow = TextOverflow.Ellipsis)
        }
        else -> Vignette(seul, apercus[0], Modifier.fillMaxWidth().height(if (seul.type == PartageEntrant.Type.PHOTO) haut else 112.dp).clip(forme))
    }
}

@Composable
private fun Vignette(e: PartageEntrant.Element, image: Bitmap?, modifier: Modifier) {
    if (image != null) {
        Image(image.asImageBitmap(), stringResource(R.string.photo), modifier, contentScale = ContentScale.Crop)
        return
    }
    val (icone, nom) = when (e.type) {
        PartageEntrant.Type.TEXTE -> TIcons.Book to e.texte.orEmpty()
        PartageEntrant.Type.PHOTO -> TIcons.Image to (e.nom ?: stringResource(R.string.photo))
        PartageEntrant.Type.VIDEO -> TIcons.Play to (e.nom ?: stringResource(R.string.video))
        PartageEntrant.Type.FICHIER -> TIcons.File to (e.nom ?: stringResource(R.string.fichier))
    }
    Column(
        modifier.background(Color(0xD10B1120)).border(1.dp, TColors.FiletVerre, RoundedCornerShape(20.dp)).padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        TIcon(icone, tint = TColors.Or2, size = 26.dp)
        Text(nom, style = TType.T13, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

@Composable
private fun LigneDestinataire(d: DestinataireUi, choisi: Boolean, libre: Boolean, premier: Boolean, dernier: Boolean, onClick: () -> Unit) {
    val h = if (premier) 20.dp else 0.dp
    val b = if (dernier) 20.dp else 0.dp
    Box(
        Modifier.padding(top = if (premier) 10.dp else 0.dp).fillMaxWidth()
            .clip(RoundedCornerShape(topStart = h, topEnd = h, bottomStart = b, bottomEnd = b)).background(Color(0xD1090F1D))
            .padding(start = 6.dp, end = 6.dp, top = if (premier) 6.dp else 0.dp, bottom = if (dernier) 6.dp else 0.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 60.dp).clip(RoundedCornerShape(16.dp)).background(if (choisi) TColors.Lueur.copy(alpha = 0.13f) else Color.Transparent)
                .toggleable(choisi, enabled = libre, role = Role.Checkbox) { onClick() }.padding(horizontal = 12.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Même animal que dans l'en-tête et la liste des Cercles ; 50 dp = hauteur du cadre d'un Avatar de 44 dp.
            if (d.destination is Destination.Cercle) Box(Modifier.size(44.dp).wrapContentSize(unbounded = true)) { PortraitCercle(d.destination.id, d.nom, 50.dp, d.allumee) }
            else Avatar(d.nom.removePrefix("@"), d.couleur, size = 44.dp, allumee = d.allumee)
            Text(d.nom, style = TType.T16, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Box(
                Modifier.size(24.dp).clip(CircleShape).background(if (choisi) TColors.Lueur else Color.Transparent)
                    .border(1.5.dp, if (choisi) TColors.Lueur else TColors.Zinc2, CircleShape),
                contentAlignment = Alignment.Center,
            ) { if (choisi) TIcon(TIcons.Check, tint = TColors.Encre, size = 15.dp, stroke = 2.4f) }
        }
    }
}

/** Durée de lecture : les trois modes côte à côte. */
@Composable
private fun ChoixMode(mode: ReadMode, onMode: (ReadMode) -> Unit) {
    val forme = RoundedCornerShape(24.dp)
    Row(
        Modifier.fillMaxWidth().clip(forme).background(Color(0xE0090F1D)).border(1.dp, TColors.FiletVerre, forme).padding(4.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for (m in ReadMode.entries) Column(
            Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(20.dp)).background(if (m == mode) TColors.Nuit3 else Color.Transparent)
                .selectable(m == mode, role = Role.RadioButton) { onMode(m) }.padding(vertical = 5.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            Text(m.localLabel, style = TType.Label.copy(color = if (m == mode) TColors.Ivoire else TColors.Texte2), maxLines = 1)
            Text(m.localDetail, style = TType.T13.copy(color = if (m == mode) TColors.Or2 else TColors.Texte2, shadow = null), maxLines = 1)
        }
    }
}

@Composable
private fun Progression(e: EtapePartage.Envoi) {
    GlassCard(Modifier.fillMaxWidth(), padding = 16.dp) {
        Text(stringResource(R.string.partage_progression, (e.faits + 1).coerceAtMost(e.total), e.total), style = TType.T15, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        val part = if (e.total == 0) 0f else e.faits / e.total.toFloat()
        Box(Modifier.padding(top = 10.dp).fillMaxWidth().height(5.dp).clip(CircleShape).background(TColors.Zinc2.copy(alpha = 0.22f)).drawBehind { drawRect(TColors.Lueur, size = Size(size.width * part, size.height)) })
        Text(stringResource(R.string.partage_rester), style = TType.T13.copy(shadow = null), modifier = Modifier.padding(top = 8.dp))
    }
}

/** Fin : ce qui est parti, et une ligne par envoi manqué. */
@Composable
private fun Bilan(titre: String, echecs: List<String>, onTerminer: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = MargeCarte, vertical = 21.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
        item(key = "bilan") {
            GlassCard(Modifier.fillMaxWidth(), reflet = true) {
                Text(titre, style = TType.T26, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                for (e in echecs) Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TIcon(TIcons.AlertCircle, tint = TColors.Or, size = 18.dp, modifier = Modifier.padding(top = 1.dp))
                    Text(e, style = TType.T13.copy(shadow = null))
                }
                if (echecs.isNotEmpty()) Text(stringResource(R.string.partage_reessayer), style = TType.T13.copy(shadow = null), modifier = Modifier.padding(top = 10.dp))
            }
        }
        item(key = "terminer") { GhostButton(stringResource(R.string.termine), Modifier.fillMaxWidth(), onClick = onTerminer) }
    }
}
