package com.spiritua.tessera.ui.fleurs

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.spiritua.tessera.R
import com.spiritua.tessera.fleurs.Accord
import com.spiritua.tessera.fleurs.CommentaireVu
import com.spiritua.tessera.fleurs.FleurVue
import com.spiritua.tessera.fleurs.ReglesFleurs
import com.spiritua.tessera.ui.components.LField
import com.spiritua.tessera.ui.components.LueurButton
import com.spiritua.tessera.ui.components.RoundIconButton
import com.spiritua.tessera.ui.components.TIcon
import com.spiritua.tessera.ui.components.TIcons
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import com.spiritua.tessera.ui.theme.motionAllowed

class ActionsChamp(
    val fermer: () -> Unit, val vue: (String, List<String>) -> Unit, val poser: (String?) -> Unit,
    val montrer: (FleurVue) -> Unit, val refuser: (FleurVue) -> Unit, val remettrePrivee: (FleurVue) -> Unit, val luciole: (FleurVue) -> Unit,
    val commenter: (FleurVue, String, String?) -> Unit, val effacer: (FleurVue, String) -> Unit, val signaler: (FleurVue, String) -> Unit,
    /** Tirer l'écran vers le bas depuis le haut : décalage en pixels, puis lâcher. */
    val tirer: (Float) -> Unit = {}, val lacher: (Float) -> Unit = {},
)

private const val BULLE = "M4 6.5A2.5 2.5 0 0 1 6.5 4h11A2.5 2.5 0 0 1 20 6.5v7a2.5 2.5 0 0 1-2.5 2.5H10l-4.5 4v-4A2.5 2.5 0 0 1 4 13.5z"
private const val FLECHE = "M12 19V5M6 11l6-6l6 6"

/** « Léa et toi », « Toi, pour Léa », « Hugo et Inès ». */
@Composable
fun nomFleur(f: FleurVue, contact: String): String {
    val autres = f.gens.filterNot { it.moi }.map { it.nom }
    return when {
        f.seule -> stringResource(R.string.fl_toi_pour, contact)
        f.gens.any { it.moi } -> stringResource(R.string.fl_et_toi, autres.firstOrNull().orEmpty())
        autres.size > 1 -> stringResource(R.string.fl_et, autres[0], autres[1])
        else -> autres.firstOrNull().orEmpty()
    }
}

/**
 * Le Champ de fleurs : une fleur par écran, on glisse vers le haut pour la suivante. [actif] : entièrement levé (rien ne
 * joue pendant qu'on le tire). L'ordre est figé à l'ouverture : une fleur ne change pas de place sous le doigt.
 */
@Composable
fun ChampDeFleurs(fleurs: List<FleurVue>, actif: Boolean, depart: String?, now: Long, noms: (String) -> String, a: ActionsChamp, videTexte: String? = null, pageInitiale: Int = -1) {
    val ordre = remember { fleurs.map { it.id }.toMutableList() }
    fleurs.forEach { if (it.id !in ordre) ordre.add(it.id) }
    val liste = ordre.mapNotNull { id -> fleurs.firstOrNull { it.id == id } }
    val pages = rememberPagerState(if (pageInitiale >= 0) pageInitiale else liste.indexOfFirst { it.id == depart }.coerceAtLeast(0)) { liste.size + 1 }
    val vitrine = LocalVitrine.current
    var ouverts by remember { mutableStateOf<String?>(null) }
    val commentaires = if (vitrine?.commentaires == true) liste.firstOrNull()?.id else ouverts
    LaunchedEffect(pages.currentPage, actif, liste.size) {
        if (actif) liste.getOrNull(pages.currentPage)?.let { f -> a.vue(f.id, listOfNotNull(f.id, liste.getOrNull(pages.currentPage + 1)?.id)) }
    }
    BackHandler(actif && vitrine == null) { if (ouverts != null) ouverts = null else a.fermer() }
    // En haut de la première fleur, continuer à tirer vers le bas referme le Champ.
    val tirage = remember(a) {
        object : NestedScrollConnection {
            var tire = 0f
            var tenue = false
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (tire <= 0f || available.y >= 0f) return Offset.Zero
                val pris = maxOf(available.y, -tire)
                tire += pris; a.tirer(pris)
                return Offset(0f, pris)
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
                tenue = true
                tire += available.y; a.tirer(available.y)
                return Offset(0f, available.y)
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (!tenue) return Velocity.Zero
                tenue = false; tire = 0f; a.lacher(available.y)
                return available
            }
        }
    }
    Box(Modifier.fillMaxSize().background(Color(0xFF03060D)).nestedScroll(tirage)) {
        VerticalPager(pages, Modifier.fillMaxSize(), key = { liste.getOrNull(it)?.id ?: "fin" }) { page ->
            val f = liste.getOrNull(page)
            if (f == null) FinDuChamp(liste.isEmpty(), videTexte) { a.poser(null) }
            else PageFleur(f, noms(f.contact), actif && page == pages.settledPage, commentaires == f.id, now, a) { ouverts = f.id }
        }
        val poignee = rememberDraggableState { a.tirer(it) }
        Row(
            Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xD003060D), Color.Transparent)))
                .draggable(poignee, Orientation.Vertical, onDragStopped = { a.lacher(it) })
                .statusBarsPadding().padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.fl_champ), style = TType.T26, modifier = Modifier.weight(1f))
            RoundIconButton(TIcons.Close, stringResource(R.string.fl_fermer_champ), onClick = a.fermer)
        }
        Box(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 8.dp).size(44.dp, 5.dp).clip(CircleShape).background(Color(0x70FFFFFF)))
        fleurs.firstOrNull { it.id == commentaires }?.let { f -> Commentaires(f, now, a) { ouverts = null } }
    }
}

@Composable
private fun FinDuChamp(vide: Boolean, texte: String?, poser: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 420.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            FleurDoree(Modifier.size(96.dp), ouverture = { 0.5f })
            Text(stringResource(if (vide) R.string.fl_aucune else R.string.fl_tout_vu), style = TType.T33, textAlign = TextAlign.Center)
            Text(texte ?: stringResource(R.string.fl_tout_vu_texte), style = TType.T16, textAlign = TextAlign.Center)
            if (texte == null) LueurButton(stringResource(R.string.fl_poser_un), Modifier.fillMaxWidth(), onClick = poser)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PageFleur(f: FleurVue, contact: String, joue: Boolean, commente: Boolean, now: Long, a: ActionsChamp, onCommenter: () -> Unit) {
    var n by remember(f.id) { mutableIntStateOf(0) }
    var tenu by remember { mutableStateOf(false) }
    val i = (LocalVitrine.current?.petale ?: n) % f.petales.size
    val p = f.petales[i]
    fun aller(d: Int) { n = Math.floorMod(n + d, f.petales.size) }
    val suivant = stringResource(R.string.fl_petale_suivant)
    var vol by remember { mutableIntStateOf(0) }
    Box(Modifier.fillMaxSize()) {
        if (joue) MontrerPetale(p.petale, pause = tenu || commente, Modifier.fillMaxSize(), son = true) { aller(1) }
        Box(
            Modifier.fillMaxSize().semantics(mergeDescendants = true) { contentDescription = suivant; onClick { aller(1); true } }.pointerInput(f.id) {
                detectTapGestures(
                    onLongPress = { tenu = true },
                    onPress = { tryAwaitRelease(); tenu = false },
                    onTap = { aller(if (it.x < size.width * 0.35f) -1 else 1) },
                )
            },
        )
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.62f).background(Brush.verticalGradient(0f to Color.Transparent, 0.45f to Color(0xB803060D), 1f to Color(0xF503060D))))
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(start = 16.dp, end = 12.dp, bottom = 22.dp),
            verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    stringResource(if (f.publique) R.string.fl_publique_fane else R.string.fl_entre_vous_fane, dureeRestante(f.fane - now)),
                    style = TType.T13.copy(color = TColors.Texte2),
                )
                Text(nomFleur(f, contact), style = TType.T33, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val qui = if (p.deMoi) stringResource(R.string.fl_toi) else p.nom
                Text(if (p.petale.texte.isBlank()) qui else stringResource(R.string.fl_qui_quoi, qui, p.petale.texte), style = TType.T16.copy(color = TColors.Texte), maxLines = 3, overflow = TextOverflow.Ellipsis)
                if (f.accord == Accord.ATTENTE_MOI) Text(stringResource(R.string.fl_demande, contact), style = TType.T13.copy(color = TColors.Or), modifier = Modifier.padding(top = 4.dp))
                if (f.accord == Accord.ATTENTE_LUI) Text(stringResource(R.string.fl_attente_court, contact), style = TType.T13.copy(color = TColors.Or), modifier = Modifier.padding(top = 4.dp))
                FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (f.accord == Accord.ATTENTE_MOI) {
                        Puce(stringResource(R.string.fl_dire_oui), true) { a.montrer(f) }
                        Puce(stringResource(R.string.fl_garder), false) { a.refuser(f) }
                    } else {
                        Puce(stringResource(R.string.fl_repondre_petale), true) { a.poser(f.contact) }
                        if (f.decide && f.accord == Accord.AUCUN) Puce(stringResource(R.string.fl_la_montrer), false) { a.montrer(f) }
                        if (f.decide && f.accord == Accord.PUBLIQUE) Puce(stringResource(R.string.fl_remettre_prive), false) { a.remettrePrivee(f) }
                        if (f.accord == Accord.ATTENTE_LUI) Puce(stringResource(R.string.fl_annuler_demande), false) { a.remettrePrivee(f) }
                    }
                }
            }
            Column(Modifier.width(104.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val dire = pluralStringResource(if (f.maLuciole) R.plurals.fl_reprendre_luciole else R.plurals.fl_poser_luciole, f.lucioles, f.lucioles)
                Reaction(dire, if (f.lucioles > 0) "${f.lucioles}" else "", f.maLuciole, onClick = { if (!f.maLuciole) vol++; a.luciole(f) }) { IconeLuciole(f.maLuciole, Modifier.size(34.dp)) }
                Reaction(pluralStringResource(R.plurals.fl_commentaires, f.nombreCommentaires, f.nombreCommentaires), if (f.nombreCommentaires > 0) "${f.nombreCommentaires}" else "", null, onClick = onCommenter) {
                    TIcon(BULLE, tint = TColors.Texte, size = 32.dp)
                }
                val vignettes = rememberVignettes(f.petales)
                GrandAnneau(f.petales.map { PlaceAnneau(vignettes[it.petale.fichier], it.deMoi, it.nom, it.animal, "") }, Modifier.fillMaxWidth(), surligne = i, badges = false) {
                    f.gens.firstOrNull { !it.moi }?.let { PortraitFleur(it.nom, it.animal, 34.dp) } ?: f.gens.first().let { PortraitFleur(it.nom, it.animal, 34.dp) }
                }
            }
        }
        VolLuciole(vol)
    }
}

/** La luciole quitte le bouton, traverse l'image et s'éteint. */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.VolLuciole(numero: Int) {
    if (numero == 0 || !motionAllowed()) return
    val t = remember(numero) { Animatable(0f) }
    LaunchedEffect(numero) { t.animateTo(1f, tween(1_500)) }
    BoxWithConstraints(Modifier.matchParentSize()) {
        val l = with(LocalDensity.current) { maxWidth.toPx() }
        val h = with(LocalDensity.current) { maxHeight.toPx() }
        if (t.value < 1f) IconeLuciole(
            true,
            Modifier.align(Alignment.BottomEnd).padding(end = 36.dp, bottom = 270.dp).size(46.dp).graphicsLayer {
                val x = t.value
                // Quatre points de passage : montée, virage, montée, disparition.
                fun entre(a: Float, b: Float, c: Float, d: Float) = when {
                    x < 0.35f -> a + (b - a) * x / 0.35f
                    x < 0.70f -> b + (c - b) * (x - 0.35f) / 0.35f
                    else -> c + (d - c) * (x - 0.70f) / 0.30f
                }
                translationX = -l * 0.42f * entre(0f, 0.3f, 0.9f, 1.1f)
                translationY = -h * 0.30f * entre(0f, 0.7f, 0.5f, 1.2f)
                rotationZ = entre(0f, -24f, 12f, -10f)
                scaleX = entre(1f, 1.5f, 1.7f, 0.7f); scaleY = scaleX
                alpha = entre(1f, 1f, 1f, 0f)
            },
        )
    }
}

@Composable
private fun Reaction(description: String, nombre: String, pose: Boolean?, onClick: () -> Unit, icone: @Composable () -> Unit) {
    Column(
        Modifier.size(64.dp).clip(RoundedCornerShape(20.dp)).clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description; if (pose != null) toggleableState = ToggleableState(pose) },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        icone()
        if (nombre.isNotEmpty()) Text(nombre, style = TType.T13.copy(fontWeight = FontWeight.SemiBold, color = if (pose == true) TColors.Lueur else TColors.Texte))
    }
}

@Composable
private fun Puce(texte: String, pleine: Boolean, onClick: () -> Unit) {
    val f = RoundedCornerShape(24.dp)
    Box(
        Modifier.heightIn(min = 48.dp).clip(f).background(if (pleine) TColors.Lueur else Color(0xD6090F1D)).border(1.dp, if (pleine) Color.Transparent else Color(0x3DD6E0F0), f)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 18.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) { Text(texte, style = TType.T15.copy(color = if (pleine) TColors.Encre else TColors.Texte), textAlign = TextAlign.Center) }
}

@Composable
internal fun Commentaires(f: FleurVue, now: Long, a: ActionsChamp, onFermer: () -> Unit) {
    var reponse by remember { mutableStateOf<CommentaireVu?>(null) }
    var texte by remember { mutableStateOf("") }
    val fond = remember { MutableInteractionSource() }
    val carte = remember { MutableInteractionSource() }
    fun envoyer() {
        if (texte.isBlank()) return
        a.commenter(f, texte, reponse?.c?.id)
        texte = ""; reponse = null
    }
    Box(Modifier.fillMaxSize().background(Color(0x9003060D)).clickable(fond, null, onClick = onFermer), contentAlignment = Alignment.BottomCenter) {
        val forme = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
        Column(
            Modifier.widthIn(max = 720.dp).fillMaxWidth().fillMaxHeight(0.68f).clip(forme).background(Color(0xFF0B1220)).border(1.dp, TColors.FiletVerre, forme)
                .clickable(carte, null) {}.navigationBarsPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (f.nombreCommentaires == 0) stringResource(R.string.fl_commentaires_titre) else pluralStringResource(R.plurals.fl_commentaires, f.nombreCommentaires, f.nombreCommentaires), style = TType.T26)
                    Text(stringResource(if (f.publique) R.string.fl_vus_par_tous else R.string.fl_vus_par_deux), style = TType.T13.copy(color = TColors.Texte2))
                }
                RoundIconButton(TIcons.Close, stringResource(R.string.fl_fermer_commentaires), onClick = onFermer)
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (f.commentaires.isEmpty()) item { Text(stringResource(R.string.fl_premier_commentaire), style = TType.T16, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 48.dp)) }
                f.commentaires.forEach { fil ->
                    item(key = fil.tete.c.id) { LigneCommentaire(f, fil.tete, false, now, { reponse = fil.tete }, a) }
                    items(fil.reponses, key = { it.c.id }) { r -> LigneCommentaire(f, r, true, now, { reponse = r }, a) }
                }
            }
            reponse?.let { r ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (r.deMoi) stringResource(R.string.fl_reponse_moi) else stringResource(R.string.fl_reponse_a, "@${r.c.nom}"), style = TType.T13.copy(color = TColors.Or), modifier = Modifier.weight(1f))
                    Lien(stringResource(R.string.annuler)) { reponse = null }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                LField(
                    texte, { texte = it }, Modifier.weight(1f), placeholder = stringResource(if (reponse == null) R.string.fl_ajoute_commentaire else R.string.fl_ta_reponse),
                    maxLength = ReglesFleurs.COMMENTAIRE_MAX, imeAction = ImeAction.Send, keyboardActions = KeyboardActions(onSend = { envoyer() }),
                )
                Box(Modifier.size(50.dp).clip(CircleShape).background(TColors.Lueur), contentAlignment = Alignment.Center) {
                    RoundIconButton(FLECHE, stringResource(R.string.fl_envoyer), tint = TColors.Encre) { envoyer() }
                }
            }
        }
    }
}

@Composable
private fun LigneCommentaire(f: FleurVue, v: CommentaireVu, reponse: Boolean, now: Long, onRepondre: () -> Unit, a: ActionsChamp) {
    val c = v.c
    Row(Modifier.fillMaxWidth().padding(start = if (reponse) 44.dp else 0.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PortraitFleur(c.nom, c.animal, 36.dp)
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (v.deMoi) stringResource(R.string.fl_toi) else "@${c.nom}", style = TType.T13.copy(color = TColors.Texte, fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Text(if (now - c.at < 60_000) stringResource(R.string.fl_a_l_instant) else dureeRestante(now - c.at - 59_999), style = TType.T13)
                if (f.publique && c.prive) Text(stringResource(R.string.fl_entre_vous_deux), style = TType.T13.copy(color = TColors.Or))
                if (v.signale) Text(stringResource(R.string.fl_signale), style = TType.T13.copy(color = TColors.Or))
            }
            Text(if (c.efface) stringResource(R.string.fl_commentaire_efface) else c.texte, style = TType.T16.copy(color = if (c.efface) TColors.Texte2 else TColors.Texte, fontStyle = if (c.efface) FontStyle.Italic else FontStyle.Normal))
            if (!c.efface) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Lien(stringResource(R.string.fl_repondre), onRepondre)
                if (v.effacable) Lien(stringResource(R.string.fl_effacer)) { a.effacer(f, c.id) }
                if (!v.deMoi) Lien(stringResource(R.string.fl_signaler)) { a.signaler(f, c.id) }
            }
        }
    }
}

@Composable
private fun Lien(texte: String, onClick: () -> Unit) = Box(Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick).padding(end = 8.dp), contentAlignment = Alignment.CenterStart) {
    Text(texte, style = TType.T13.copy(fontWeight = FontWeight.SemiBold, color = TColors.Texte2))
}
