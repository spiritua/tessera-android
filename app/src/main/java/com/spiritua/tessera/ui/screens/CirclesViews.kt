package com.spiritua.tessera.ui.screens

import com.spiritua.tessera.ui.components.navBarBottom
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.spiritua.tessera.R
import com.spiritua.tessera.circles.CircleRules
import com.spiritua.tessera.ui.components.Avatar
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.GlassCard
import com.spiritua.tessera.ui.components.LuciolePoint
import com.spiritua.tessera.ui.nuit.BoutonPointille
import com.spiritua.tessera.ui.nuit.CarteListe
import com.spiritua.tessera.ui.nuit.ClesCoffre
import com.spiritua.tessera.ui.nuit.EnTeteOnglet
import com.spiritua.tessera.ui.nuit.LigneListe
import com.spiritua.tessera.ui.nuit.MargeCarte
import com.spiritua.tessera.ui.nuit.MessageEtat
import com.spiritua.tessera.ui.nuit.Sep
import com.spiritua.tessera.ui.theme.Fib
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import kotlin.math.cos
import kotlin.math.sin

// ============================================================ Planche « Cercles » (Nuit de Paris)

/** Teintes sourdes des avatars de Cercle (pastilles de la planche). */
private val TEINTES = listOf(
    Color(0xFF6E5A80), Color(0xFF46608A), Color(0xFF5E7A58), Color(0xFF5E5080), Color(0xFF7A5E52), Color(0xFF4E6474),
)

fun teinteCercle(key: String): Color = TEINTES[(key.hashCode() and 0x7fffffff) % TEINTES.size]

/** Membre affiché dans une constellation : initiale et teinte. */
data class MembreUi(val initial: String, val color: Color, val attend: Boolean = false)

/** Un Cercle tel que la liste l'affiche (aucune donnée sensible : nom choisi, nombre, activité). */
data class CercleUi(
    val id: String,
    val name: String,
    val members: List<MembreUi>,
    /** « 4 membres · message scellé » */
    val detail: String,
    /** Coffre du Cercle : clés nécessaires, détenteurs (null : pas de coffre). */
    val vault: Pair<Int, Int>? = null,
    /** Un message attend d'être ouvert. */
    val unread: Boolean = false,
)

/**
 * Constellation : les membres en cercle autour d'une luciole qui respire, sur un anneau pointillé d'or.
 * 4 membres : haut, droite, bas, gauche (comme la planche) ; au-delà, répartis régulièrement, plus petits au-delà de 8.
 */
@Composable
fun Constellation(members: List<MembreUi>, modifier: Modifier = Modifier, box: Dp = 178.dp, avatar: Dp = 48.dp) {
    val shown = members.take(CircleRules.MAX)
    val taille = if (shown.size > 8) avatar * 0.68f else avatar
    val ring = (box - taille) / 2 - 3.dp
    Box(modifier.size(box)) {
        Box(
            Modifier.fillMaxSize().padding(34.dp * (box / 178.dp)).clip(CircleShape)
                .background(Brush.radialGradient(listOf(TColors.Lueur.copy(alpha = 0.16f), TColors.Lueur.copy(alpha = 0f)))),
        )
        Box(
            Modifier.fillMaxSize().drawBehind {
                drawCircle(
                    TColors.Or.copy(alpha = 0.28f), radius = ring.toPx(), center = center,
                    style = Stroke(1.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(1.dp.toPx(), 7.dp.toPx()))),
                )
            },
        )
        LuciolePoint(Modifier.align(Alignment.Center), breathe = true)
        val n = shown.size
        shown.forEachIndexed { i, m ->
            val a = 2 * Math.PI * i / n.coerceAtLeast(1)
            val dx = ring * sin(a).toFloat()
            val dy = -ring * cos(a).toFloat()
            Box(Modifier.align(Alignment.Center).offset(dx, dy)) { Avatar(m.initial, m.color, size = taille, allumee = m.attend) }
        }
    }
}

/**
 * Liste des Cercles : le premier en vedette (constellation, nom, activité, clés du coffre), les autres en lignes,
 * puis « Nouveau cercle » en pointillé.
 */
@Composable
fun CirclesListView(
    circles: List<CercleUi>,
    invitedCount: Int,
    subtitle: String,
    canCreate: Boolean,
    onBack: (() -> Unit)?,
    onOpen: (String) -> Unit,
    onNew: () -> Unit,
    /** Appels à rejoindre. */
    appels: List<AppelEnCoursUi> = emptyList(),
    onAppel: (String) -> Unit = {},
) {
    Backdrop {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().navBarBottom()) {
            EnTeteOnglet(stringResource(R.string.cercles), subtitle, onBack = onBack)
            Column(Modifier.padding(horizontal = MargeCarte).padding(top = 21.dp, bottom = 34.dp), verticalArrangement = Arrangement.spacedBy(Fib.S13)) {
                appels.forEach { a -> BandeauAppelEnCours(a, { onAppel(a.cid) }) }
                if (invitedCount > 0) {
                    MessageEtat(androidx.compose.ui.res.pluralStringResource(R.plurals.circle_invites_pending_tab, invitedCount, invitedCount))
                }
                val first = circles.firstOrNull()
                if (first == null) {
                    GlassCard(Modifier.fillMaxWidth(), reflet = true, padding = 21.dp) {
                        Text(stringResource(R.string.aucun_cercle), style = TType.T26)
                        Spacer(Modifier.height(Fib.S5))
                        Text(stringResource(R.string.cercle_reunit_3_8_liens), style = TType.T13)
                    }
                } else {
                    GlassCard(Modifier.fillMaxWidth(), reflet = true, padding = 21.dp, onClick = { onOpen(first.id) }) {
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                            Constellation(first.members)
                            Text(first.name, style = TType.T26, textAlign = TextAlign.Center, modifier = Modifier.padding(top = Fib.S13))
                            Text(first.detail, style = TType.T13, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 3.dp))
                            first.vault?.let { (k, n) ->
                                ClesCoffre(k, n, stringResource(R.string.b3_coffre_cles, k, n), Modifier.padding(top = Fib.S13))
                            }
                        }
                    }
                }
                val rest = circles.drop(1)
                if (rest.isNotEmpty()) {
                    CarteListe(vertical = 5.dp) {
                        rest.forEachIndexed { i, c ->
                            if (i > 0) Sep()
                            LigneListe(c.name, c.detail, onClick = { onOpen(c.id) }, leading = { PortraitCercle(c.id, c.name, 52.dp, allumee = c.unread) })
                        }
                    }
                }
                BoutonPointille(stringResource(R.string.nouveau_cercle), enabled = canCreate, onClick = onNew)
            }
        }
    }
}
