package com.spiritua.tessera.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.spiritua.tessera.R
import com.spiritua.tessera.sauvegarde.CleRecuperation
import com.spiritua.tessera.sauvegarde.SaisieCle
import com.spiritua.tessera.ui.components.Avatar
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.ChampEtat
import com.spiritua.tessera.ui.components.DangerButton
import com.spiritua.tessera.ui.components.GhostButton
import com.spiritua.tessera.ui.components.GlassCard
import com.spiritua.tessera.ui.components.LField
import com.spiritua.tessera.ui.components.LinkButton
import com.spiritua.tessera.ui.components.LueurButton
import com.spiritua.tessera.ui.components.RoundIconButton
import com.spiritua.tessera.ui.components.TIcons
import com.spiritua.tessera.ui.components.Toits
import com.spiritua.tessera.ui.nuit.EnTeteRetour
import com.spiritua.tessera.ui.nuit.MargeCarte
import com.spiritua.tessera.ui.nuit.MessageEtat
import com.spiritua.tessera.ui.theme.Fib
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType

// ============================================================ Sauvegarde des proches (Nuit de Paris)

/** Erreur de saisie de la clé ; [groupe] (1 à 6) : case à entourer. */
data class ErreurCle(val texte: String, val groupe: Int? = null)

/** Demandes renvoyées aux proches restaurés. [envoyees] sur [total] ; [clesChangees] : clé à accepter d'abord. */
data class RenvoiUi(val envoyees: Int, val total: Int, val clesChangees: Int = 0)

data class CercleARejoindreUi(val id: String, val nom: String, val detail: String)

/** Étapes de l'écran, sans dépendance (captures). Les dates sont déjà mises en forme ; [proches] : pseudos. */
sealed interface EtapeSauvegarde {
    data object Attente : EtapeSauvegarde
    data class Indisponible(val texte: String, val reessayer: Boolean) : EtapeSauvegarde
    data class Inactive(val erreur: String? = null, val info: String? = null) : EtapeSauvegarde
    /** Le compte a une sauvegarde que ce téléphone n'utilise pas. */
    data class Existante(val date: String) : EtapeSauvegarde
    data class Cle(val groupes: List<String>, val remplace: Boolean) : EtapeSauvegarde
    data class Confirmer(val saisie: String, val erreur: ErreurCle? = null, val occupe: Boolean = false) : EtapeSauvegarde
    data class Active(
        val date: String,
        val proches: List<String>,
        val enAttente: Boolean = false,
        val occupe: Boolean = false,
        val info: String? = null,
        val erreur: String? = null,
        val suppression: Boolean = false,
        val renvoi: RenvoiUi? = null,
        val cercles: List<CercleARejoindreUi> = emptyList(),
        /** Conflit, copie ancienne, sauvegarde disparue… : décision à prendre. */
        val aVerifier: String? = null,
        val restaurable: Boolean = false,
        val remplacable: Boolean = false,
    ) : EtapeSauvegarde
    data class Saisir(val date: String, val saisie: String, val erreur: ErreurCle? = null, val occupe: Boolean = false) : EtapeSauvegarde
    data class Apercu(val date: String, val proches: Int, val cercles: Int, val erreur: String? = null, val occupe: Boolean = false) : EtapeSauvegarde
    data class Retrouves(val proches: List<String>, val renvoi: RenvoiUi, val cercles: List<CercleARejoindreUi>, val aComparer: List<String> = emptyList()) : EtapeSauvegarde
}

class SauvegardeActions(
    val onCreer: () -> Unit = {},
    val onNotee: () -> Unit = {},
    val onSaisie: (String) -> Unit = {},
    val onConfirmer: () -> Unit = {},
    val onRevoir: () -> Unit = {},
    val onMettreAJour: () -> Unit = {},
    val onSupprimer: (Boolean) -> Unit = {},
    val onSuppressionConfirmee: () -> Unit = {},
    val onCommencerRestauration: () -> Unit = {},
    val onVerifier: () -> Unit = {},
    val onRestaurer: () -> Unit = {},
    val onPlusTard: () -> Unit = {},
    val onOublierCercle: (String) -> Unit = {},
    val onTerminer: () -> Unit = {},
    val onReessayer: () -> Unit = {},
)

private val FormeCase = RoundedCornerShape(10.dp)
private const val PAR_LIGNE = 5
private const val MAX_FENETRES = 15

/** Clé en 2 rangées de 3 groupes (démonstration). [faute] : groupe entouré de rouge. Aucun texte sélectionnable. */
@Composable
private fun CasesCle(groupes: List<String>, faute: Int? = null) {
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        groupes.chunked(3).forEachIndexed { l, rangee ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                rangee.forEachIndexed { c, g ->
                    val n = l * 3 + c + 1
                    val dit = stringResource(R.string.sauv_groupe_lu, n, g.toList().joinToString(" "))
                    Box(
                        Modifier.weight(1f).heightIn(min = 44.dp).clip(FormeCase).background(Color(0x99000000))
                            .then(if (n == faute) Modifier.border(1.5.dp, TColors.DangerVif, FormeCase) else Modifier)
                            .clearAndSetSemantics { contentDescription = dit },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            g.ifEmpty { "·····" }, maxLines = 1, modifier = Modifier.padding(vertical = 10.dp),
                            style = TType.T16.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.06.em, color = if (g.isEmpty()) TColors.Eteint else TColors.Texte),
                        )
                    }
                }
            }
        }
    }
}

/** Les proches à leur fenêtre, avec leur image de profil (ou leur initiale) et leur pseudo. */
@Composable
private fun Fenetres(proches: List<String>) {
    if (proches.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(Fib.S13)) {
        proches.take(MAX_FENETRES).chunked(PAR_LIGNE).forEach { rangee ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                rangee.forEach { nom ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Avatar(nom, teinteCercle(nom), size = 54.dp, allumee = true)
                        Text(nom, style = TType.Aide.copy(color = TColors.Texte2), maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                    }
                }
                repeat(PAR_LIGNE - rangee.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        if (proches.size > MAX_FENETRES) Text(stringResource(R.string.sauv_autres, proches.size - MAX_FENETRES), style = TType.Aide)
    }
}

@Composable
private fun Carte(titre: String, texte: String? = null, contenu: @Composable ColumnScope.() -> Unit = {}) {
    GlassCard(Modifier.fillMaxWidth().padding(bottom = Fib.S13), padding = 16.dp) {
        Text(titre, style = TType.T26)
        if (texte != null) Text(texte, style = TType.T16.copy(color = TColors.Texte2), modifier = Modifier.padding(top = Fib.S5))
        contenu()
    }
}

@Composable
private fun Note(texte: String, couleur: Color = TColors.Texte3) = Text(texte, style = TType.Aide.copy(color = couleur), modifier = Modifier.padding(top = Fib.S8))

@Composable
private fun Principal(texte: String, enabled: Boolean = true, onClick: () -> Unit) =
    LueurButton(texte, Modifier.fillMaxWidth().padding(top = Fib.S13), enabled = enabled, onClick = onClick)

@Composable
private fun Second(texte: String, enabled: Boolean = true, couleur: Color = TColors.Ivoire, onClick: () -> Unit) =
    GhostButton(texte, Modifier.fillMaxWidth().padding(top = Fib.S8), color = couleur, enabled = enabled, onClick = onClick)

/** Champ de la clé : visible (on recopie un papier), sans correction ni suggestion du clavier ; les cases montrent ce qui est compris. */
@Composable
private fun SaisieDeCle(saisie: String, erreur: ErreurCle?, occupe: Boolean, onSaisie: (String) -> Unit, onValider: () -> Unit) {
    CasesCle(SaisieCle.groupes(saisie), erreur?.groupe)
    LField(
        saisie, { if (!occupe) onSaisie(it) }, label = stringResource(R.string.sauv_champ), placeholder = "XXXXX-XXXXX…",
        etat = if (erreur != null) ChampEtat.Erreur else ChampEtat.Repos,
        help = erreur?.texte ?: stringResource(R.string.sauv_compte_signes, SaisieCle.compte(saisie), CleRecuperation.SYMBOLES),
        keyboardType = KeyboardType.Password, imeAction = ImeAction.Done, keyboardActions = KeyboardActions(onDone = { onValider() }), maxLength = 80,
    )
}

@Composable
private fun Renvoi(r: RenvoiUi) {
    if (r.total > 0) {
        Text(stringResource(R.string.sauv_renvoi, r.envoyees, r.total), style = TType.Label, modifier = Modifier.padding(top = Fib.S13))
        Box(Modifier.fillMaxWidth().padding(top = Fib.S8).height(6.dp).clip(RoundedCornerShape(3.dp)).background(TColors.Eteint)) {
            Box(Modifier.fillMaxWidth(r.envoyees.toFloat() / r.total).height(6.dp).clip(RoundedCornerShape(3.dp)).background(TColors.Lueur))
        }
        Note(stringResource(if (r.envoyees + r.clesChangees < r.total) R.string.sauv_renvoi_suite else R.string.sauv_renvoi_fini))
    }
    if (r.clesChangees > 0) Note(pluralStringResource(R.plurals.sauv_cles_changees, r.clesChangees, r.clesChangees), TColors.Or)
}

@Composable
private fun CerclesARejoindre(cercles: List<CercleARejoindreUi>, onOublier: (String) -> Unit) {
    if (cercles.isEmpty()) return
    Carte(stringResource(R.string.sauv_cercles_titre)) {
        cercles.forEach { c ->
            Row(Modifier.fillMaxWidth().padding(top = Fib.S8), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(c.nom, style = TType.T15, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(c.detail, style = TType.Aide)
                }
                RoundIconButton(TIcons.Close, stringResource(R.string.sauv_cercle_retirer, c.nom), tint = TColors.Texte3, iconSize = 18.dp) { onOublier(c.id) }
            }
        }
    }
}

@Composable
private fun CarteActive(e: EtapeSauvegarde.Active, a: SauvegardeActions) {
    if (e.aVerifier != null) {
        Carte(stringResource(R.string.sauv_verifier_titre), e.aVerifier) {
            if (e.restaurable) Principal(stringResource(R.string.sauv_restaurer), !e.occupe, a.onCommencerRestauration)
            if (e.remplacable) Second(stringResource(R.string.sauv_remplacer), !e.occupe, onClick = a.onCreer)
            else Second(stringResource(R.string.sauv_reessayer), !e.occupe, onClick = a.onMettreAJour)
        }
    }
    Carte(
        stringResource(if (e.aVerifier == null) R.string.sauv_active_titre else R.string.sauv_active_ancienne),
        // Les proches montrés sont ceux de ce téléphone : ne pas les dire sauvegardés quand l'envoi est arrêté.
        if (e.aVerifier != null) stringResource(R.string.sauv_arretee_texte) else if (e.proches.isEmpty()) stringResource(R.string.sauv_active_vide) else pluralStringResource(R.plurals.sauv_active_texte, e.proches.size, e.proches.size),
    ) {
        Fenetres(e.proches)
        Note(stringResource(R.string.sauv_maj_le, e.date), TColors.Texte2)
        when {
            e.enAttente -> Note(stringResource(R.string.sauv_attente), TColors.Or)
            e.aVerifier == null -> Note(stringResource(R.string.sauv_maj_auto))
        }
        e.info?.let { Note(it, TColors.Lueur) }
        e.erreur?.let { Note(it, TColors.DangerVif) }
        if (e.aVerifier == null) {
            Principal(stringResource(R.string.sauv_maj), !e.occupe, a.onMettreAJour)
            Second(stringResource(R.string.sauv_changer), !e.occupe, onClick = a.onCreer)
        }
        if (!e.suppression) Second(stringResource(R.string.sauv_supprimer), !e.occupe, TColors.DangerVif) { a.onSupprimer(true) }
    }
    if (e.suppression) {
        Carte(stringResource(R.string.sauv_supprimer_titre), stringResource(R.string.sauv_supprimer_texte)) {
            Row(Modifier.padding(top = Fib.S13), horizontalArrangement = Arrangement.spacedBy(Fib.S13)) {
                GhostButton(stringResource(R.string.annuler), Modifier.weight(1f), enabled = !e.occupe) { a.onSupprimer(false) }
                DangerButton(stringResource(R.string.supprimer), Modifier.weight(1f)) { if (!e.occupe) a.onSuppressionConfirmee() }
            }
        }
    }
    if (e.renvoi != null && e.renvoi.total > 0) Carte(stringResource(R.string.sauv_demandes_titre), stringResource(R.string.sauv_retrouves_texte)) { Renvoi(e.renvoi) }
    CerclesARejoindre(e.cercles, a.onOublierCercle)
}

@Composable
fun SauvegardeView(etape: EtapeSauvegarde, a: SauvegardeActions, onBack: () -> Unit) {
    Backdrop(toits = Toits.Bas, lune = false) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            EnTeteRetour(stringResource(R.string.sauv_titre), stringResource(R.string.sauv_sous_titre), onBack = onBack)
            Column(Modifier.padding(horizontal = MargeCarte).padding(top = Fib.S13, bottom = Fib.S21)) {
                when (val e = etape) {
                    EtapeSauvegarde.Attente -> MessageEtat(stringResource(R.string.chargement))
                    is EtapeSauvegarde.Indisponible -> Carte(stringResource(R.string.sauv_indisponible), e.texte) {
                        if (e.reessayer) Second(stringResource(R.string.sauv_reessayer), onClick = a.onReessayer)
                    }
                    is EtapeSauvegarde.Inactive -> Carte(stringResource(R.string.sauv_inactive_titre), stringResource(R.string.sauv_inactive_texte)) {
                        Note(stringResource(R.string.sauv_inactive_serveur))
                        e.info?.let { Note(it, TColors.Lueur) }
                        e.erreur?.let { Note(it, TColors.DangerVif) }
                        Principal(stringResource(R.string.sauv_activer), onClick = a.onCreer)
                    }
                    is EtapeSauvegarde.Existante -> Carte(stringResource(R.string.sauv_existe_titre), stringResource(R.string.sauv_existe_texte, e.date)) {
                        Principal(stringResource(R.string.sauv_restaurer), onClick = a.onCommencerRestauration)
                        Second(stringResource(R.string.sauv_remplacer), onClick = a.onCreer)
                        Note(stringResource(R.string.sauv_remplacer_note))
                    }
                    is EtapeSauvegarde.Cle -> Carte(stringResource(R.string.sauv_cle_titre), stringResource(R.string.sauv_cle_texte)) {
                        CasesCle(e.groupes)
                        Note(stringResource(R.string.sauv_cle_note))
                        if (e.remplace) Note(stringResource(R.string.sauv_cle_remplace), TColors.Or)
                        Principal(stringResource(R.string.sauv_cle_notee), onClick = a.onNotee)
                    }
                    is EtapeSauvegarde.Confirmer -> Carte(stringResource(R.string.sauv_confirmer_titre), stringResource(R.string.sauv_confirmer_texte)) {
                        SaisieDeCle(e.saisie, e.erreur, e.occupe, a.onSaisie, a.onConfirmer)
                        Principal(stringResource(if (e.occupe) R.string.sauv_occupe else R.string.confirmer), !e.occupe, a.onConfirmer)
                        LinkButton(stringResource(R.string.sauv_revoir), Modifier.fillMaxWidth(), enabled = !e.occupe, onClick = a.onRevoir)
                    }
                    is EtapeSauvegarde.Active -> CarteActive(e, a)
                    is EtapeSauvegarde.Saisir -> Carte(stringResource(R.string.sauv_offre_titre), stringResource(R.string.sauv_offre_texte, e.date)) {
                        SaisieDeCle(e.saisie, e.erreur, e.occupe, a.onSaisie, a.onVerifier)
                        Principal(stringResource(if (e.occupe) R.string.sauv_occupe else R.string.sauv_ouvrir), !e.occupe, a.onVerifier)
                        Second(stringResource(R.string.sauv_plus_tard), !e.occupe, onClick = a.onPlusTard)
                        Note(stringResource(R.string.sauv_plus_tard_note))
                    }
                    is EtapeSauvegarde.Apercu -> Carte(stringResource(R.string.sauv_apercu_titre)) {
                        Text(e.date, style = TType.T20.copy(color = TColors.Or), modifier = Modifier.padding(top = Fib.S8))
                        Text(
                            pluralStringResource(R.plurals.sauv_apercu_proches, e.proches, e.proches) + " · " + pluralStringResource(R.plurals.sauv_apercu_cercles, e.cercles, e.cercles),
                            style = TType.T16, modifier = Modifier.padding(top = Fib.S3),
                        )
                        Note(stringResource(R.string.sauv_apercu_date), TColors.OrTexte)
                        Note(stringResource(R.string.sauv_apercu_suite), TColors.Texte2)
                        e.erreur?.let { Note(it, TColors.DangerVif) }
                        Principal(stringResource(if (e.occupe) R.string.sauv_occupe else R.string.sauv_restaurer), !e.occupe, a.onRestaurer)
                        Second(stringResource(R.string.sauv_plus_tard), !e.occupe, onClick = a.onPlusTard)
                    }
                    is EtapeSauvegarde.Retrouves -> {
                        Carte(stringResource(if (e.proches.isEmpty()) R.string.sauv_retrouves_aucun else R.string.sauv_retrouves_titre)) {
                            Fenetres(e.proches)
                            if (e.renvoi.total > 0) Text(stringResource(R.string.sauv_retrouves_texte), style = TType.T16.copy(color = TColors.Texte2))
                            Renvoi(e.renvoi)
                            if (e.aComparer.isNotEmpty()) Note(stringResource(R.string.sauv_a_comparer, e.aComparer.joinToString(", ") { "@$it" }), TColors.Or)
                        }
                        CerclesARejoindre(e.cercles, a.onOublierCercle)
                        LueurButton(stringResource(R.string.termine), Modifier.fillMaxWidth(), onClick = a.onTerminer)
                    }
                }
            }
        }
    }
}
