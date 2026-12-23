package com.spiritua.tessera.ui.components

import com.spiritua.tessera.security.InputRules

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spiritua.tessera.ui.theme.InterFamily
import com.spiritua.tessera.ui.theme.ManropeFamily
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType

/** Fond : noir presque neutre, lueur jade en haut, or en bas (douces). */
@Composable
fun Backdrop(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier
            .fillMaxSize()
            .background(TColors.Bg)
            .drawBehind {
                drawRect(
                    Brush.radialGradient(
                        listOf(TColors.Jade.copy(alpha = 0.16f), Color.Transparent),
                        center = Offset(size.width * 0.2f, -size.height * 0.02f),
                        radius = size.width * 0.95f,
                    ),
                )
                drawRect(
                    Brush.radialGradient(
                        listOf(TColors.Gold.copy(alpha = 0.10f), Color.Transparent),
                        center = Offset(size.width * 0.9f, size.height * 1.02f),
                        radius = size.width * 0.9f,
                    ),
                )
            },
        content = content,
    )
}

/** Verre plat et fin : #141716 + reflet 135° (blanc 5,5 % → 0) + filet blanc 7,5 % + ombre douce. */
fun Modifier.glass(radius: Dp = 22.dp, fill: Color = TColors.Card, edge: Color = Color.White.copy(alpha = 0.075f)): Modifier {
    val shape = RoundedCornerShape(radius)
    return this
        .shadow(14.dp, shape, clip = false, ambientColor = Color.Black.copy(alpha = 0.45f), spotColor = Color.Black.copy(alpha = 0.45f))
        .clip(shape)
        .background(fill)
        .background(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.055f), Color.Transparent), start = Offset.Zero, end = Offset(600f, 600f)))
        .border(BorderStroke(1.dp, edge), shape)
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    radius: Dp = 22.dp,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val m = modifier.glass(
        radius,
        fill = if (selected) TColors.CardSelected else TColors.Card,
        edge = if (selected) TColors.Jade else Color.White.copy(alpha = 0.075f),
    )
    Column(
        (if (onClick != null) m.clickable(onClick = onClick) else m).padding(16.dp),
        content = content,
    )
}

/** Bouton d'action jade, brillant : reflet sur la moitié haute, liseré lumineux, halo. */
@Composable
fun JadeButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier
            .height(54.dp)
            .shadow(if (enabled) 18.dp else 0.dp, shape, clip = false, ambientColor = TColors.Jade.copy(alpha = 0.5f), spotColor = TColors.Jade.copy(alpha = 0.6f))
            .clip(shape)
            .background(if (enabled) Brush.verticalGradient(listOf(TColors.JadeLight, TColors.Jade)) else SolidColor(TColors.Line))
            .drawBehind {
                if (enabled) {
                    drawRect(
                        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.28f), Color.White.copy(alpha = 0.04f))),
                        size = size.copy(height = size.height / 2),
                    )
                }
            }
            .border(1.dp, Color.White.copy(alpha = if (enabled) 0.35f else 0.06f), shape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = TType.Button.copy(color = if (enabled) TColors.Bg else TColors.Muted))
    }
}

@Composable
fun GhostButton(text: String, modifier: Modifier = Modifier, color: Color = TColors.Text, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier
            .height(50.dp)
            .clip(shape)
            .background(TColors.Card)
            .border(1.dp, Color.White.copy(alpha = 0.08f), shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = TType.Label.copy(color = color, fontWeight = FontWeight.Bold))
    }
}

/** Bouton rouge réservé au danger (bloquer, signaler). */
@Composable
fun DangerButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    GhostButton(text, modifier, color = TColors.Danger, onClick = onClick)
}

@Composable
fun TopBar(title: String, subtitle: String? = null, onBack: (() -> Unit)? = null, trailing: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(TColors.Card).border(1.dp, Color.White.copy(alpha = 0.07f), CircleShape)
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) { TIcon(TIcons.Back, tint = TColors.Text, size = 20.dp) }
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = TType.Title)
            if (subtitle != null) Text(subtitle, style = TType.Small)
        }
        trailing()
    }
}

@Composable
fun Avatar(name: String, color: Color, size: Dp = 46.dp, ring: Boolean = false) {
    Box(
        Modifier.size(size).clip(CircleShape)
            .background(Brush.linearGradient(listOf(color, color.copy(alpha = 0.55f))))
            .border(if (ring) 2.dp else 1.dp, if (ring) TColors.Jade else Color.White.copy(alpha = 0.2f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(name.take(1), style = TextStyle(fontFamily = ManropeFamily, fontWeight = FontWeight.ExtraBold, fontSize = (size.value * 0.4f).sp, color = TColors.Bg))
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), style = TType.Caps, modifier = modifier.padding(top = 18.dp, bottom = 8.dp))
}

@Composable
fun Pill(text: String, color: Color = TColors.Jade, modifier: Modifier = Modifier) {
    Box(
        modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.14f)).border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) { Text(text, style = TType.Small.copy(color = color, fontWeight = FontWeight.SemiBold)) }
}

/** Interrupteur fin (verre) ; jade quand actif. */
@Composable
fun TSwitch(checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    val track = if (checked) TColors.Jade else TColors.Line
    Box(
        Modifier.width(46.dp).height(28.dp).clip(RoundedCornerShape(50)).background(track.copy(alpha = if (enabled) 1f else 0.4f))
            .clickable(enabled = enabled) { onChange(!checked) }
            .padding(3.dp),
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(Modifier.size(22.dp).clip(CircleShape).background(if (checked) TColors.Bg else TColors.Text2))
    }
}

/** Champ de saisie en verre. */
@Composable
fun TField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    password: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Next,
    singleLine: Boolean = true,
    leading: String? = null,
    /** Longueur maximale de saisie (par défaut : une ligne 256, multiligne 4 000, mot de passe 128). */
    maxLength: Int = if (password) InputRules.PASSWORD_MAX else if (singleLine) InputRules.SINGLE_LINE_MAX else InputRules.MESSAGE_MAX,
) {
    val shape = RoundedCornerShape(16.dp)
    BasicTextField(
        value = value,
        // Saisie bornée ; hors mot de passe, retrait des caractères de contrôle et bidirectionnels
        // (Trojan Source) et des sauts de ligne excessifs (security/InputRules.kt).
        onValueChange = { v ->
            onValueChange(if (password) InputRules.capChars(v, maxLength) else InputRules.cleanTyping(v, maxLength, multiline = !singleLine))
        },
        singleLine = singleLine,
        textStyle = TextStyle(fontFamily = InterFamily, fontSize = 15.sp, color = TColors.Text),
        cursorBrush = SolidColor(TColors.Jade),
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else keyboardType, imeAction = imeAction),
        modifier = modifier.fillMaxWidth(),
        decorationBox = { inner ->
            Row(
                Modifier.fillMaxWidth().clip(shape).background(TColors.Card).border(1.dp, Color.White.copy(alpha = 0.08f), shape)
                    .padding(horizontal = 16.dp, vertical = 15.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (leading != null) {
                    TIcon(leading, tint = TColors.Muted, size = 18.dp)
                    Spacer(Modifier.width(10.dp))
                }
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Text(placeholder, style = TType.Body.copy(color = TColors.Dim))
                    inner()
                }
            }
        },
    )
}

/** Ligne de réglage : libellé, détail, valeur à droite. */
@Composable
fun SettingRow(label: String, detail: String, value: String? = null, valueColor: Color = TColors.Text2, trailing: (@Composable () -> Unit)? = null, onClick: (() -> Unit)? = null) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(interactionSource = interaction, indication = null, onClick = onClick) else Modifier)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = TType.Label)
            Text(detail, style = TType.Small)
        }
        if (value != null) Text(value, style = TType.Small.copy(color = valueColor, fontWeight = FontWeight.SemiBold))
        trailing?.invoke()
    }
}

/** Forme générique arrondie réutilisée. */
val CardShape: Shape = RoundedCornerShape(22.dp)
