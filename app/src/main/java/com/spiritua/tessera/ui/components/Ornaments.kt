package com.spiritua.tessera.ui.components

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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

data class NavTab(val key: String, @StringRes val labelRes: Int, val icon: String) {
    val label: String get() = Tr.s(labelRes)
}

val MainTabs = listOf(
    NavTab("coffre", R.string.coffre, TIcons.Vault),
    NavTab("mosaique", R.string.mosaique, TIcons.Mosaic),
    NavTab("demandes", R.string.demandes, TIcons.Requests),
    NavTab("bouclier", R.string.bouclier, TIcons.Shield),
)

/** Capsule de navigation en verre dépoli, flottante : 4 onglets + bouton central jade « Sceller ». */
@Composable
fun NavCapsule(current: String, onTab: (String) -> Unit, onSeal: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(30.dp)
    Box(modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
        Row(
            Modifier.fillMaxWidth().height(68.dp)
                .shadow(22.dp, shape, clip = false, ambientColor = Color.Black.copy(alpha = 0.6f), spotColor = Color.Black.copy(alpha = 0.6f))
                .clip(shape)
                .background(TColors.Capsule)
                .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.06f), Color.Transparent)))
                .border(1.dp, Color.White.copy(alpha = 0.09f), shape)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            MainTabs.take(2).forEach { TabItem(it, it.key == current) { onTab(it.key) } }
            Box(Modifier.size(56.dp))
            MainTabs.drop(2).forEach { TabItem(it, it.key == current) { onTab(it.key) } }
        }
        Box(
            Modifier.size(58.dp)
                .shadow(18.dp, CircleShape, clip = false, ambientColor = TColors.Jade, spotColor = TColors.Jade)
                .clip(CircleShape)
                .background(Brush.verticalGradient(listOf(TColors.JadeLight, TColors.Jade)))
                .border(1.dp, Color.White.copy(alpha = 0.4f), CircleShape)
                .clickable(onClick = onSeal),
            contentAlignment = Alignment.Center,
        ) { TIcon(TIcons.Piece, tint = TColors.Bg, size = 26.dp, stroke = 2f) }
    }
}

@Composable
private fun TabItem(tab: NavTab, selected: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        TIcon(tab.icon, tint = if (selected) TColors.Jade else TColors.Muted, size = 22.dp)
        Text(tab.label, style = TType.Small.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = if (selected) TColors.Text else TColors.Muted))
    }
}
