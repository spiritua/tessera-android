package com.spiritua.tessera.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spiritua.tessera.ui.theme.InterFamily
import com.spiritua.tessera.ui.theme.SerifFamily
import com.spiritua.tessera.ui.theme.TColors

// =====================================================================================================
// Composants « Nuit de Paris » des écrans d'appel, des proches et de l'ajout par QR (planches 09 à 12).
// Fichier à part : Glass.kt et Theme.kt restent partagés et intouchés.
// =====================================================================================================

/** Icônes des planches 09 à 12 (traits fins, grille 24). */
object B2Icons {
    /** Combiné de la maquette (raccrocher : le même, tourné de 135°). */
    const val Combine = "M6.5 3.8L9 4.4l1.2 3.9l-1.8 1.6a12 12 0 0 0 5.7 5.7l1.6 -1.8l3.9 1.2l.6 2.5c-.3 1.4 -1.6 2.5 -3 2.5C10.3 20 4 13.7 4 6.8c0 -1.4 1.1 -2.7 2.5 -3z"
    const val Micro = "M12 3a3 3 0 0 1 3 3v5a3 3 0 0 1 -6 0V6a3 3 0 0 1 3 -3zM6 11a6 6 0 0 0 12 0M12 17v3"
    const val HautParleur = "M4 9.5h3.5L12 5.5v13l-4.5 -4H4zM15.5 9a4 4 0 0 1 0 6M18 6.5a7.5 7.5 0 0 1 0 11"
    const val Camera = "M6 6.5h6.5a3 3 0 0 1 3 3v5a3 3 0 0 1 -3 3H6a3 3 0 0 1 -3 -3v-5a3 3 0 0 1 3 -3zM15.5 10.5l5 -3v9l-5 -3"
    const val Bulle = TIcons.Bulle
    const val Bas = "M6 9l6 6l6 -6"
    const val Barre = "M4 4l16 16"
    /** Cadre de scan (coins) et QR stylisé. */
    const val ScanQr = "M4 8V5.5A1.5 1.5 0 0 1 5.5 4H8M16 4h2.5A1.5 1.5 0 0 1 20 5.5V8M20 16v2.5a1.5 1.5 0 0 1 -1.5 1.5H16M8 20H5.5A1.5 1.5 0 0 1 4 18.5V16M8 8h3v3H8zM13 8h3v3h-3zM8 13h3v3H8zM13 13h3v3"
    /** Cadre de scan traversé (bouton « Scanner le QR de mon proche »). */
    const val ScanLigne = "M4 8V5.5A1.5 1.5 0 0 1 5.5 4H8M16 4h2.5A1.5 1.5 0 0 1 20 5.5V8M20 16v2.5a1.5 1.5 0 0 1 -1.5 1.5H16M8 20H5.5A1.5 1.5 0 0 1 4 18.5V16M7 12h10"
    const val Arobase = "M12 8a4 4 0 1 0 0 8a4 4 0 1 0 0 -8zM16 8v5.5a2.5 2.5 0 0 0 5 0V12a9 9 0 1 0 -3.5 7.1"
    /** Bouclier coché : sceau « Vu en vrai ». */
    const val BouclierCoche = "M12 3.5L19 6v5.6c0 4.2 -2.9 7.6 -7 8.9c-4.1 -1.3 -7 -4.7 -7 -8.9V6zM9 12l2 2l4 -4"
    const val Croix = "M7 7l10 10M17 7L7 17"
    const val Coche = "M5 12.5l4.2 4L19 7"
}

/** Teintes d'avatar des maquettes (--c), choisies de façon stable d'après le pseudo. */
private val TeintesAvatar = listOf(
    Color(0xFF3B4A3A), Color(0xFF2E3B55), Color(0xFF45384E), Color(0xFF4A3B36), Color(0xFF26324A),
)

fun teinteAvatar(key: String): Color = TeintesAvatar[Math.floorMod(key.lowercase().hashCode(), TeintesAvatar.size)]

/**
 * Avatar des planches (.av) : initiale en Garamond ivoire sur la teinte, reflet radial à 35 % 30 %, filet blanc 10 %.
 * [halo] : filet de lueur et halo doux (avatar de l'appel).
 */
@Composable
fun AvatarNuit(name: String, size: Dp = 48.dp, color: Color = teinteAvatar(name), halo: Boolean = false, modifier: Modifier = Modifier) {
    val initial = name.trim().removePrefix("@").take(1).uppercase()
    Box(
        modifier.size(size)
            .drawBehind {
                if (halo) {
                    val r = this.size.minDimension / 2
                    val glow = r + (r * 0.76f)
                    drawCircle(Brush.radialGradient(listOf(TColors.Lueur.copy(alpha = 0.18f), TColors.Lueur.copy(alpha = 0f)), center, glow), glow)
                }
            }
            .clip(CircleShape)
            .background(color)
            .drawBehind {
                drawRect(
                    Brush.radialGradient(
                        listOf(Color.White.copy(alpha = 0.14f), Color.White.copy(alpha = 0f)),
                        Offset(this.size.width * 0.35f, this.size.height * 0.3f), this.size.minDimension * 0.6f,
                    ),
                )
            }
            .border(1.dp, if (halo) TColors.Halo.copy(alpha = 0.3f) else Color.White.copy(alpha = 0.10f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            initial,
            style = TextStyle(fontFamily = SerifFamily, fontWeight = FontWeight.Medium, fontSize = (size.value * 0.4167f).sp, color = TColors.Ivoire),
        )
    }
}

/** Style d'un bouton rond. */
enum class Rond { Verre, Ivoire, Danger, Lueur }

/**
 * Bouton rond des écrans d'appel : verre (.btn-verre), ivoire (commande active), danger (refuser, raccrocher)
 * ou lueur (répondre, accepter). [label] sert à l'accessibilité.
 */
@Composable
fun BoutonRond(
    icon: String,
    label: String,
    style: Rond,
    modifier: Modifier = Modifier,
    size: Dp = 64.dp,
    iconSize: Dp = 24.dp,
    rotation: Float = 0f,
    barre: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val tint = when (style) {
        Rond.Verre -> TColors.Ivoire
        Rond.Ivoire, Rond.Lueur -> TColors.Encre
        Rond.Danger -> Color(0xFF2A0708)
    }
    val base = modifier.scale(if (pressed) 0.96f else 1f).size(size)
    val shaped = when (style) {
        Rond.Verre -> base
            .shadow(8.dp, CircleShape, clip = false, ambientColor = Color.Black.copy(alpha = 0.35f), spotColor = Color.Black.copy(alpha = 0.35f))
            .clip(CircleShape)
            .background(Color(0xB3111829))
            .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.07f), Color.White.copy(alpha = 0.02f))))
            .border(1.dp, Color(0x24D6E0F0), CircleShape)
        Rond.Ivoire -> base.clip(CircleShape).background(TColors.Ivoire.copy(alpha = 0.92f))
        Rond.Danger -> base
            .shadow(8.dp, CircleShape, clip = false, ambientColor = Color.Black.copy(alpha = 0.4f), spotColor = Color.Black.copy(alpha = 0.4f))
            .clip(CircleShape)
            .background(Brush.verticalGradient(listOf(Color(0xFFFF9C9D), Color(0xFFFF7A7C))))
            .border(1.dp, Color(0x80FFDCDC), CircleShape)
        Rond.Lueur -> base
            .shadow(21.dp, CircleShape, clip = false, ambientColor = TColors.Lueur.copy(alpha = 0.5f), spotColor = TColors.Lueur.copy(alpha = 0.6f))
            .clip(CircleShape)
            .background(Brush.verticalGradient(0f to Color(0xFFE6F69A), 0.52f to TColors.Lueur, 1f to TColors.LueurSombre))
            .drawBehind {
                drawRect(
                    Brush.radialGradient(
                        listOf(TColors.Coeur.copy(alpha = 0.75f), TColors.Coeur.copy(alpha = 0f)),
                        center = Offset(this.size.width / 2, -this.size.height * 0.2f), radius = this.size.height * 0.85f,
                    ),
                )
            }
            .border(1.dp, TColors.Coeur.copy(alpha = 0.55f), CircleShape)
    }
    Box(
        shaped
            .clickable(interactionSource = source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        TIcon(icon, tint = tint, size = iconSize, stroke = if (style == Rond.Verre) 1.6f else 1.8f, modifier = Modifier.rotateIcon(rotation))
        if (barre) TIcon(B2Icons.Barre, tint = tint, size = iconSize, stroke = 1.8f)
    }
}

private fun Modifier.rotateIcon(deg: Float): Modifier = if (deg == 0f) this else this.rotate(deg)

/** Bouton rond et son libellé dessous (13 sp, texte 2). */
@Composable
fun BoutonRondLibelle(
    icon: String,
    label: String,
    style: Rond,
    modifier: Modifier = Modifier,
    size: Dp = 64.dp,
    gap: Dp = 8.dp,
    description: String = label,
    rotation: Float = 0f,
    barre: Boolean = false,
    onClick: () -> Unit,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        BoutonRond(icon, description, style, size = size, iconSize = if (size >= 72.dp) 30.dp else 24.dp, rotation = rotation, barre = barre, onClick = onClick)
        Spacer(Modifier.height(gap))
        Text(label, style = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 13.sp, color = TColors.Texte2), maxLines = 1)
    }
}

/** Mot de vérification (.mot) : Garamond 20, ivoire, encart or. */
@Composable
fun MotVerification(text: String, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(13.dp)
    Box(
        modifier.clip(shape).background(TColors.Or.copy(alpha = 0.08f)).border(1.dp, TColors.Or.copy(alpha = 0.22f), shape)
            .padding(horizontal = 13.dp, vertical = 8.dp),
    ) {
        Text(text, style = TextStyle(fontFamily = SerifFamily, fontWeight = FontWeight.Medium, fontSize = 20.sp, lineHeight = 22.sp, color = TColors.Ivoire))
    }
}

/** Pastille de réponse rapide (.chip) : 44 dp, verre fumé. */
@Composable
fun PuceReponse(text: String, modifier: Modifier = Modifier, description: String = text, onClick: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Box(
        modifier.height(44.dp).clip(shape).background(Color(0xB3101728)).border(1.dp, Color(0x1FD6E0F0), shape)
            .clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = description }
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 14.sp, color = TColors.Texte), maxLines = 1)
    }
}

/** Sceau « Vu en vrai » : bouclier coché or, 11 sp. */
@Composable
fun VuEnVrai(text: String, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        TIcon(B2Icons.BouclierCoche, tint = TColors.Or, size = 13.dp, stroke = 2f)
        Text(text, style = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, lineHeight = 11.sp, color = TColors.Or), maxLines = 1)
    }
}

/** Sélecteur à deux segments (role=tablist) : capsule sombre, segment actif ivoire translucide. */
@Composable
fun Segments(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val outer = RoundedCornerShape(27.dp)
    Row(
        modifier.fillMaxWidth().clip(outer).background(Color(0xB3060912)).border(1.dp, Color(0x14D6E0F0), outer).padding(5.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        options.forEachIndexed { i, label -> Segment(label, i == selected) { onSelect(i) } }
    }
}

@Composable
private fun RowScope.Segment(label: String, on: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Box(
        Modifier.weight(1f).height(44.dp).clip(shape)
            .then(if (on) Modifier.background(TColors.Ivoire.copy(alpha = 0.12f)).border(1.dp, TColors.Ivoire.copy(alpha = 0.2f), shape) else Modifier)
            .clickable(onClick = onClick)
            .semantics { role = Role.Tab; selected = on },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label, textAlign = TextAlign.Center, maxLines = 1,
            style = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 14.sp, color = if (on) TColors.Ivoire else TColors.Texte2),
        )
    }
}
