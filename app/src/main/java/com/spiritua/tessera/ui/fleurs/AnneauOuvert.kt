package com.spiritua.tessera.ui.fleurs

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spiritua.tessera.R
import com.spiritua.tessera.fleurs.Accord
import com.spiritua.tessera.fleurs.AnneauVu
import com.spiritua.tessera.fleurs.FleurVue
import com.spiritua.tessera.fleurs.PetaleVu
import com.spiritua.tessera.fleurs.ReglesFleurs
import com.spiritua.tessera.ui.components.GhostButton
import com.spiritua.tessera.ui.components.GlassCard
import com.spiritua.tessera.ui.components.LueurButton
import com.spiritua.tessera.ui.components.RoundIconButton
import com.spiritua.tessera.ui.components.TIcons
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import com.spiritua.tessera.ui.theme.motionAllowed
import kotlinx.coroutines.launch

/** « 5 h » ou « 12 min » : temps restant, arrondi vers le haut. */
@Composable
fun dureeRestante(ms: Long): String {
    val min = ((ms.coerceAtLeast(0L) + 59_999L) / 60_000L).toInt()
    return if (min >= 60) stringResource(R.string.fl_heures, (min + 59) / 60) else stringResource(R.string.fl_minutes, min.coerceAtLeast(1))
}

/** Ce que l'écran de l'Anneau permet de faire. */
class ActionsAnneau(
    val fermer: () -> Unit, val poser: () -> Unit, val voir: (List<PetaleVu>, Boolean) -> Unit,
    val montrer: (FleurVue) -> Unit, val refuser: (FleurVue) -> Unit, val remettrePrivee: (FleurVue) -> Unit,
    val champ: (FleurVue) -> Unit, val suivant: () -> Unit,
)

/**
 * L'Anneau d'un contact, au milieu de l'écran. [fleur] : celle qui vient d'éclore, ou qui attend ma réponse ; elle prend
 * alors la place de l'Anneau en cours. [origine] : le petit Anneau touché, d'où celui-ci grandit.
 */
@Composable
fun AnneauOuvert(anneau: AnneauVu, fleur: FleurVue?, origine: Rect?, now: Long, ancienneVersion: Boolean, a: ActionsAnneau) {
    val anime = motionAllowed()
    val scope = rememberCoroutineScope()
    val pas = remember { Animatable(if (anime && origine != null) 0f else 1f) }
    LaunchedEffect(Unit) { pas.animateTo(1f, tween(380, easing = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f))) }
    fun fermer(puis: () -> Unit = a.fermer) {
        scope.launch {
            if (anime && origine != null) pas.animateTo(0f, tween(240, easing = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)))
            puis()
        }
    }
    androidx.activity.compose.BackHandler(LocalVitrine.current == null) { fermer() }
    val sansOnde = remember { MutableInteractionSource() }
    Box(Modifier.fillMaxSize().background(Color(0xFF03070F).copy(alpha = 0.985f * pas.value)).clickable(sansOnde, null) { fermer() }) {
        BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 18.dp)) {
            val couche = maxWidth > maxHeight && maxWidth >= 600.dp
            val cadre: @Composable (Modifier) -> Unit = { m -> Cadre(anneau, fleur, origine, { pas.value }, a, m) }
            val panneau: @Composable () -> Unit = { Panneau(anneau, fleur, now, ancienneVersion, a, { fermer { fleur?.let(a.champ) } }) }
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth().graphicsLayer { alpha = pas.value }, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.fl_titre_anneau, fleur?.numero ?: anneau.numero, anneau.nom), style = TType.T26, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (fleur != null) stringResource(R.string.fl_fleur_fane, dureeRestante(fleur.fane - now)) else stringResource(R.string.fl_vous_deux),
                            style = TType.T13.copy(color = TColors.Texte2),
                        )
                    }
                    RoundIconButton(TIcons.Close, stringResource(R.string.fermer)) { fermer() }
                }
                if (couche) Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(34.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1.25f), contentAlignment = Alignment.Center) { cadre(Modifier.widthIn(max = 620.dp)) }
                    Box(Modifier.weight(1f).verticalScroll(rememberScrollState()).graphicsLayer { alpha = pas.value }) { panneau() }
                } else {
                    // L'Anneau garde la place : le panneau défile si le téléphone est petit ou le texte agrandi.
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { cadre(Modifier.widthIn(max = 620.dp)) }
                    Box(Modifier.fillMaxWidth().graphicsLayer { alpha = pas.value }, contentAlignment = Alignment.Center) {
                        Box(Modifier.widthIn(max = 640.dp).heightIn(max = 330.dp).verticalScroll(rememberScrollState())) { panneau() }
                    }
                }
            }
        }
    }
}

@Composable
private fun Cadre(anneau: AnneauVu, fleur: FleurVue?, origine: Rect?, pas: () -> Float, a: ActionsAnneau, modifier: Modifier) {
    var place by remember { mutableStateOf<Rect?>(null) }
    val petales = fleur?.petales ?: anneau.petales
    val vignettes = rememberVignettes(petales)
    val res = LocalResources.current
    val anime = motionAllowed()
    val eclat = remember { Animatable(1f) }
    var neuf by remember { mutableIntStateOf(-1) }
    val vus = remember { mutableSetOf<String>().apply { addAll(petales.map { it.petale.id }) } }
    LaunchedEffect(petales.map { it.petale.id }) {
        val i = petales.indexOfLast { it.petale.id !in vus }
        vus += petales.map { it.petale.id }
        if (i >= 0 && anime) { neuf = i; eclat.snapTo(0.2f); eclat.animateTo(1f, androidx.compose.animation.core.spring(0.55f, 260f)); neuf = -1 }
    }
    var montre by remember(fleur?.id) { mutableIntStateOf(0) }
    GrandAnneau(
        places = petales.mapIndexed { i, p ->
            PlaceAnneau(
                vignettes[p.petale.fichier], p.deMoi, p.nom, p.animal,
                res.getString(R.string.fl_petale_de, i + 1, if (p.deMoi) res.getString(R.string.fl_toi) else p.nom, p.petale.texte.ifBlank { res.getString(R.string.fl_sans_description) }),
                p.enAttente,
            )
        },
        modifier = modifier.onGloballyPositioned { if (place == null) place = it.boundsInRoot() }.graphicsLayer {
            val o = origine
            val c = place
            val t = pas()
            if (o != null && c != null && t < 1f && c.width > 0f) {
                scaleX = o.width / c.width + (1f - o.width / c.width) * t
                scaleY = scaleX
                translationX = (o.center.x - c.center.x) * (1f - t)
                translationY = (o.center.y - c.center.y) * (1f - t)
                alpha = 0.7f + 0.3f * t
            }
        },
        surligne = if (fleur != null) montre else null,
        libre = petales.size.takeIf { fleur == null && it < ReglesFleurs.PETALES },
        descriptionLibre = stringResource(R.string.fl_petale_libre, petales.size + 1),
        neuf = neuf, eclat = { eclat.value },
        onPetale = { i -> a.voir(listOf(petales[i]), false) }, onLibre = a.poser,
    ) {
        if (fleur == null) Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(R.string.fl_sur_8, petales.size), style = TType.T33.copy(fontSize = 30.sp, textAlign = TextAlign.Center))
            Text(
                anneau.fin?.let { stringResource(R.string.fl_reste, dureeRestante(it - System.currentTimeMillis())) } ?: stringResource(R.string.fl_24h_premier),
                style = TType.T13.copy(color = TColors.Texte2, textAlign = TextAlign.Center),
            )
        } else {
            val voir = stringResource(R.string.fl_voir_grand)
            Box(Modifier.fillMaxSize().clickable(role = Role.Button) { a.voir(petales, true) }.semantics { contentDescription = voir }) {
                MontrerPetale(petales[montre % petales.size].petale, pause = false, Modifier.fillMaxSize(), entier = false) { montre = (montre + 1) % petales.size }
            }
        }
    }
}

@Composable
private fun Panneau(anneau: AnneauVu, fleur: FleurVue?, now: Long, ancienneVersion: Boolean, a: ActionsAnneau, champ: () -> Unit) {
    GlassCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (fleur == null) {
                Text(
                    when {
                        anneau.efface > 0 -> pluralStringResource(R.plurals.fl_efface, anneau.efface, anneau.efface)
                        !anneau.commence -> stringResource(R.string.fl_premier, anneau.nom)
                        anneau.manque > 0 -> pluralStringResource(R.plurals.fl_encore, anneau.manque, anneau.manque)
                        else -> stringResource(R.string.fl_eclora)
                    },
                    style = TType.T16,
                )
                if (ancienneVersion) Text(stringResource(R.string.fl_ancienne_version, anneau.nom), style = TType.T13.copy(color = TColors.Or))
                LueurButton(stringResource(R.string.fl_poser_n, (anneau.petales.size + 1).coerceAtMost(ReglesFleurs.PETALES)), Modifier.fillMaxWidth(), onClick = a.poser)
            } else {
                PartageFleur(fleur, a)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GhostButton(stringResource(R.string.fl_champ), Modifier.weight(1f), height = 48.dp, onClick = champ)
                    GhostButton(stringResource(R.string.fl_anneau_n, anneau.numero), Modifier.weight(1f), height = 48.dp, onClick = a.suivant)
                }
            }
        }
    }
}

/** La montrer ou la garder : ce que je peux décider, selon à qui sont les images. */
@Composable
private fun PartageFleur(f: FleurVue, a: ActionsAnneau) {
    val autre = f.gens.firstOrNull { !it.moi }?.nom ?: ""
    Text(
        when {
            f.accord == Accord.PUBLIQUE && !f.decide -> stringResource(R.string.fl_publique_autre, autre)
            f.accord == Accord.PUBLIQUE -> if (f.seule) stringResource(R.string.fl_publique_seule) else stringResource(R.string.fl_publique_deux, autre)
            f.accord == Accord.ATTENTE_LUI -> stringResource(R.string.fl_attente, autre)
            f.accord == Accord.ATTENTE_MOI -> stringResource(R.string.fl_demande, autre)
            f.accord == Accord.REFUS -> stringResource(R.string.fl_refus, autre)
            f.seule -> stringResource(R.string.fl_eclose_seule)
            !f.decide -> stringResource(R.string.fl_eclose_autre, autre)
            else -> stringResource(R.string.fl_eclose)
        },
        style = TType.T16,
    )
    val note = TType.T13.copy(color = TColors.Texte2)
    when (f.accord) {
        Accord.PUBLIQUE -> if (f.decide) GhostButton(stringResource(R.string.fl_remettre_prive), Modifier.fillMaxWidth(), height = 48.dp) { a.remettrePrivee(f) }
        Accord.ATTENTE_LUI -> GhostButton(stringResource(R.string.fl_annuler_demande), Modifier.fillMaxWidth(), height = 48.dp) { a.remettrePrivee(f) }
        Accord.ATTENTE_MOI -> {
            LueurButton(stringResource(R.string.fl_dire_oui), Modifier.fillMaxWidth()) { a.montrer(f) }
            GhostButton(stringResource(R.string.fl_garder), Modifier.fillMaxWidth(), height = 48.dp) { a.refuser(f) }
        }
        Accord.REFUS -> Unit
        Accord.AUCUN -> if (f.decide) {
            LueurButton(stringResource(if (f.seule) R.string.fl_montrer_mes else R.string.fl_montrer_nos), Modifier.fillMaxWidth()) { a.montrer(f) }
            Text(stringResource(if (f.seule) R.string.fl_ton_accord else R.string.fl_accord_deux), style = note)
        } else Text(stringResource(R.string.fl_decision_autre, autre), style = note)
    }
}
