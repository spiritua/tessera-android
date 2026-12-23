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

data class NavTab(val key: String, @StringRes val labelRes: Int, val icon: String) {
    val label: String get() = Tr.s(labelRes)
}

val MainTabs = listOf(
    NavTab("coffre", R.string.coffre, TIcons.Vault),
    NavTab("mosaique", R.string.mosaique, TIcons.Mosaic),
    NavTab("demandes", R.string.demandes, TIcons.Requests),
    NavTab("bouclier", R.string.bouclier, TIcons.Shield),
)

/** Barre d'onglets « Nuit de Paris » : capsule de verre flottante, 4 onglets + bouton lumière central (loi de Hick, Fitts). */
@Composable
fun NavCapsule(current: String, onTab: (String) -> Unit, onSeal: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(34.dp)
    Box(modifier.fillMaxWidth().navigationBarsPadding().padding(start = 13.dp, end = 13.dp, bottom = 13.dp, top = 16.dp), contentAlignment = Alignment.Center) {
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
            Box(Modifier.size(55.dp))
            MainTabs.drop(2).forEach { TabItem(it, it.key == current) { onTab(it.key) } }
        }
        Box(
            Modifier.offset(y = (-21).dp).size(55.dp)
                .shadow(21.dp, CircleShape, clip = false, ambientColor = TColors.Lueur, spotColor = TColors.Lueur)
                .clip(CircleShape)
                .background(Brush.verticalGradient(0f to Color(0xFFE6F69A), 0.52f to TColors.Lueur, 1f to TColors.LueurSombre))
                .background(Brush.radialGradient(listOf(Color(0xBFFFFBE6), Color(0x00FFFBE6)), center = androidx.compose.ui.geometry.Offset(82f, -20f), radius = 120f))
                .border(1.dp, Color(0x8CFFFBE6), CircleShape)
                .clickable(onClick = onSeal),
            contentAlignment = Alignment.Center,
        ) { TIcon(TIcons.Piece, tint = TColors.Encre, size = 26.dp, stroke = 1.8f) }
    }
}

@Composable
private fun TabItem(tab: NavTab, selected: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.defaultMinSize(minWidth = 55.dp, minHeight = 55.dp).clip(RoundedCornerShape(21.dp)).clickable(onClick = onClick).padding(horizontal = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
    ) {
        TIcon(tab.icon, tint = if (selected) TColors.Ivoire else TColors.Texte3, size = 22.dp, stroke = 1.4f, glow = selected)
        Text(tab.label, style = TType.Small.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = if (selected) TColors.Ivoire else TColors.Texte3))
    }
}
