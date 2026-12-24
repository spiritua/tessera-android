package com.spiritua.tessera.ui.guide

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spiritua.tessera.R
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.GhostButton
import com.spiritua.tessera.ui.components.LuciolePoint
import com.spiritua.tessera.ui.components.LueurButton
import com.spiritua.tessera.ui.components.TIcon
import com.spiritua.tessera.ui.components.TIcons
import com.spiritua.tessera.ui.components.Toits
import com.spiritua.tessera.ui.nuit.EnTeteRetour
import com.spiritua.tessera.ui.nuit.MargeCarte
import com.spiritua.tessera.ui.nuit.PiedNuit
import com.spiritua.tessera.ui.nuit.TitreSection
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import com.spiritua.tessera.ui.theme.motionAllowed
import kotlin.math.cos
import kotlin.math.sin

// =====================================================================================================
// « Apprendre Luzelle » : petite bibliothèque de tutoriels (carte « Premiers pas », puis toutes les cartes),
// et le lecteur. Aucun compteur : un tutoriel vu reçoit seulement une lueur.
// =====================================================================================================

/** Couverture de la bibliothèque (illustration générale). */
val CouvertureGuide = R.drawable.guide_couv_00

/**
 * Écran du guide. [start] : null = bibliothèque ; [GuideCatalog.PARCOURS] = Premiers pas ; sinon l'id d'un tutoriel.
 */
@Composable
fun GuideScreen(start: String?, onBack: () -> Unit) {
    val context = LocalContext.current
    remember { GuidePrefs.init(context) }
    val depuisBibliotheque = start == null
    // Parcours en cours : ids séparés par des virgules ("" = bibliothèque).
    var parcoursTxt by rememberSaveable {
        mutableStateOf(
            when (start) {
                null -> ""
                GuideCatalog.PARCOURS -> GuideCatalog.premiersPas.joinToString(",")
                else -> GuideCatalog.parId(start)?.id ?: ""
            },
        )
    }
    var index by rememberSaveable { mutableStateOf(0) }
    val liste = parcoursTxt.split(',').filter { it.isNotBlank() }
    if (liste.isEmpty()) {
        GuideLibraryView(
            vus = GuidePrefs.vus.collectAsState().value,
            onBack = onBack,
            onParcours = { parcoursTxt = GuideCatalog.premiersPas.joinToString(","); index = 0 },
            onTuto = { parcoursTxt = it; index = 0 },
        )
        return
    }
    val fermer: () -> Unit = { if (depuisBibliotheque) { parcoursTxt = "" } else onBack() }
    BackHandler(onBack = fermer)
    val tuto = GuideCatalog.parId(liste[index.coerceIn(0, liste.lastIndex)]) ?: run { fermer(); return }
    val lecture = remember(tuto.id) { LecturePlayer(tuto) }
    val suivant = liste.getOrNull(index + 1)?.let { GuideCatalog.parId(it) }
    val marquer = rememberMarquerVu(tuto.id)
    GuidePlayer(
        lecture = lecture,
        onClose = fermer,
        onSuite = suivant?.let { { index += 1 } },
        suiteTitre = suivant?.let { stringResource(it.titre) },
        onFini = marquer,
    )
}

/** Bibliothèque sans dépendance (captures). */
@Composable
fun GuideLibraryView(vus: Set<String>, onBack: () -> Unit, onParcours: () -> Unit, onTuto: (String) -> Unit) {
    Backdrop(toits = Toits.Bas, lune = false) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            EnTeteRetour(stringResource(R.string.guide_titre), stringResource(R.string.guide_sous_titre), onBack = onBack)
            Column(Modifier.padding(horizontal = MargeCarte).padding(top = 13.dp, bottom = 21.dp)) {
                val dureeParcours = GuideCatalog.premiersPas.mapNotNull { GuideCatalog.parId(it) }.sumOf { it.dureeMs }
                CartePremiersPas(minSec(dureeParcours), vus.containsAll(GuideCatalog.premiersPas), onParcours)
                TitreSection(stringResource(R.string.guide_tous))
                GuideCatalog.tous.chunked(2).forEachIndexed { r, paire ->
                    Row(Modifier.fillMaxWidth().padding(bottom = 13.dp), horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                        paire.forEachIndexed { c, t ->
                            CarteTuto(t, t.id in vus, phase = r * 2 + c, modifier = Modifier.weight(1f)) { onTuto(t.id) }
                        }
                        if (paire.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
                Spacer(Modifier.height(21.dp))
                PiedNuit(stringResource(R.string.guide_pied))
            }
        }
    }
}

/** Grande carte « Premiers pas » : illustration, titre, durée totale, bouton lecture. */
@Composable
private fun CartePremiersPas(duree: String, vu: Boolean, ouvrir: () -> Unit) {
    val titre = stringResource(R.string.guide_premiers_pas)
    val detail = stringResource(R.string.guide_premiers_pas_detail, duree)
    val vuTxt = stringResource(R.string.guide_vu)
    val shape = RoundedCornerShape(26.dp)
    Box(
        Modifier.fillMaxWidth().aspectRatio(1.45f)
            .shadow(21.dp, shape, clip = false, ambientColor = Color.Black.copy(alpha = 0.55f), spotColor = Color.Black.copy(alpha = 0.55f))
            .clip(shape)
            .border(1.dp, if (vu) TColors.Lueur.copy(alpha = 0.45f) else Color(0x2ED6E0F0), shape)
            .clickable(role = Role.Button, onClick = ouvrir)
            .clearAndSetSemantics {
                contentDescription = "$titre. $detail" + if (vu) " ($vuTxt)" else ""
                role = Role.Button
                onClick { ouvrir(); true }
            },
    ) {
        Image(painterResource(CouvertureGuide), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x0005070D), 0.45f to Color(0x3305070D), 1f to Color(0xF005070D))))
        LucioleVagabonde(phase = 0, modifier = Modifier.fillMaxSize())
        Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(21.dp), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text(titre, style = TType.T33)
                Text(detail, style = TType.T13.copy(color = TColors.Texte2))
            }
            Box(
                Modifier.size(56.dp).clip(CircleShape).background(Brush.verticalGradient(listOf(TColors.LueurClaire, TColors.Lueur, TColors.LueurSombre))),
                contentAlignment = Alignment.Center,
            ) { TIcon(TIcons.Play, tint = TColors.Encre, size = 22.dp, filled = true) }
        }
    }
}

/** Carte d'un tutoriel : vignette animée (illustration et luciole), durée, titre ; lueur si déjà vu. */
@Composable
private fun CarteTuto(t: Tutoriel, vu: Boolean, phase: Int, modifier: Modifier = Modifier, ouvrir: () -> Unit) {
    val titre = stringResource(t.titre)
    val resume = stringResource(t.resume)
    val duree = minSec(t.dureeMs)
    val desc = stringResource(R.string.guide_carte_desc, titre, resume, duree) + if (vu) " (${stringResource(R.string.guide_vu)})" else ""
    val shape = RoundedCornerShape(21.dp)
    Column(
        modifier.heightIn(min = 48.dp)
            .shadow(13.dp, shape, clip = false, ambientColor = Color.Black.copy(alpha = 0.42f), spotColor = Color.Black.copy(alpha = 0.42f))
            .clip(shape)
            .background(Color(0xA8101728))
            .border(1.dp, if (vu) TColors.Lueur.copy(alpha = 0.42f) else TColors.FiletVerre, shape)
            .clickable(role = Role.Button, onClick = ouvrir)
            .clearAndSetSemantics {
                contentDescription = desc
                role = Role.Button
                onClick { ouvrir(); true }
            },
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.35f)) {
            Image(painterResource(t.couverture), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color(0x0005070D), 1f to Color(0xB305070D))))
            LucioleVagabonde(phase = phase + 1, modifier = Modifier.fillMaxSize())
            Text(
                duree,
                style = TType.Meta.copy(color = TColors.Ivoire, fontSize = 11.sp),
                modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp).clip(RoundedCornerShape(8.dp)).background(Color(0x9905070D)).padding(horizontal = 6.dp, vertical = 4.dp),
            )
        }
        Row(Modifier.padding(start = 13.dp, end = 13.dp, top = 10.dp, bottom = 13.dp), verticalAlignment = Alignment.Top) {
            Text(titre, style = TType.T15.copy(fontSize = 14.sp, lineHeight = 19.sp), modifier = Modifier.weight(1f), maxLines = 3)
            if (vu) LuciolePoint(Modifier.padding(start = 8.dp, top = 6.dp), size = 7.dp)
        }
    }
}

/** Petite luciole qui erre lentement sur une vignette (immobile si « Supprimer les animations »). */
@Composable
fun LucioleVagabonde(phase: Int, modifier: Modifier = Modifier) {
    val motion = motionAllowed()
    val t = if (motion) {
        val tr = rememberInfiniteTransition(label = "vagabonde")
        tr.animateFloat(0f, 1f, infiniteRepeatable(tween(14_000 + phase * 700, easing = LinearEasing), RepeatMode.Restart), label = "t").value
    } else 0.3f
    Canvas(modifier) {
        val a = (t + phase * 0.137f) * 2f * Math.PI.toFloat()
        val x = size.width * (0.5f + 0.32f * cos(a) * (0.8f + 0.2f * sin(3 * a)))
        val y = size.height * (0.42f + 0.2f * sin(2 * a))
        val eclat = if (motion) 0.6f + 0.4f * ((sin(a * 9f) + 1f) / 2f) else 1f
        val c = Offset(x, y)
        drawCircle(Brush.radialGradient(listOf(TColors.Halo.copy(alpha = 0.45f * eclat), Color.Transparent), c, 16.dp.toPx()), 16.dp.toPx(), c)
        drawCircle(TColors.Lueur.copy(alpha = 0.9f * eclat), 2.6.dp.toPx(), c)
        drawCircle(TColors.Coeur, 1.2.dp.toPx(), c)
    }
}

/**
 * Proposition unique après la première connexion : « Découvrir Luzelle en 2 minutes ». « Passer » la referme pour
 * toujours ; le guide reste dans Réglages → Guide.
 */
@Composable
fun GuideWelcome(onStart: () -> Unit) {
    val context = LocalContext.current
    var visible by remember { mutableStateOf(GuidePrefs.aProposer(context)) }
    if (!visible) return
    fun fermer() { GuidePrefs.proposee(context); visible = false }
    BackHandler { fermer() }
    Box(
        Modifier.fillMaxSize().background(Color(0xB803050A)).clickable(interactionSource = null, indication = null) {},
        contentAlignment = Alignment.BottomCenter,
    ) {
        val shape = RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp)
        Column(
            Modifier.fillMaxWidth().clip(shape).background(Color(0xFF0D1322)).navigationBarsPadding()
                .padding(start = 21.dp, end = 21.dp, top = 21.dp, bottom = 34.dp),
        ) {
            Box(Modifier.fillMaxWidth().aspectRatio(1.9f).clip(RoundedCornerShape(21.dp))) {
                Image(painterResource(CouvertureGuide), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                LucioleVagabonde(phase = 3, modifier = Modifier.fillMaxSize())
            }
            Spacer(Modifier.height(21.dp))
            Text(stringResource(R.string.guide_bienvenue_titre), style = TType.T26)
            Spacer(Modifier.height(5.dp))
            Text(stringResource(R.string.guide_bienvenue_texte), style = TType.T13.copy(fontSize = 15.sp, lineHeight = 22.sp))
            Spacer(Modifier.height(21.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                GhostButton(stringResource(R.string.guide_plus_tard), Modifier.weight(1f)) { fermer() }
                LueurButton(stringResource(R.string.guide_commencer), Modifier.weight(1f)) { fermer(); onStart() }
            }
        }
    }
}
