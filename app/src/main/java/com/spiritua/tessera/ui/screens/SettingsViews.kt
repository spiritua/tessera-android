package com.spiritua.tessera.ui.screens

import com.spiritua.tessera.guetteur.Sensibilite
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spiritua.tessera.R
import com.spiritua.tessera.ui.components.Avatar
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.DangerButton
import com.spiritua.tessera.ui.components.GhostButton
import com.spiritua.tessera.ui.components.GlassCard
import com.spiritua.tessera.ui.components.TIcon
import com.spiritua.tessera.ui.components.TIcons
import com.spiritua.tessera.ui.components.TSwitch
import com.spiritua.tessera.ui.components.Toits
import com.spiritua.tessera.ui.nuit.CarteListe
import com.spiritua.tessera.ui.nuit.EnTeteRetour
import com.spiritua.tessera.ui.nuit.LigneReglage
import com.spiritua.tessera.ui.nuit.MargeCarte
import com.spiritua.tessera.ui.nuit.PiedNuit
import com.spiritua.tessera.ui.nuit.Sep
import com.spiritua.tessera.ui.nuit.TitreSection
import com.spiritua.tessera.ui.theme.Fib
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType

// ============================================================ Planche « Réglages » (Nuit de Paris)

/** État affiché par les Réglages (aucune donnée sensible : préférences et pseudo). */
data class ReglagesUi(
    val name: String,
    val subtitle: String,
    val readVisible: Boolean,
    val shorthand: Boolean,
    val peek: Boolean,
    val biometric: Boolean,
    val wipeOnFails: Boolean,
    /** null : relais indisponible (pas de serveur TURN configuré). */
    val relayOnly: Boolean?,
    /** Relais des appels joignable (sinon, avec [relayOnly], les appels sont refusés). */
    val relaisPret: Boolean = true,
    val mutedCount: Int,
    val devicesCount: Int,
    val version: String,
    val canShowQr: Boolean = true,
    val simple: Boolean = false,
    val guetteur: Boolean = false,
    val guetteurSensibilite: Sensibilite = Sensibilite.HAUTE,
    /** État de la sauvegarde des proches ; null : indisponible (mode démo), ligne absente. */
    val sauvegarde: String? = null,
    val sauvegardeAVerifier: Boolean = false,
    /** « Montrer quand vous écrivez » ; null : indisponible (mode démo, appareil lié), ligne absente. */
    val frappe: Boolean? = null,
)

/** Actions des Réglages : chacune reprend exactement la logique de l'écran d'origine. */
class ReglagesActions(
    val onBack: () -> Unit,
    val onQr: () -> Unit,
    val onReadVisible: (Boolean) -> Unit,
    val onShorthand: (Boolean) -> Unit,
    val onPeek: (Boolean) -> Unit,
    val onBiometric: (Boolean) -> Unit,
    val onWipeOnFails: (Boolean) -> Unit,
    val onRelayOnly: (Boolean) -> Unit,
    val onLexicon: () -> Unit,
    val onDiagnostic: () -> Unit,
    val onLegal: () -> Unit,
    val onDeleteAccount: () -> Unit,
    val onWipe: () -> Unit,
    val onGuide: () -> Unit = {},
    val onSimple: () -> Unit = {},
    val onGuetteur: (Boolean) -> Unit = {},
    val onGuetteurSensibilite: (Sensibilite) -> Unit = {},
    val onAnimal: () -> Unit = {},
    val onSauvegarde: () -> Unit = {},
    val onFrappe: (Boolean) -> Unit = {},
)

/** Carte de profil : avatar 55, nom en Garamond, pseudo, bouton « Mon QR ». */
@Composable
fun ProfilCarte(name: String, subtitle: String, showQr: Boolean, onQr: () -> Unit, onAnimal: () -> Unit = {}) {
    GlassCard(Modifier.fillMaxWidth(), reflet = true, padding = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Fib.S13)) {
            val changer = stringResource(R.string.ani_changer)
            Box(Modifier.clickable(role = Role.Button, onClickLabel = changer, onClick = onAnimal)) { Avatar(name.ifBlank { "?" }, teinteCercle(name), size = 64.dp, allumee = true) }
            Column(Modifier.weight(1f)) {
                Text(name, style = TType.T26.copy(fontSize = 24.sp, lineHeight = 28.sp), maxLines = 1)
                Text(subtitle, style = TType.T13, maxLines = 1)
                Text(stringResource(R.string.ani_changer), style = TType.Label.copy(color = TColors.Lueur), modifier = Modifier.clickable(role = Role.Button, onClick = onAnimal).padding(vertical = 8.dp))
            }
            if (showQr) GhostButton(stringResource(R.string.b3_mon_qr), height = 44.dp, modifier = Modifier.width(96.dp), onClick = onQr)
        }
    }
}

/** Interrupteur à droite d'une ligne de réglage. */
@Composable
private fun Inter(on: Boolean, label: String, enabled: Boolean = true, onChange: (Boolean) -> Unit) =
    TSwitch(on, onChange, enabled = enabled, description = label)

/** Sensibilité du Guetteur : trois choix côte à côte (cibles de 48 dp). */
@Composable
private fun ChoixSensibilite(choix: Sensibilite, onChoix: (Sensibilite) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.guetteur_sensibilite), style = TType.Small)
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(TColors.Champ).padding(4.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for ((s, nom) in listOf(Sensibilite.BASSE to R.string.sensibilite_basse, Sensibilite.MOYENNE to R.string.sensibilite_moyenne, Sensibilite.HAUTE to R.string.sensibilite_haute)) {
                Box(
                    Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).background(if (s == choix) TColors.Nuit3 else Color.Transparent)
                        .selectable(s == choix, role = Role.RadioButton) { onChoix(s) },
                    contentAlignment = Alignment.Center,
                ) { Text(stringResource(nom), style = TType.Label.copy(color = if (s == choix) TColors.Ivoire else TColors.Texte2)) }
            }
        }
    }
}

/**
 * Réglages sans dépendance (captures). [ambiance], [language] et [fastDelivery] : sections qui lisent leurs
 * propres préférences ; [confirmWipe] : carte de confirmation « Tout effacer » ouverte.
 */
@Composable
fun SettingsView(
    ui: ReglagesUi,
    a: ReglagesActions,
    ambiance: @Composable () -> Unit,
    language: @Composable () -> Unit,
    fastDelivery: @Composable () -> Unit,
    confirmWipe: Boolean,
    onConfirmWipe: (Boolean) -> Unit,
) {
    Backdrop(toits = Toits.Bas, lune = false) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            EnTeteRetour(stringResource(R.string.reglages), onBack = a.onBack)
            Column(Modifier.padding(horizontal = MargeCarte).padding(top = Fib.S13, bottom = 21.dp)) {
                ProfilCarte(ui.name, ui.subtitle, ui.canShowQr, a.onQr, a.onAnimal)
                CarteListe(Modifier.padding(top = Fib.S13)) { LigneReglage(stringResource(R.string.guide_reglage), stringResource(R.string.guide_reglage_detail), onClick = a.onGuide, trailing = { TIcon(TIcons.Chevron, tint = TColors.Texte3, size = 18.dp) }) }

                TitreSection(stringResource(R.string.np_ambiance))
                ambiance()

                TitreSection(stringResource(R.string.confidentialite))
                CarteListe {
                    val lu = stringResource(R.string.b3_montrer_lu)
                    LigneReglage(lu, stringResource(R.string.b3_montrer_lu_detail), trailing = { Inter(ui.readVisible, lu, onChange = a.onReadVisible) })
                    Sep()
                    ui.frappe?.let { on ->
                        val frappe = stringResource(R.string.reglage_frappe)
                        LigneReglage(frappe, stringResource(R.string.reglage_frappe_detail), trailing = { Inter(on, frappe, onChange = a.onFrappe) })
                        Sep()
                    }
                    LigneReglage(stringResource(R.string.notifications), value = stringResource(R.string.b3_notif_valeur))
                    Sep()
                    LigneReglage(stringResource(R.string.sourdine_2), stringResource(R.string.par_lien_ou_par_cercle), value = stringResource(R.string.sourdine_3, ui.mutedCount))
                    Sep()
                    fastDelivery()
                    Sep()
                    val ab = stringResource(R.string.ecriture_abregee)
                    LigneReglage(ab, stringResource(R.string.bnjr_espace_bonjour), trailing = { Inter(ui.shorthand, ab, onChange = a.onShorthand) })
                    Sep()
                    LigneReglage(
                        stringResource(R.string.dictionnaire_raccourcis), stringResource(R.string.consultable_seulement_20_094_raccourcis), onClick = a.onLexicon,
                        trailing = { TIcon(TIcons.Chevron, tint = TColors.Texte3, size = 18.dp) },
                    )
                }

                TitreSection(stringResource(R.string.b3_securite))
                CarteListe {
                    val simple = stringResource(R.string.mode_simple)
                    LigneReglage(simple, stringResource(R.string.mode_simple_detail), trailing = { Inter(ui.simple, simple, onChange = { a.onSimple() }) })
                    Sep()
                    val guetteur = stringResource(R.string.guetteur)
                    LigneReglage(guetteur, stringResource(R.string.guetteur_detail), trailing = { Inter(ui.guetteur, guetteur, onChange = a.onGuetteur) })
                    if (ui.guetteur) ChoixSensibilite(ui.guetteurSensibilite, a.onGuetteurSensibilite)
                    Sep()
                    val bio = stringResource(R.string.biometrie)
                    LigneReglage(bio, stringResource(R.string.empreinte_ou_visage_plus_code), trailing = { Inter(ui.biometric, bio, onChange = a.onBiometric) })
                    Sep()
                    val peek = stringResource(R.string.revelation_sous_doigt)
                    LigneReglage(peek, stringResource(R.string.images_textes_image_apparait_sous), trailing = { Inter(ui.peek, peek, onChange = a.onPeek) })
                    Sep()
                    val wipe = stringResource(R.string.effacement_apres_echecs)
                    LigneReglage(wipe, stringResource(R.string.effacement_apres_echecs_detail), trailing = { Inter(ui.wipeOnFails, wipe, onChange = a.onWipeOnFails) })
                    Sep()
                    LigneReglage(stringResource(R.string.ma_note_verrouillage), stringResource(R.string.entendue_sur_mes_vocaux_scelles), value = stringResource(R.string.bruit_brouille))
                    ui.relayOnly?.let { relay ->
                        Sep()
                        val r = stringResource(R.string.appels_toujours_relayer)
                        val detail = if (relay && !ui.relaisPret) R.string.appels_relais_indisponible_detail else R.string.appels_toujours_relayer_detail
                        LigneReglage(r, stringResource(detail), trailing = { Inter(relay, r, onChange = a.onRelayOnly) })
                    }
                    Sep()
                    LigneReglage(stringResource(R.string.captures_enregistrement_ecran), stringResource(R.string.bloques_dans_toute_appli), value = stringResource(R.string.bloque), valueColor = TColors.Or)
                    Sep()
                    LigneReglage(stringResource(R.string.capture_son), stringResource(R.string.vocaux_appels_proteges_autres_applis), value = stringResource(R.string.bloque), valueColor = TColors.Or)
                }

                TitreSection(stringResource(R.string.appareils_fichiers))
                CarteListe {
                    LigneReglage(stringResource(R.string.appareils_lies), stringResource(R.string.tablette_ou_2e_telephone_par), value = "${ui.devicesCount}")
                    Sep()
                    LigneReglage(stringResource(R.string.fichiers_pdf_documents), stringResource(R.string.memes_regles_lecture_limitee_24), value = stringResource(R.string.actives), valueColor = TColors.Lueur)
                }

                TitreSection(stringResource(R.string.compte))
                CarteListe {
                    ui.sauvegarde?.let { etat ->
                        LigneReglage(
                            stringResource(R.string.sauv_titre), stringResource(R.string.sauv_reglage_detail), value = etat,
                            valueColor = if (ui.sauvegardeAVerifier) TColors.Or else TColors.Texte3, onClick = a.onSauvegarde,
                            trailing = { TIcon(TIcons.Chevron, tint = TColors.Texte3, size = 18.dp) },
                        )
                        Sep()
                    }
                    language()
                    Sep()
                    LigneReglage(
                        stringResource(R.string.diag_reglage), stringResource(R.string.diag_reglage_detail), onClick = a.onDiagnostic,
                        trailing = { TIcon(TIcons.Chevron, tint = TColors.Texte3, size = 18.dp) },
                    )
                    Sep()
                    LigneReglage(
                        stringResource(R.string.informations_legales), stringResource(R.string.conditions_confidentialite_suppression_c), onClick = a.onLegal,
                        trailing = { TIcon(TIcons.Chevron, tint = TColors.Texte3, size = 18.dp) },
                    )
                    Sep()
                    LigneReglage(stringResource(R.string.supprimer_mon_compte), danger = true, onClick = a.onDeleteAccount)
                }

                Spacer(Modifier.height(21.dp))
                if (!confirmWipe) {
                    GhostButton(stringResource(R.string.se_deconnecter_tout_effacer_ce), Modifier.fillMaxWidth(), color = TColors.DangerVif) { onConfirmWipe(true) }
                } else {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.tout_effacer), style = TType.T26)
                        Text(stringResource(R.string.cles_code_messages_tout_sera), style = TType.T13, modifier = Modifier.padding(top = Fib.S5))
                        Spacer(Modifier.height(Fib.S13))
                        Row(horizontalArrangement = Arrangement.spacedBy(Fib.S13)) {
                            GhostButton(stringResource(R.string.annuler), Modifier.weight(1f)) { onConfirmWipe(false) }
                            DangerButton(stringResource(R.string.effacer), Modifier.weight(1f), onClick = a.onWipe)
                        }
                    }
                }
                Spacer(Modifier.height(34.dp))
                PiedNuit(stringResource(R.string.b3_pied_reglages, ui.version))
            }
        }
    }
}
