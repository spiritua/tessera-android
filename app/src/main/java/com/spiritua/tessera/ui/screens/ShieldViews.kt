package com.spiritua.tessera.ui.screens

import com.spiritua.tessera.ui.components.navBarBottom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.spiritua.tessera.R
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.GlassCard
import com.spiritua.tessera.ui.components.LinkButton
import com.spiritua.tessera.ui.components.TIcon
import com.spiritua.tessera.ui.components.TIcons
import com.spiritua.tessera.ui.nuit.BouclierLueurs
import com.spiritua.tessera.ui.nuit.CarteListe
import com.spiritua.tessera.ui.nuit.LigneConstat
import com.spiritua.tessera.ui.nuit.LigneListe
import com.spiritua.tessera.ui.nuit.MargeCarte
import com.spiritua.tessera.ui.nuit.MessageEtat
import com.spiritua.tessera.ui.nuit.PastilleAppareil
import com.spiritua.tessera.ui.nuit.Sep
import com.spiritua.tessera.ui.nuit.TitreSection
import com.spiritua.tessera.ui.theme.Fib
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType

// ============================================================ Planche « Bouclier » (Nuit de Paris)

/** Une protection constatée : texte, méta à droite, [clock] : horloge or (effacement 24 h). */
data class ConstatUi(val text: String, val meta: String? = null, val clock: Boolean = false, val ok: Boolean = true)

/** Un appareil de la liste « Vos appareils ». [onRevoke] null : pas de bouton « Retirer ». */
data class AppareilUi(
    val title: String,
    val detail: String,
    val current: Boolean,
    val tablet: Boolean = false,
    val confirming: Boolean = false,
    val onRevoke: (() -> Unit)? = null,
)

/** En-tête : bouclier de Kanizsa et « Tout est scellé ». */
@Composable
fun ShieldHero(title: String, detail: String) {
    GlassCard(Modifier.fillMaxWidth(), padding = 0.dp) {
        Row(
            Modifier.padding(start = 21.dp, end = 21.dp, top = 21.dp, bottom = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(21.dp),
        ) {
            BouclierLueurs()
            Column(Modifier.weight(1f)) {
                Text(title, style = TType.T26)
                Text(detail, style = TType.T13, modifier = Modifier.padding(top = Fib.S5))
            }
        }
    }
}

/** Liste des protections actives. */
@Composable
fun ShieldChecks(items: List<ConstatUi>) {
    GlassCard(Modifier.fillMaxWidth(), padding = 0.dp) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = Fib.S8)) {
            items.forEach { LigneConstat(it.text, it.meta, it.clock, it.ok) }
        }
    }
}

/** « Vos appareils » : ce téléphone, les appareils liés (« Retirer »), puis le lien « Lier un nouvel appareil ». */
@Composable
fun DevicesView(devices: List<AppareilUi>, note: String?, canLink: Boolean, onLink: (() -> Unit)?, info: String?) {
    TitreSection(stringResource(R.string.b3_vos_appareils))
    CarteListe(vertical = 5.dp) {
        devices.forEachIndexed { i, d ->
            if (i > 0) Sep()
            LigneListe(
                d.title, d.detail,
                leading = { PastilleAppareil(d.current, d.tablet) },
                trailing = {
                    d.onRevoke?.let { revoke ->
                        LinkButton(if (d.confirming) stringResource(R.string.confirmer) else stringResource(R.string.b3_retirer), color = TColors.DangerVif, onClick = revoke)
                    }
                },
            )
        }
    }
    if (note != null) Text(note, style = TType.Aide, modifier = Modifier.padding(horizontal = Fib.S8, vertical = Fib.S8))
    if (onLink != null) {
        LinkButton(stringResource(R.string.b3_lier_nouvel_appareil), Modifier.fillMaxWidth(), color = TColors.Or, enabled = canLink, onClick = onLink)
    }
    info?.let { MessageEtat(it) }
}

/**
 * Écran Bouclier sans dépendance (captures) : en-tête, protections, appareils, puis [extra] (vérifications, outils).
 */
@Composable
fun ShieldView(
    heroTitle: String,
    heroDetail: String,
    checks: List<ConstatUi>,
    devices: @Composable () -> Unit,
    extra: @Composable () -> Unit = {},
) {
    Backdrop {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navBarBottom()) {
            Text(stringResource(R.string.bouclier), style = TType.T33, modifier = Modifier.statusBarsPadding().padding(start = MargeCarte + Fib.S8, top = 34.dp))
            Column(Modifier.padding(horizontal = MargeCarte).padding(top = Fib.S13)) {
                ShieldHero(heroTitle, heroDetail)
                Spacer(Modifier.height(Fib.S13))
                ShieldChecks(checks)
                devices()
                extra()
                // Place pour la capsule de navigation flottante.
                Spacer(Modifier.height(120.dp))
            }
        }
    }
}

/** Petite ligne d'outil (Vérifications, Outils) : libellé, chevron. */
@Composable
fun OutilLigne(label: String, onClick: () -> Unit) {
    com.spiritua.tessera.ui.nuit.LigneReglage(label, onClick = onClick, trailing = { TIcon(TIcons.Chevron, tint = TColors.Texte3, size = 18.dp) })
}
