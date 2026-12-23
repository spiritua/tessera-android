package com.spiritua.tessera.ui.components

import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.annotation.StringRes
import com.spiritua.tessera.R
import com.spiritua.tessera.i18n.Tr
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import kotlin.math.cos
import kotlin.math.sin

/** Rosace guillochée (protection) : fines boucles concentriques, discrètes. */
@Composable
fun Rosette(modifier: Modifier = Modifier, color: Color = TColors.Jade, alpha: Float = 0.18f, rings: Int = 3) {
    Canvas(modifier) {
        val c = center
        val base = size.minDimension / 2f
        for (ring in 0 until rings) {
            val r = base * (1f - ring * 0.18f)
            val petals = 18 + ring * 6
            for (k in 0 until petals) {
                val a = (k.toFloat() / petals) * 2f * Math.PI.toFloat()
                drawCircle(
                    color.copy(alpha = alpha * (1f - ring * 0.25f)),
                    radius = r * 0.42f,
                    center = Offset(c.x + cos(a) * r * 0.55f, c.y + sin(a) * r * 0.55f),
                    style = Stroke(width = 0.8f),
                )
            }
        }
    }
}

data class NavTab(val key: String, @StringRes val labelRes: Int, val icon: String, val dash: FloatArray? = null) {
    val label: String get() = Tr.s(labelRes)
}

/** Icônes à contours suggérés de la planche « Système » (traits fins de 1,6 interrompus : le regard referme la forme). */
private object NavIcons {
    const val Messages = "M5 19.5c.9-.6 1.3-1.6 1.3-2.7V9.5A4.5 4.5 0 0 1 10.8 5h6.7A2.5 2.5 0 0 1 20 7.5v7a3 3 0 0 1-3 3H8"
    const val Cercles = "M12 9.6a3.3 3.3 0 1 0-.01 0M6.6 18.6a3.3 3.3 0 1 0-.01 0M17.4 18.6a3.3 3.3 0 1 0-.01 0"
    const val Proches = "M12 4.9a3.6 3.6 0 1 0 0 7.2a3.6 3.6 0 1 0 0-7.2zM5 20a7 7 0 0 1 14 0"
    const val Bouclier = "M12 3.5 19 6v5.6c0 4.2-2.9 7.6-7 8.9-4.1-1.3-7-4.7-7-8.9V6l7-2.5Z"
    const val Ecrire = "M5 19 15.5 8.5M14 5l5 5M5 19l1.2-4.4L16.6 4.2a2.1 2.1 0 0 1 3 3L9.4 17.6Z"
}

/**
 * Onglets de la maquette (planches 06, 07, 16) : Messages · Cercles · [Écrire] · Proches · Bouclier.
 * Mosaïque et Demandes de partage restent ouvertes depuis l'accueil (voir HomeScreen) et par les liens existants.
 */
val MainTabs = listOf(
    NavTab("messages", R.string.nav_messages, NavIcons.Messages, floatArrayOf(9f, 2.2f)),
    NavTab("cercles", R.string.nav_cercles, NavIcons.Cercles, floatArrayOf(15f, 5.5f)),
    NavTab("proches", R.string.nav_proches, NavIcons.Proches, floatArrayOf(17f, 5.6f)),
    NavTab("bouclier", R.string.bouclier, NavIcons.Bouclier, floatArrayOf(13f, 3f)),
)

/**
 * Barre d'onglets « Nuit de Paris » : capsule de verre flottante (68 dp, rayon 34) sous le pouce, 4 onglets et le
 * rond lumière « Écrire » au centre (lois de Hick et de Fitts). [current] : clé de l'onglet actif (vide : aucun).
 */
@Composable
fun NavCapsule(current: String, onTab: (String) -> Unit, onSeal: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(34.dp)
    val write = androidx.compose.ui.res.stringResource(R.string.nav_ecrire)
    Box(modifier.fillMaxWidth().navigationBarsPadding().padding(start = 13.dp, end = 13.dp, bottom = 21.dp, top = 8.dp), contentAlignment = Alignment.Center) {
        Row(
            Modifier.fillMaxWidth().height(68.dp)
                .shadow(13.dp, shape, clip = false, ambientColor = Color.Black.copy(alpha = 0.5f), spotColor = Color.Black.copy(alpha = 0.5f))
                .clip(shape)
                .background(TColors.Capsule)
                .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.06f), Color.White.copy(alpha = 0.01f))))
                .border(1.dp, Color(0x1AD6E0F0), shape)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceAround,
        ) {
            MainTabs.take(2).forEach { TabItem(it, it.key == current) { onTab(it.key) } }
            // « Écrire » : rond lumière au centre, dans la capsule
            Box(
                Modifier.offset(y = (-2).dp).size(55.dp)
                    .shadow(21.dp, CircleShape, clip = false, ambientColor = TColors.Lueur, spotColor = TColors.Lueur)
                    .clip(CircleShape)
                    .background(Brush.verticalGradient(0f to Color(0xFFE6F69A), 0.52f to TColors.Lueur, 1f to TColors.LueurSombre))
                    .background(Brush.radialGradient(listOf(Color(0xBFFFFBE6), Color(0x00FFFBE6)), center = androidx.compose.ui.geometry.Offset(82f, -20f), radius = 120f))
                    .border(1.dp, Color(0x8CFFFBE6), CircleShape)
                    .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onSeal)
                    .semantics { contentDescription = write },
                contentAlignment = Alignment.Center,
            ) { TIcon(NavIcons.Ecrire, tint = TColors.Encre, size = 24.dp, stroke = 1.8f) }
            MainTabs.drop(2).forEach { TabItem(it, it.key == current) { onTab(it.key) } }
        }
    }
}

@Composable
private fun TabItem(tab: NavTab, selected: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.defaultMinSize(minWidth = 55.dp, minHeight = 55.dp).clip(RoundedCornerShape(21.dp))
            .clickable(role = androidx.compose.ui.semantics.Role.Tab, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
    ) {
        TIcon(tab.icon, tint = if (selected) TColors.Ivoire else TColors.Texte3, size = 24.dp, stroke = 1.6f, dash = tab.dash, glow = selected)
        Text(androidx.compose.ui.res.stringResource(tab.labelRes), style = TType.Small.copy(fontSize = 11.sp, lineHeight = 11.sp, fontWeight = FontWeight.SemiBold, color = if (selected) TColors.Ivoire else TColors.Texte3))
    }
}

/** Vrai sur les écrans où la barre d'onglets flotte en bas (fourni par TesseraRoot). */
val LocalNavBarShown = androidx.compose.runtime.compositionLocalOf { false }

/** Hauteur occupée par la barre (8 + 68 + 21 dp, comme NavCapsule) et l'inset de navigation. */
val NAV_BAR_HEIGHT = 97.dp

/**
 * Marge basse à laisser sous un contenu défilant pour que rien ne passe sous la barre d'onglets :
 * hauteur de la barre + inset de navigation quand elle est affichée, 0 sinon.
 */
@Composable
fun navBarInset(): androidx.compose.ui.unit.Dp =
    if (!LocalNavBarShown.current) 0.dp
    else NAV_BAR_HEIGHT + androidx.compose.foundation.layout.WindowInsets.navigationBars
        .asPaddingValues().calculateBottomPadding()

/** Modificateur à placer APRÈS verticalScroll : le contenu se termine au-dessus de la barre d'onglets. */
@Composable
fun Modifier.navBarBottom(): Modifier = this.padding(bottom = navBarInset())

