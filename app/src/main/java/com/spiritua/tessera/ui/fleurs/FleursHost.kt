package com.spiritua.tessera.ui.fleurs

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spiritua.tessera.R
import com.spiritua.tessera.data.Contact
import com.spiritua.tessera.di.AppContainer
import com.spiritua.tessera.fleurs.Accord
import com.spiritua.tessera.fleurs.PetaleVu
import com.spiritua.tessera.fleurs.ReglesFleurs
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.messaging.Fonctions
import com.spiritua.tessera.ui.components.RoundIconButton
import com.spiritua.tessera.ui.components.TIcon
import com.spiritua.tessera.ui.components.TIcons
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import com.spiritua.tessera.ui.theme.motionAllowed
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.max

/** Petite phrase en bas de l'écran, avec parfois une action (« Annuler »). */
class Dit(val texte: String, val action: String? = null, val faire: () -> Unit = {})

/** Ce qui est ouvert par-dessus l'appli : l'Anneau d'un contact, le Champ de fleurs, un pétale à poser, une image en grand. */
@Stable
class FleursUi(private val scope: CoroutineScope, private val prefs: android.content.SharedPreferences?) {
    var anneau by mutableStateOf<String?>(null)
    var origine by mutableStateOf<Rect?>(null)
    var composer by mutableStateOf<Set<String>?>(null)
    var grand by mutableStateOf<Pair<List<PetaleVu>, Boolean>?>(null)
    var dit by mutableStateOf<Dit?>(null)
    var depart by mutableStateOf<String?>(null)
    var hauteur by mutableIntStateOf(0)
    /** Hauteur de Champ levée, en pixels ; [hauteur] = plein écran. */
    var leve by mutableFloatStateOf(0f)
        private set
    var plein by mutableStateOf(false)
        private set
    var aide by mutableStateOf(prefs?.getBoolean(AIDE, true) ?: false)
        private set
    private var mouvement: Job? = null

    fun ouvrir(uid: String, depuis: Rect?) { origine = depuis; anneau = uid }

    /** Le doigt tire la fleur ([d] > 0 : vers le haut). */
    fun tirer(d: Float) {
        mouvement?.cancel()
        plein = false
        leve = (leve + d).coerceIn(0f, hauteur.toFloat())
    }

    fun lacher(vitesseHaut: Float, montait: Boolean) {
        val h = hauteur.toFloat()
        val rapide = vitesseHaut > 450f
        val monter = if (montait) leve > h * 0.2f || (rapide && leve > 30f) else !(h - leve > h * 0.12f || vitesseHaut < -450f)
        if (monter) monterTout() else baisser()
    }

    fun monterTout(fleur: String? = null) {
        if (fleur != null) depart = fleur
        aller(hauteur.toFloat()) {
            plein = true
            if (aide) { aide = false; prefs?.edit()?.putBoolean(AIDE, false)?.apply(); dit = Dit(Tr.s(R.string.fl_aide_champ)) }
        }
    }

    fun baisser() { plein = false; aller(0f) { depart = null } }

    fun finAide() { aide = false }

    private fun aller(cible: Float, fin: () -> Unit) {
        mouvement?.cancel()
        mouvement = scope.launch {
            animate(leve, cible, animationSpec = tween(360, easing = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f))) { v, _ -> leve = v }
            fin()
        }
    }

    private companion object { const val AIDE = "aide" }
}

@Composable
fun rememberFleursUi(): FleursUi {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    return remember { FleursUi(scope, context.getSharedPreferences("fleurs", Context.MODE_PRIVATE)) }
}

/** Heure qui avance doucement : comptes à rebours et éclosions. */
@Composable
fun rememberMaintenant(pas: Long = 15_000L): Long = produceState(System.currentTimeMillis()) {
    while (true) { delay(pas); value = System.currentTimeMillis() }
}.value

/** La fleur de la barre : tirée vers le haut, elle lève le Champ de fleurs ; une simple touche marche aussi. */
@Composable
fun FleurBarre(ui: FleursUi, nonVues: Int) {
    val marge = with(LocalDensity.current) { 34.dp.toPx() }
    val glisse = rememberDraggableState { d -> ui.tirer(-d) }
    val base = stringResource(R.string.fl_ouvrir_champ)
    val dire = if (nonVues > 0) pluralStringResource(R.plurals.fl_ouvrir_champ_n, nonVues, nonVues) else base
    Box(
        Modifier.size(76.dp).graphicsLayer { translationY = -max(0f, ui.leve - marge).coerceAtMost(ui.hauteur.toFloat()) }
            .draggable(glisse, Orientation.Vertical, onDragStarted = { ui.finAide() }, onDragStopped = { v -> ui.lacher(-v, montait = true) })
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) { ui.monterTout() }
            .semantics { contentDescription = dire },
    ) {
        FleurDoree(Modifier.fillMaxSize(), ouverture = { if (ui.hauteur == 0) 0f else ui.leve / (ui.hauteur * 0.35f) })
        if (nonVues > 0) Box(
            Modifier.align(Alignment.TopEnd).defaultMinSize(22.dp, 22.dp).clip(CircleShape).background(TColors.Lueur).border(2.dp, Color(0xFF0B1220), CircleShape).padding(horizontal = 6.dp),
            contentAlignment = Alignment.Center,
        ) { Text("$nonVues", style = TType.T13.copy(fontSize = 12.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, color = TColors.Encre)) }
    }
}

/** Tout ce qui s'ouvre par-dessus l'appli. [onSignaler] : signalement complet d'un de mes contacts. */
@Composable
fun FleursHost(container: AppContainer, ui: FleursUi, barreVisible: Boolean, onSignaler: (String) -> Unit) {
    val lie = container.devices.isLinked
    val moteur = container.fleurs
    val etat by moteur.etat.collectAsStateWithLifecycle()
    val contacts by container.vault.contacts.collectAsStateWithLifecycle()
    val now = rememberMaintenant()
    val medias = remember { MediasMoteur(moteur) }
    val scope = rememberCoroutineScope()
    val fleurs = remember(etat, contacts, now) { if (lie) emptyList() else moteur.champ() }

    // Une fleur qui éclôt s'annonce, sauf si son Anneau est déjà à l'écran (il la montre lui-même).
    val connues = remember { fleurs.filter { it.aMoi }.map { it.id }.toMutableSet() }
    var eclose by remember { mutableStateOf<String?>(null) }
    var ecartees by remember { mutableStateOf(emptySet<String>()) }
    val miennes = fleurs.filter { it.aMoi }
    LaunchedEffect(miennes.map { it.id }) {
        val neuve = miennes.firstOrNull { it.id !in connues }
        connues.addAll(miennes.map { it.id })
        if (neuve != null) {
            if (ui.anneau == neuve.contact) eclose = neuve.id
            else if (now - (neuve.fane - ReglesFleurs.FLEUR_MS) < 10 * 60_000L) ui.dit = Dit(Tr.s(R.string.fl_vient_eclore), Tr.s(R.string.fl_voir)) { ui.monterTout(neuve.id) }
        }
    }

    CompositionLocalProvider(LocalMediasFleurs provides medias) {
        Box(Modifier.fillMaxSize().onSizeChanged { ui.hauteur = it.height }) {
            if (ui.aide && barreVisible && ui.leve == 0f && ui.anneau == null) AideFleur(Modifier.align(Alignment.BottomCenter), ui)

            ui.anneau?.let { uid ->
                val attend = fleurs.firstOrNull { it.contact == uid && it.aMoi && it.id !in ecartees && (it.id == eclose || it.accord == Accord.ATTENTE_MOI) }
                AnneauOuvert(
                    moteur.anneau(uid, etat, now), attend, ui.origine, now,
                    ancienneVersion = container.messenger.pasAJour(uid, Fonctions.FLEURS),
                    a = ActionsAnneau(
                        fermer = { ui.anneau = null; eclose = null; ecartees = emptySet() },
                        poser = { ui.composer = setOf(uid) },
                        voir = { l, tout -> ui.grand = l to tout },
                        montrer = { eclose = it.id; moteur.montrer(it.id) },
                        refuser = { eclose = it.id; moteur.refuser(it.id) },
                        remettrePrivee = { eclose = it.id; moteur.remettrePrivee(it.id); if (it.accord == Accord.PUBLIQUE) ui.dit = Dit(Tr.s(R.string.fl_redevenue_privee)) },
                        champ = { ui.anneau = null; eclose = null; ecartees = emptySet(); ui.monterTout(it.id) },
                        suivant = { attend?.let { ecartees = ecartees + it.id }; eclose = null },
                    ),
                )
            }

            if (ui.leve > 0f) {
                val actions = remember(ui) {
                    ActionsChamp(
                        fermer = ui::baisser,
                        vue = { id, proches -> moteur.vue(id); moteur.demander(proches) },
                        poser = { uid -> ui.composer = setOfNotNull(uid) },
                        montrer = { f ->
                            moteur.montrer(f.id)
                            ui.dit = Dit(if (f.seule || f.accord == Accord.ATTENTE_MOI) Tr.s(R.string.fl_devenue_publique) else Tr.s(R.string.fl_demande_envoyee, "@" + container.vault.contact(f.contact)?.handle.orEmpty()))
                        },
                        refuser = { moteur.refuser(it.id); ui.dit = Dit(Tr.s(R.string.fl_reste_privee)) },
                        remettrePrivee = { moteur.remettrePrivee(it.id); if (it.accord == Accord.PUBLIQUE) ui.dit = Dit(Tr.s(R.string.fl_redevenue_privee)) },
                        luciole = { moteur.luciole(it.id) },
                        commenter = { f, t, parent -> if (!moteur.commenter(f.id, t, parent)) ui.dit = Dit(Tr.s(R.string.fl_trop_commentaires)) },
                        effacer = { f, c -> moteur.effacer(f.id, c)?.let { j -> ui.dit = Dit(Tr.s(R.string.fl_commentaire_efface_dit), Tr.s(R.string.annuler)) { moteur.annuler(j) } } },
                        signaler = { f, c ->
                            val auteur = moteur.signaler(f.id, c)
                            ui.dit = if (auteur == null) Dit(Tr.s(R.string.fl_signale_dit))
                            else Dit(Tr.s(R.string.fl_cache_dit), Tr.s(R.string.fl_signaler_compte)) { ui.baisser(); onSignaler(auteur) }
                        },
                        tirer = { d -> ui.tirer(-d) }, lacher = { v -> ui.lacher(-v, montait = false) },
                    )
                }
                Box(
                    Modifier.fillMaxSize().graphicsLayer {
                        translationY = (ui.hauteur - ui.leve).coerceAtLeast(0f)
                        shape = RoundedCornerShape(if (ui.plein) 0.dp else 30.dp)
                        clip = true
                    }.clickable(remember { MutableInteractionSource() }, null) {},
                ) {
                    ChampDeFleurs(
                        fleurs, ui.plein, ui.depart, now, { "@" + container.vault.contact(it)?.handle.orEmpty() }, actions,
                        videTexte = if (lie) stringResource(R.string.fl_appareil_lie) else null,
                    )
                }
            }

            ui.composer?.let { choisis ->
                val proches = contacts.filter { it.status == Contact.ACTIVE && !it.blocked && !it.keyChanged }.sortedByDescending { it.uid in choisis }.map { moteur.anneau(it.uid, etat, now) }
                ComposerPetale(moteur, container.sessionLock, proches, choisis.filter { c -> proches.any { it.uid == c } }.toSet(), onFermer = { ui.composer = null }) { jeton, n ->
                    ui.composer = null
                    ui.dit = Dit(if (n > 1) Tr.s(R.string.fl_pose_sur, n) else Tr.s(R.string.fl_pose), Tr.s(R.string.annuler)) {
                        ui.dit = Dit(Tr.s(if (moteur.annuler(jeton)) R.string.fl_retire else R.string.fl_deja_parti))
                    }
                }
            }

            ui.grand?.let { (petales, tout) -> EnGrand(petales, tout) { ui.grand = null } }

            ui.dit?.let { d ->
                LaunchedEffect(d) { delay(if (d.action != null) ReglesFleurs.ANNULER_MS + 300 else 2_800); if (ui.dit === d) ui.dit = null }
                Phrase(d, enHaut = ui.leve > 0f, Modifier.align(if (ui.leve > 0f) Alignment.TopCenter else Alignment.BottomCenter)) {
                    ui.dit = null
                    scope.launch { d.faire() }
                }
            }
        }
    }
}

@Composable
private fun AideFleur(modifier: Modifier, ui: FleursUi) {
    LaunchedEffect(Unit) { delay(7_000); ui.finAide() }
    Row(
        modifier.navigationBarsPadding().padding(bottom = 118.dp).clip(RoundedCornerShape(20.dp)).background(Color(0xE6090F1D)).border(1.dp, TColors.FiletVerre, RoundedCornerShape(20.dp)).padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.fl_tire), style = TType.T13.copy(color = TColors.Ivoire))
        TIcon("M12 19V6M6 12l6-6l6 6", tint = TColors.Ivoire, size = 18.dp)
    }
}

/** Un pétale, ou la fleur entière, en plein écran. */
@Composable
internal fun EnGrand(petales: List<PetaleVu>, tout: Boolean, onFermer: () -> Unit) {
    var n by remember { mutableIntStateOf(0) }
    var tire by remember { mutableFloatStateOf(0f) }
    val seuil = with(LocalDensity.current) { 70.dp.toPx() }
    val p = petales[n % petales.size]
    BackHandler(onBack = onFermer)
    Box(
        Modifier.fillMaxSize().background(Color(0xFF03060D)).clickable(remember { MutableInteractionSource() }, null) { if (tout) n++ }
            .draggable(rememberDraggableState { tire += it }, Orientation.Vertical, onDragStopped = { if (tire > seuil) onFermer(); tire = 0f }),
    ) {
        var tour by remember { mutableLongStateOf(0L) }
        androidx.compose.runtime.key(tour) { MontrerPetale(p.petale, pause = false, Modifier.fillMaxSize(), son = true) { if (tout) n++ else if (p.petale.video) tour++ } }
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.45f).background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF203060D)))))
        Column(Modifier.align(Alignment.BottomStart).navigationBarsPadding().padding(start = 18.dp, end = 18.dp, bottom = 34.dp)) {
            val qui = if (p.deMoi) stringResource(R.string.fl_toi) else p.nom
            Text(if (tout) stringResource(R.string.fl_petale_sur, qui, n % petales.size + 1, petales.size) else qui, style = TType.T13.copy(color = TColors.Texte2))
            if (p.petale.texte.isNotBlank()) Text(p.petale.texte, style = TType.T33)
        }
        RoundIconButton(TIcons.Close, stringResource(R.string.fermer), Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(8.dp), onClick = onFermer)
    }
}

@Composable
private fun Phrase(d: Dit, enHaut: Boolean, modifier: Modifier, onAction: () -> Unit) {
    val f = RoundedCornerShape(20.dp)
    Row(
        modifier.then(if (enHaut) Modifier.statusBarsPadding().padding(top = 76.dp) else Modifier.navigationBarsPadding().padding(bottom = 100.dp)).padding(horizontal = 16.dp).widthIn(max = 560.dp).fillMaxWidth()
            .clip(f).background(Color(0xFF0B1220)).border(1.dp, TColors.FiletVerre, f).heightIn(min = 56.dp).padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(d.texte, style = TType.T16.copy(color = TColors.Texte), modifier = Modifier.weight(1f))
        if (d.action != null) Box(Modifier.heightIn(min = 44.dp).clip(f).clickable(role = Role.Button, onClick = onAction).padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
            Text(d.action, style = TType.T15.copy(color = TColors.Lueur))
        }
    }
}
