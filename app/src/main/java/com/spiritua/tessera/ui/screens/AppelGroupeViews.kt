package com.spiritua.tessera.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spiritua.tessera.R
import com.spiritua.tessera.calls.AppelsGroupe.Erreur
import com.spiritua.tessera.calls.AppelsGroupe.Etat
import com.spiritua.tessera.calls.AppelsGroupe.Participant
import com.spiritua.tessera.calls.AppelsGroupe.Phase
import com.spiritua.tessera.calls.AppelsGroupe.PhaseParticipant
import com.spiritua.tessera.calls.GroupeSignal
import com.spiritua.tessera.ui.components.B2Icons
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.BoutonRond
import com.spiritua.tessera.ui.components.BoutonRondLibelle
import com.spiritua.tessera.ui.components.FenetreRoyale
import com.spiritua.tessera.ui.components.GhostButton
import com.spiritua.tessera.ui.components.JadeButton
import com.spiritua.tessera.ui.components.LocalFenetresDAppel
import com.spiritua.tessera.ui.components.PuceReponse
import com.spiritua.tessera.ui.components.RATIO_FENETRE
import com.spiritua.tessera.ui.components.Rond
import com.spiritua.tessera.ui.components.RoundIconButton
import com.spiritua.tessera.ui.components.Sceau
import com.spiritua.tessera.ui.components.TIcon
import com.spiritua.tessera.ui.components.TIcons
import com.spiritua.tessera.ui.components.Toits
import com.spiritua.tessera.ui.components.glass
import com.spiritua.tessera.ui.theme.LocalMotion
import com.spiritua.tessera.ui.theme.Mouvement
import com.spiritua.tessera.ui.theme.OmbreNuit
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import com.spiritua.tessera.ui.theme.motionAllowed
import kotlin.math.ceil

// =====================================================================================================
// Appel de groupe, d'après la démonstration validée (onglet « Appel »). Vues sans état : AppelGroupeScreen les
// alimente, AppelGroupeCaptureTest les photographie. Les fenêtres restent éteintes : allumée voudrait dire
// « un message vous attend ». Qui parle : contour vert et mention « parle ».
// =====================================================================================================

/** Moi, dans la grille. */
data class MoiAppel(val uid: String, val animal: String?)

class ActionsAppelGroupe(
    val reduire: () -> Unit = {},
    val micro: () -> Unit = {},
    val hautParleur: () -> Unit = {},
    val camera: () -> Unit = {},
    val retourner: () -> Unit = {},
    val raccrocher: () -> Unit = {},
    val relancer: (String) -> Unit = {},
    /** Ouvre la fiche d'un participant. */
    val voir: (String) -> Unit = {},
)

/** Découpage de la grille (testé). */
internal object GrilleAppel {
    fun colonnes(n: Int, large: Boolean): Int = when {
        !large -> if (n <= 2) 1 else 2
        n <= 4 -> n.coerceAtLeast(1)
        n <= 6 -> 3
        else -> 4
    }

    fun lignes(n: Int, colonnes: Int): Int = ceil(n / colonnes.toFloat()).toInt().coerceAtLeast(1)

    /** Les autres à montrer : d'abord ceux qui sont dans l'appel, puis ceux chez qui ça sonne, 7 au plus (8 avec moi). */
    fun montres(tous: List<Participant>): List<Participant> =
        tous.sortedBy { it.phase == PhaseParticipant.SONNE }.take(GroupeSignal.MAX - 1)
}

internal fun prenom(nom: String): String = nom.trim().removePrefix("@")

/** « Hugo, Léa et 2 autres ». */
@Composable
internal fun nomsCourts(noms: List<String>): String {
    val n = noms.map { prenom(it) }
    if (n.size <= 2) return n.joinToString(", ")
    return pluralStringResource(R.plurals.ag_noms_et_autres, n.size - 2, n.take(2).joinToString(", "), n.size - 2)
}

private class TuileUi(
    val uid: String, val nom: String, val animal: String?, val mention: String?, val parle: Boolean, val muet: Boolean,
    val video: Boolean, val attenue: Boolean, val bouton: String?, val moi: Boolean,
)

/**
 * [video] dessine l'image d'une personne ([moi].uid : la mienne) ; appelée seulement si sa caméra est allumée.
 * [statut] : durée ou étape. [note] : information passagère.
 */
@Composable
fun AppelGroupeView(
    etat: Etat,
    moi: MoiAppel,
    statut: String,
    actions: ActionsAppelGroupe,
    note: String? = null,
    video: @Composable BoxScope.(uid: String) -> Unit = {},
) {
    val montres = GrilleAppel.montres(etat.participants)
    val tuiles = montres.map { tuile(it) } + TuileUi(
        moi.uid, stringResource(R.string.ag_vous), moi.animal, if (etat.jeParle) stringResource(R.string.ag_vous_parlez) else null,
        parle = etat.jeParle, muet = etat.microCoupe, video = etat.cameraAllumee, attenue = false, bouton = null, moi = true,
    )
    val autres = etat.participants.size - montres.size
    // Dès qu'une image tourne, les portraits se figent : le téléphone chauffe moins.
    val filme = tuiles.any { it.video }
    Backdrop(toits = Toits.Conversation, lune = false, proches = false, anime = false) {
        CompositionLocalProvider(LocalFenetresDAppel provides true, LocalMotion provides (motionAllowed() && !filme)) {
            Column(
                Modifier.fillMaxSize().padding(top = margeHaute(13.dp, 5.dp), bottom = margeBasse(21.dp, 13.dp)),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    RoundIconButton(B2Icons.Bas, stringResource(R.string.b2_reduire_appel), onClick = actions.reduire)
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            etat.nomCercle, style = TType.T26.copy(fontSize = 28.sp, lineHeight = 31.sp), textAlign = TextAlign.Center,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() },
                        )
                        Text(
                            statut, style = TType.T13.copy(fontFeatureSettings = "tnum", fontWeight = FontWeight.Normal), textAlign = TextAlign.Center,
                            modifier = Modifier.semantics { if (etat.phase != Phase.ACTIF) liveRegion = LiveRegionMode.Polite },
                        )
                    }
                    Spacer(Modifier.size(48.dp))
                }
                Spacer(Modifier.height(8.dp))
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                    Grille(tuiles, maxWidth, maxHeight, filme, actions, video)
                }
                if (autres > 0) {
                    Text(pluralStringResource(R.plurals.ag_sonne_aussi, autres, autres), style = TType.T13, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 5.dp, start = 21.dp, end = 21.dp))
                }
                if (note != null) {
                    Text(
                        note, style = TType.T13.copy(color = TColors.OrTexte), textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 5.dp, start = 21.dp, end = 21.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                Row(Modifier.padding(top = 13.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    BoutonRond(
                        B2Icons.Micro, stringResource(if (etat.microCoupe) R.string.reactiver_micro else R.string.couper_micro),
                        if (etat.microCoupe) Rond.Ivoire else Rond.Verre, size = 58.dp, barre = etat.microCoupe, onClick = actions.micro,
                    )
                    BoutonRond(
                        B2Icons.HautParleur, stringResource(if (etat.hautParleur) R.string.haut_parleur_active else R.string.activer_haut_parleur),
                        if (etat.hautParleur) Rond.Ivoire else Rond.Verre, size = 58.dp, onClick = actions.hautParleur,
                    )
                    BoutonRond(
                        B2Icons.Camera, stringResource(if (etat.cameraAllumee) R.string.couper_camera else R.string.allumer_camera),
                        if (etat.cameraAllumee) Rond.Ivoire else Rond.Verre, size = 58.dp, onClick = actions.camera,
                    )
                    BoutonRond(B2Icons.Combine, stringResource(R.string.raccrocher), Rond.Danger, size = 58.dp, iconSize = 26.dp, rotation = 135f, onClick = actions.raccrocher)
                }
            }
        }
    }
}

@Composable
private fun tuile(p: Participant): TuileUi {
    val echec = p.phase == PhaseParticipant.ECHEC
    return TuileUi(
        p.uid, prenom(p.nom), p.animal,
        mention = when (p.phase) {
            PhaseParticipant.SONNE -> stringResource(R.string.ag_sonne)
            PhaseParticipant.CONNEXION -> stringResource(R.string.ag_se_connecte)
            PhaseParticipant.RECONNEXION -> stringResource(R.string.ag_reconnexion)
            PhaseParticipant.ECHEC -> stringResource(R.string.ag_echec)
            PhaseParticipant.CONNECTE -> if (p.parle) stringResource(R.string.ag_parle) else null
        },
        parle = p.parle, muet = p.microCoupe && p.phase == PhaseParticipant.CONNECTE, video = p.cameraAllumee && p.phase == PhaseParticipant.CONNECTE,
        attenue = p.phase != PhaseParticipant.CONNECTE,
        bouton = if (!echec) null else stringResource(if (p.erreur == Erreur.ACCORD_REQUIS) R.string.ag_repondre_accord else R.string.ag_relancer),
        moi = false,
    )
}

/** Toutes les tuiles sous un même parent : une image vidéo n'est pas recréée quand quelqu'un arrive ou part. */
@Composable
private fun Grille(tuiles: List<TuileUi>, largeur: Dp, hauteur: Dp, filme: Boolean, actions: ActionsAppelGroupe, video: @Composable BoxScope.(String) -> Unit) {
    val ecart = 10.dp
    val densite = LocalDensity.current
    val nom = with(densite) { 23.sp.toDp() }
    val mention = with(densite) { 18.sp.toDp() }
    // Marges 12 + 12, 6 entre l'image et le nom ; en cas d'échec, un bouton de 48 dp remplace la mention.
    val autour = 30.dp + nom + if (tuiles.any { it.bouton != null }) maxOf(48.dp, mention * 2) else mention
    fun place(c: Int): Dp = GrilleAppel.lignes(tuiles.size, c).let { (hauteur - ecart * (it - 1)) / it }
    val voulues = GrilleAppel.colonnes(tuiles.size, large = largeur > hauteur * 1.2f)
    // Petit écran : trois colonnes plutôt que des personnes hors de l'écran, si les noms y tiennent.
    val colonnes = if (voulues == 2 && tuiles.size > 4 && place(2) - autour < 48.dp && densite.fontScale <= 1.3f) 3 else voulues
    val lignes = GrilleAppel.lignes(tuiles.size, colonnes)
    val l = (largeur - ecart * (colonnes - 1)) / colonnes
    val dispo = place(colonnes)
    val fenetre = minOf(dispo - autour, (l - 24.dp) * 0.74f / RATIO_FENETRE, 200.dp).coerceAtLeast(48.dp)
    val h = if (filme) maxOf(dispo, 48.dp + autour).coerceAtMost(l * 1.5f) else fenetre + autour
    Layout(
        content = { for (t in tuiles) key(t.uid) { Tuile(t, fenetre, centrer = filme, actions, video) } },
        modifier = Modifier.verticalScroll(rememberScrollState()),
    ) { mesurables, _ ->
        val e = ecart.roundToPx()
        val lp = l.roundToPx(); val hp = h.roundToPx()
        val poses = mesurables.map { it.measure(Constraints.fixed(lp, hp)) }
        layout(largeur.roundToPx(), hp * lignes + e * (lignes - 1)) {
            poses.forEachIndexed { i, p ->
                val ligne = i / colonnes
                val surLaLigne = minOf(colonnes, poses.size - ligne * colonnes)
                // Dernière ligne incomplète : centrée.
                val decalage = (colonnes - surLaLigne) * (lp + e) / 2
                p.place(decalage + (i % colonnes) * (lp + e), ligne * (hp + e))
            }
        }
    }
}

@Composable
private fun Tuile(t: TuileUi, fenetre: Dp, centrer: Boolean, actions: ActionsAppelGroupe, video: @Composable BoxScope.(String) -> Unit) {
    val forme = RoundedCornerShape(20.dp)
    val bord by animateColorAsState(if (t.parle) TColors.Lueur else Color(0x24D6E0F0), if (motionAllowed()) tween(300) else snap(), label = "parle")
    val dite = listOfNotNull(
        t.nom, t.mention, if (t.muet) stringResource(R.string.ag_micro_coupe) else null, if (t.video) stringResource(R.string.ag_en_video) else null,
    ).joinToString(", ")
    val voir = stringResource(R.string.ag_voir)
    // Très grande police : le bouton seul, l'image pâlie dit déjà l'échec.
    val serre = LocalDensity.current.fontScale > 1.3f
    Box(
        Modifier.clip(forme).background(Color(0xBD090F1D))
            .then(if (t.moi) Modifier else Modifier.clickable(onClickLabel = voir, role = Role.Button) { actions.voir(t.uid) })
            .semantics(mergeDescendants = true) {
                contentDescription = dite
                if (t.bouton != null) customActions = listOf(CustomAccessibilityAction(t.bouton) { actions.relancer(t.uid); true })
            },
    ) {
        if (t.video) {
            Box(Modifier.matchParentSize().background(TColors.Nuit0)) { video(t.uid) }
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(72.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE605070D)))))
            Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 13.dp, vertical = 8.dp).clearAndSetSemantics {}) {
                NomTuile(t)
                Mention(t)
            }
            if (t.moi) {
                Box(Modifier.align(Alignment.TopEnd).padding(5.dp)) {
                    VerreRond(48.dp, stringResource(R.string.ag_retourner), actions.retourner) { TIcon(RETOURNER, tint = TColors.Ivoire, size = 22.dp, stroke = 1.7f) }
                }
            }
        } else {
            Column(Modifier.matchParentSize().padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = if (centrer) Arrangement.Center else Arrangement.Top) {
                Column(Modifier.clearAndSetSemantics {}, horizontalAlignment = Alignment.CenterHorizontally) {
                    FenetreRoyale(t.animal, t.nom, teinteCercle(t.uid), fenetre, Modifier.alpha(if (t.attenue) 0.55f else 1f))
                    Spacer(Modifier.height(6.dp))
                    NomTuile(t)
                    if (t.bouton == null) Mention(t)
                }
                if (t.bouton != null) {
                    Box(
                        Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button) { actions.relancer(t.uid) }
                            .semantics { contentDescription = t.bouton + ", " + t.nom }.padding(horizontal = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            buildAnnotatedString {
                                if (!serre) append(t.mention.orEmpty() + " · ")
                                withStyle(SpanStyle(color = TColors.Lueur, fontWeight = FontWeight.SemiBold)) { append(t.bouton) }
                            },
                            style = TType.T13.copy(lineHeight = 18.sp, fontWeight = FontWeight.Normal), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clearAndSetSemantics {},
                        )
                    }
                }
            }
        }
        // Le contour passe au-dessus de l'image.
        Box(Modifier.matchParentSize().border(if (t.parle) 1.5.dp else 1.dp, bord, forme))
    }
}

@Composable
private fun NomTuile(t: TuileUi) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(t.nom, style = TType.T16.copy(lineHeight = 23.sp), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        if (t.muet) Box {
            TIcon(B2Icons.Micro, tint = TColors.Texte2, size = 15.dp, stroke = 1.8f)
            TIcon(B2Icons.Barre, tint = TColors.Texte2, size = 15.dp, stroke = 1.8f)
        }
    }
}

@Composable
private fun Mention(t: TuileUi) {
    Text(
        t.mention.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis,
        style = TType.T13.copy(lineHeight = 18.sp, fontWeight = FontWeight.Normal, color = if (t.parle) TColors.Lueur else TColors.Texte2),
    )
}

/** Deux flèches en rond : retourner la caméra. */
private const val RETOURNER = "M4.5 10.5a7.8 7.8 0 0 1 13.6-3.6L20 9M20 4.5V9h-4.5M19.500 13.5a7.8 7.8 0 0 1-13.6 3.600L4 15M4 19.500V15h4.500"

// ------------------------------------------------------------------------------------------------- Sonnerie et fin

/** Le Cercle m'appelle. [par] : pseudo de l'appelant ; [animal] : son image de profil. */
@Composable
fun SonnerieGroupeView(
    nomCercle: String, par: String, parUid: String, animal: String?, video: Boolean, presents: List<String>, note: String?,
    onRefuser: () -> Unit, onRepondre: (camera: Boolean) -> Unit,
) {
    val densite = LocalDensity.current
    Backdrop(toits = Toits.Haut, proches = false, anime = false) {
        // Petit écran ou grande police : l'image laisse la place au nom du Cercle et de l'appelant.
        val haut = with(densite) { (LocalWindowInfo.current.containerSize.height.toDp() * 0.26f / fontScale).coerceIn(72.dp, 184.dp) }
        CompositionLocalProvider(LocalFenetresDAppel provides true) {
            Column(
                Modifier.fillMaxSize().padding(start = 21.dp, end = 21.dp, top = margeHaute(55.dp, 21.dp), bottom = margeBasse(55.dp, 21.dp)),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    PoliceBornee { Sceau(stringResource(if (video) R.string.b2_appel_video_chiffre else R.string.b2_appel_audio_chiffre)) }
                    Spacer(Modifier.height(if (haut < 184.dp) 13.dp else 34.dp))
                    FenetreRoyale(animal, prenom(par), teinteCercle(parUid), haut, Modifier.clearAndSetSemantics {}, rideaux = true)
                    Spacer(Modifier.height(21.dp))
                    Text(nomCercle, style = TType.T42, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
                    Spacer(Modifier.height(5.dp))
                    Text(stringResource(R.string.ag_appelle, prenom(par)), style = TType.T16.copy(shadow = OmbreNuit), textAlign = TextAlign.Center)
                    if (presents.size > 1) Text(stringResource(R.string.ag_en_cours) + " · " + nomsCourts(presents), style = TType.T13.copy(color = TColors.Texte), textAlign = TextAlign.Center, modifier = Modifier.padding(top = 5.dp))
                }
                if (note != null) Text(note, style = TType.T13.copy(color = TColors.Texte), textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 8.dp))
                if (video) PoliceBornee { PuceReponse(stringResource(R.string.ag_sans_camera), Modifier.padding(vertical = 13.dp)) { onRepondre(false) } }
                PoliceBornee {
                Row(Modifier.fillMaxWidth().widthIn(max = 420.dp).padding(horizontal = 34.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    BoutonRondLibelle(B2Icons.Combine, stringResource(R.string.refuser), Rond.Danger, size = 72.dp, gap = 13.dp, rotation = 135f, onClick = onRefuser)
                    BoutonRondLibelle(
                        if (video) B2Icons.Camera else B2Icons.Combine, stringResource(R.string.b2_repondre), Rond.Lueur, size = 72.dp, gap = 13.dp,
                        description = stringResource(if (video) R.string.b2_repondre_video else R.string.b2_repondre), onClick = { onRepondre(video) },
                    )
                }
                }
            }
        }
    }
}

/** Appel terminé, ou pas commencé : la raison, en une phrase. */
@Composable
fun FinGroupeView(cid: String, nomCercle: String, message: String, onFermer: () -> Unit) {
    Backdrop(toits = Toits.Conversation, proches = false, anime = false) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 34.dp).navigationBarsPadding().statusBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            PortraitCercle(cid, nomCercle, 144.dp)
            Spacer(Modifier.height(21.dp))
            Text(nomCercle, style = TType.T33, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(8.dp))
            Text(message, style = TType.T16, textAlign = TextAlign.Center, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive })
            Spacer(Modifier.height(34.dp))
            PoliceBornee { GhostButton(stringResource(R.string.fermer), Modifier.widthIn(min = 180.dp), onClick = onFermer) }
        }
    }
}

/** Boutons de hauteur fixe : leur texte grandit jusqu'à 1,3 fois, pour ne jamais être coupé. */
@Composable
private fun PoliceBornee(content: @Composable () -> Unit) {
    val d = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(d.density, d.fontScale.coerceAtMost(1.3f)), content = content)
}

// ------------------------------------------------------------------------------------------------- Feuilles

/** Feuille du bas ; toucher à côté la ferme. */
@Composable
private fun Feuille(titre: String, onFermer: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val mouvement = motionAllowed()
    val place = remember { Animatable(if (mouvement) 0f else 1f) }
    LaunchedEffect(Unit) { place.animateTo(1f, if (mouvement) tween(Mouvement.FEUILLE_MS, easing = Mouvement.Courbe) else snap()) }
    val fermer = stringResource(R.string.fermer)
    Box(Modifier.fillMaxSize().semantics { paneTitle = titre }) {
        Box(
            Modifier.fillMaxSize().graphicsLayer { alpha = place.value }.background(Color(0xB305070D))
                .pointerInput(onFermer) { detectTapGestures { onFermer() } }
                .semantics { contentDescription = fermer; customActions = listOf(CustomAccessibilityAction(fermer) { onFermer(); true }) },
        )
        Column(
            Modifier.align(Alignment.BottomCenter).statusBarsPadding().widthIn(max = 520.dp).fillMaxWidth().padding(8.dp).navigationBarsPadding()
                .graphicsLayer { alpha = place.value; translationY = (1f - place.value) * 55.dp.toPx() }
                .glass(34.dp, fill = Color(0xF2101728)).pointerInput(Unit) { detectTapGestures { } }
                .verticalScroll(rememberScrollState()).padding(horizontal = 21.dp, vertical = 21.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(titre, style = TType.T26, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
            content()
        }
    }
}

@Composable
private fun Phrase(texte: String, color: Color = TColors.Texte2) {
    Text(texte, style = TType.Body.copy(color = color), textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
}

/** Avant d'appeler, ou de rejoindre [enCours] : audio ou vidéo. */
@Composable
fun DepartAppelView(
    nomCercle: String, membres: Int, enCours: Boolean, complet: Boolean, presents: List<String>, relaisSeulement: Boolean,
    onChoix: (video: Boolean) -> Unit, onFermer: () -> Unit,
) {
    Feuille(if (enCours) stringResource(R.string.ag_rejoindre_titre) else stringResource(R.string.ag_appeler_titre, nomCercle), onFermer) {
        when {
            complet -> Phrase(stringResource(R.string.ag_complet_detail, GroupeSignal.MAX))
            enCours -> Phrase(nomsCourts(presents))
            else -> {
                Phrase(stringResource(R.string.ag_appeler_detail))
                if (membres > GroupeSignal.MAX) Phrase(stringResource(R.string.ag_limite, GroupeSignal.MAX))
            }
        }
        if (complet) {
            Spacer(Modifier.height(21.dp))
            PoliceBornee { GhostButton(stringResource(R.string.fermer), Modifier.fillMaxWidth(), onClick = onFermer) }
            return@Feuille
        }
        if (relaisSeulement) Phrase(stringResource(R.string.ag_relais_seul), TColors.OrTexte)
        Spacer(Modifier.height(21.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(55.dp)) {
            BoutonRondLibelle(
                B2Icons.Combine, stringResource(R.string.ag_audio), Rond.Lueur, size = 72.dp, gap = 13.dp,
                description = stringResource(R.string.b1_appel_audio), onClick = { onChoix(false) },
            )
            BoutonRondLibelle(
                B2Icons.Camera, stringResource(R.string.b2_video), Rond.Verre, size = 72.dp, gap = 13.dp,
                description = stringResource(R.string.b1_appel_video), onClick = { onChoix(true) },
            )
        }
        Spacer(Modifier.height(8.dp))
    }
}

/** Fiche d'un participant : 4 emojis à comparer, chemin de la connexion, relance. */
@Composable
fun ParticipantView(p: Participant, onRelancer: () -> Unit, onFermer: () -> Unit) {
    val nom = prenom(p.nom)
    Feuille(nom, onFermer) {
        Spacer(Modifier.height(13.dp))
        if (p.verification.size == 4 && p.phase == PhaseParticipant.CONNECTE) {
            val noms = p.verification.map { it.name }
            val desc = stringResource(R.string.ag_comparer_desc, noms.joinToString(", "))
            // Très grande police : deux par ligne, les noms restent entiers.
            val parLigne = if (LocalDensity.current.fontScale > 1.3f) 2 else 4
            Column(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = desc }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                p.verification.zip(noms).chunked(parLigne).forEach { ligne ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for ((e, n) in ligne) {
                            val forme = RoundedCornerShape(13.dp)
                            Column(
                                Modifier.weight(1f).clip(forme).background(TColors.Or.copy(alpha = 0.08f)).border(1.dp, TColors.Or.copy(alpha = 0.22f), forme).padding(vertical = 10.dp, horizontal = 1.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Box(Modifier.height(with(LocalDensity.current) { 42.sp.toDp() }), contentAlignment = Alignment.Center) { Text(e.glyph, fontSize = 32.sp, lineHeight = 40.sp, maxLines = 1) }
                                Text(n, style = TType.T13.copy(fontSize = 12.sp * (1.5f / LocalDensity.current.fontScale).coerceAtMost(1f), color = TColors.Texte), textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
            Phrase(stringResource(R.string.ag_comparer, nom), TColors.Texte)
        } else if (p.erreur == null) {
            Phrase(stringResource(R.string.ag_comparer_attente))
        }
        when (p.erreur) {
            Erreur.INJOIGNABLE -> Phrase(stringResource(R.string.ag_err_injoignable))
            Erreur.RELAIS_ABSENT -> Phrase(stringResource(R.string.ag_err_relais))
            Erreur.ACCORD_REQUIS -> Phrase(stringResource(R.string.ag_err_accord))
            Erreur.REFUS_SECURITE -> Phrase(stringResource(R.string.ag_err_securite))
            null -> p.relaye?.let { Phrase(stringResource(if (it) R.string.ag_voie_relais else R.string.ag_voie_directe)) }
        }
        Spacer(Modifier.height(21.dp))
        if (p.phase == PhaseParticipant.ECHEC) {
            PoliceBornee { JadeButton(stringResource(if (p.erreur == Erreur.ACCORD_REQUIS) R.string.ag_repondre_accord else R.string.ag_relancer), Modifier.fillMaxWidth(), onClick = onRelancer) }
            Spacer(Modifier.height(8.dp))
        }
        PoliceBornee { GhostButton(stringResource(R.string.fermer), Modifier.fillMaxWidth(), onClick = onFermer) }
    }
}

/** Avant toute connexion directe avec une personne hors de mes contacts. Toucher à côté vaut refus. */
@Composable
fun AccordDirectView(nom: String, onAccepter: () -> Unit, onRefuser: () -> Unit) {
    Feuille(stringResource(R.string.ag_accord_titre, prenom(nom)), onRefuser) {
        Phrase(stringResource(R.string.ag_accord_texte, prenom(nom)), TColors.Texte)
        Spacer(Modifier.height(21.dp))
        PoliceBornee { GhostButton(stringResource(R.string.ag_accord_non), Modifier.fillMaxWidth(), onClick = onRefuser) }
        Spacer(Modifier.height(8.dp))
        PoliceBornee { GhostButton(stringResource(R.string.ag_accord_oui), Modifier.fillMaxWidth(), color = TColors.Or, onClick = onAccepter) }
    }
}

/** Micro refusé : pourquoi il le faut, et comment l'autoriser. [bloque] : Android ne redemandera plus. */
@Composable
fun MicroRefuseView(bloque: Boolean, onAutoriser: () -> Unit, onFermer: () -> Unit) {
    Feuille(stringResource(R.string.micro_refuse), onFermer) {
        Phrase(stringResource(R.string.ag_micro_texte))
        Spacer(Modifier.height(21.dp))
        PoliceBornee { JadeButton(stringResource(if (bloque) R.string.ag_reglages else R.string.ag_micro_autoriser), Modifier.fillMaxWidth(), onClick = onAutoriser) }
        Spacer(Modifier.height(8.dp))
        PoliceBornee { GhostButton(stringResource(R.string.annuler), Modifier.fillMaxWidth(), onClick = onFermer) }
    }
}

// ------------------------------------------------------------------------------------------------- Bandeaux

/** Appel que je peux rejoindre, dans le Cercle et dans la liste. */
data class AppelEnCoursUi(val cid: String, val titre: String, val noms: List<String>, val video: Boolean, val complet: Boolean)

@Composable
fun BandeauAppelEnCours(a: AppelEnCoursUi, onRejoindre: () -> Unit, modifier: Modifier = Modifier) {
    BandeauAppel(
        if (a.video) B2Icons.Camera else B2Icons.Combine, a.titre, nomsCourts(a.noms),
        stringResource(if (a.complet) R.string.ag_complet else R.string.rejoindre), onRejoindre, modifier,
        teinte = if (a.complet) TColors.Texte2 else TColors.Lueur,
    )
}

/** Appel de Cercle manqué, en haut de l'écran. */
@Composable
fun BandeauAppelManque(nomCercle: String, par: String, heure: String, video: Boolean, onRappeler: () -> Unit, onFermer: () -> Unit) {
    BandeauAppel(
        if (video) B2Icons.Camera else B2Icons.Combine, stringResource(R.string.ag_manque, nomCercle), stringResource(R.string.ag_manque_detail, prenom(par), heure),
        stringResource(R.string.rappeler), onRappeler, Modifier.statusBarsPadding().padding(12.dp), teinte = TColors.Or, onFermer = onFermer,
    )
}

@Composable
private fun BandeauAppel(icone: String, titre: String, detail: String, bouton: String, onClick: () -> Unit, modifier: Modifier, teinte: Color, onFermer: (() -> Unit)? = null) {
    Row(
        modifier.fillMaxWidth().glass(20.dp, fill = Color(0xE6101728)).heightIn(min = 60.dp).padding(start = 14.dp, end = 5.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TIcon(icone, tint = teinte, size = 20.dp, stroke = 1.7f)
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
            Text(titre, style = TType.Label, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(detail, style = TType.Small.copy(color = TColors.Texte2), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Box(
            Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 13.dp),
            contentAlignment = Alignment.Center,
        ) { Text(bouton, style = TType.Label.copy(color = if (teinte == TColors.Texte2) TColors.Texte2 else TColors.Lueur), maxLines = 1) }
        if (onFermer != null) {
            val fermer = stringResource(R.string.fermer)
            Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onFermer).semantics { contentDescription = fermer }, contentAlignment = Alignment.Center) {
                TIcon(TIcons.Close, tint = TColors.Texte2, size = 16.dp)
            }
        }
    }
}
