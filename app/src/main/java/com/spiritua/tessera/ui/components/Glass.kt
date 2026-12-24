package com.spiritua.tessera.ui.components

import com.spiritua.tessera.ui.theme.motionAllowed
import androidx.compose.animation.core.snap
import android.os.Build
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.spiritua.tessera.security.InputRules
import com.spiritua.tessera.ui.theme.Fib
import com.spiritua.tessera.ui.theme.InterFamily
import com.spiritua.tessera.ui.theme.Rayons
import com.spiritua.tessera.ui.theme.SerifFamily
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType

// =====================================================================================================
// Composants « Nuit de Paris » (planche Système). Les noms historiques (Backdrop, GlassCard, JadeButton,
// GhostButton, TField, TSwitch…) sont conservés : les écrans non refaits prennent le nouveau style.
// =====================================================================================================

/** Fond de toute l'appli : le ciel vivant (voir Sky.kt). */
@Composable
fun Backdrop(
    modifier: Modifier = Modifier,
    toits: Toits = Toits.Bas,
    lune: Boolean = true,
    proches: Boolean = true,
    anime: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) = SkyBackdrop(modifier, toits, lune, proches, anime, content)

/** Verre fumé : #101728 à 78 %, reflet à 158°, filet zinc 10 %, liseré clair en haut, ombre douce. */
private val VerreFond = Color(0xC7101728)
private val VerreFonce = Color(0xC7090D18)

fun Modifier.glass(radius: Dp = Rayons.R21, fill: Color = VerreFond, edge: Color = TColors.FiletVerre): Modifier {
    val shape = RoundedCornerShape(radius)
    return this
        .shadow(13.dp, shape, clip = false, ambientColor = Color.Black.copy(alpha = 0.42f), spotColor = Color.Black.copy(alpha = 0.42f))
        .clip(shape)
        .background(fill)
        .drawBehind {
            // Reflet à 158° : blanc 6,5 % → 1,2 % à 46 % → 0
            drawRect(
                Brush.linearGradient(
                    0f to Color.White.copy(alpha = 0.065f), 0.46f to Color.White.copy(alpha = 0.012f), 1f to Color.Transparent,
                    start = Offset(size.width * 0.31f, 0f), end = Offset(size.width * 0.69f, size.height),
                ),
            )
            // Liseré intérieur clair en haut (inset 0 1px 0 rgba(255,255,255,.07))
            drawLine(Color.White.copy(alpha = 0.07f), Offset(radius.toPx() * 0.6f, 1.dp.toPx()), Offset(size.width - radius.toPx() * 0.6f, 1.dp.toPx()), 1.dp.toPx())
        }
        .border(BorderStroke(1.dp, edge), shape)
}

/**
 * Carte de verre fumé. Android 12 et plus : une couche laiteuse floutée par RenderEffect (statique, jamais animée)
 * donne la profondeur du verre dépoli ; avant : repli sobre (dégradé translucide et liseré fin). La carte suit la
 * parallaxe (8 dp). [reflet] : filet doré de Seine sous la carte. [dark] : verre plus foncé.
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    radius: Dp = Rayons.R21,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
    reflet: Boolean = false,
    dark: Boolean = false,
    padding: Dp = 18.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val parallax = LocalParallax.current
    val shape = RoundedCornerShape(radius)
    val edge = if (selected) TColors.Lueur.copy(alpha = 0.45f) else TColors.FiletVerre
    Box(
        modifier.graphicsLayer {
            translationX = parallax.x * 8.dp.toPx()
            translationY = parallax.y * 8.dp.toPx()
        },
        propagateMinConstraints = true,
    ) {
        Box(Modifier.matchParentSize().glass(radius, fill = if (dark) VerreFonce else if (selected) Color(0xB31A2032) else VerreFond, edge = edge))
        Box(Modifier.matchParentSize().clip(shape)) { FrostLayer() }
        Column(
            (if (onClick != null) Modifier.clip(shape).clickable(onClick = onClick) else Modifier).padding(padding),
            content = content,
        )
        if (reflet) SeineReflet(Modifier.align(Alignment.BottomCenter))
    }
}

/** Couche laiteuse du verre dépoli : RenderEffect (API 31+) sur une couche statique, sinon dégradés. */
@Composable
private fun BoxScope.FrostLayer() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Box(
            Modifier.matchParentSize()
                .graphicsLayer { renderEffect = BlurEffect(21.dp.toPx(), 21.dp.toPx(), TileMode.Decal) }
                .drawBehind {
                    drawCircle(TColors.Ivoire.copy(alpha = 0.05f), size.minDimension * 0.55f, Offset(size.width * 0.18f, 0f))
                    drawCircle(TColors.Zinc2.copy(alpha = 0.04f), size.minDimension * 0.5f, Offset(size.width * 0.9f, size.height))
                },
        )
    } else {
        Box(
            Modifier.matchParentSize().drawBehind {
                drawRect(Brush.radialGradient(listOf(TColors.Ivoire.copy(alpha = 0.035f), Color.Transparent), Offset(size.width * 0.18f, 0f), size.minDimension * 0.7f))
            },
        )
    }
}

/** Filet doré « reflet de Seine » sous une carte. */
@Composable
fun SeineReflet(modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxWidth().padding(horizontal = Fib.S21).height(1.dp).offset(y = 0.5.dp)
            .background(Brush.horizontalGradient(listOf(TColors.Or.copy(alpha = 0f), TColors.Or.copy(alpha = 0.55f), TColors.Or.copy(alpha = 0f)))),
    )
}

// ------------------------------------------------------------------------------------------------- Boutons

private val Pill = RoundedCornerShape(Rayons.R34)

@Composable
private fun pressScale(source: MutableInteractionSource): Float {
    val pressed by source.collectIsPressedAsState()
    return animateFloatAsState(if (pressed) 0.98f else 1f, tween(120), label = "appui").value
}

/**
 * Bouton lumière (action principale). Effet Craik-O'Brien-Cornsweet : bord intérieur plus clair puis chute nette —
 * l'œil attribue la lumière du bord à toute la surface. Halo de lueur, ombre portée.
 */
@Composable
fun LueurButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: String? = null,
    height: Dp = 55.dp,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val s = pressScale(source)
    Box(
        modifier
            .scale(s)
            .height(height)
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .shadow(if (enabled) 8.dp else 0.dp, Pill, clip = false, ambientColor = Color.Black.copy(alpha = 0.45f), spotColor = Color.Black.copy(alpha = 0.45f))
            .shadow(if (enabled) 21.dp else 0.dp, Pill, clip = false, ambientColor = TColors.Lueur.copy(alpha = 0.5f), spotColor = TColors.Lueur.copy(alpha = 0.6f))
            .clip(Pill)
            .background(
                if (enabled) Brush.verticalGradient(0f to Color(0xFFE6F69A), 0.52f to TColors.Lueur, 1f to TColors.LueurSombre)
                else Brush.verticalGradient(listOf(Color(0xFFBFCB8E), Color(0xFFA9B67C))),
            )
            .drawBehind {
                // Reflet chaud en haut (radial 120 % × 140 % à 50 % −20 %)
                drawRect(
                    Brush.radialGradient(
                        listOf(TColors.Coeur.copy(alpha = if (enabled) 0.75f else 0.35f), TColors.Coeur.copy(alpha = 0f)),
                        center = Offset(size.width / 2, -size.height * 0.2f), radius = size.height * 0.85f,
                    ),
                )
                // Chute nette en bas (inset 0 −3px 8px rgba(120,150,40,.35))
                drawRect(
                    Brush.verticalGradient(listOf(Color.Transparent, Color(0x5978962B)), startY = size.height - 8.dp.toPx(), endY = size.height),
                    topLeft = Offset(0f, size.height - 8.dp.toPx()), size = Size(size.width, 8.dp.toPx()),
                )
            }
            .border(1.dp, TColors.Coeur.copy(alpha = if (enabled) 0.55f else 0.25f), Pill)
            .clickable(interactionSource = source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Fib.S8)) {
            if (icon != null) TIcon(icon, tint = TColors.Encre, size = 20.dp, stroke = 1.8f)
            Text(text, style = TType.Button.copy(color = TColors.Encre), textAlign = TextAlign.Center, maxLines = 1)
        }
    }
}

/** Ancien nom : l'action principale devient le bouton lumière. */
@Composable
fun JadeButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) =
    LueurButton(text, modifier, enabled, onClick = onClick)

/** Bouton or : valeur, sécurité (rare). Même construction Cornsweet que le bouton lumière. */
@Composable
fun OrButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, icon: String? = null, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val s = pressScale(source)
    Box(
        modifier
            .scale(s)
            .height(55.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .shadow(if (enabled) 8.dp else 0.dp, Pill, clip = false, ambientColor = Color.Black.copy(alpha = 0.45f), spotColor = Color.Black.copy(alpha = 0.45f))
            .shadow(if (enabled) 18.dp else 0.dp, Pill, clip = false, ambientColor = TColors.Or.copy(alpha = 0.45f), spotColor = TColors.Or.copy(alpha = 0.5f))
            .clip(Pill)
            .background(Brush.verticalGradient(0f to Color(0xFFF5DFA6), 0.52f to TColors.Or, 1f to Color(0xFFD2AE62)))
            .drawBehind {
                drawRect(
                    Brush.radialGradient(listOf(Color(0xBFFFF3CF), Color(0x00FFF3CF)), Offset(size.width / 2, -size.height * 0.2f), size.height * 0.85f),
                )
            }
            .border(1.dp, Color(0x99FFF3CF), Pill)
            .clickable(interactionSource = source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Fib.S8)) {
            if (icon != null) TIcon(icon, tint = TColors.Encre, size = 20.dp, stroke = 1.8f)
            Text(text, style = TType.Button.copy(color = Color(0xFF231A06)), maxLines = 1)
        }
    }
}

/** Bouton fantôme (verre) : action secondaire. [color] : couleur du libellé. */
@Composable
fun GhostButton(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = TColors.Ivoire,
    enabled: Boolean = true,
    height: Dp = 55.dp,
    leading: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val s = pressScale(source)
    Box(
        modifier
            .scale(s)
            .height(height)
            .graphicsLayer { alpha = if (enabled) 1f else 0.5f }
            .shadow(8.dp, Pill, clip = false, ambientColor = Color.Black.copy(alpha = 0.35f), spotColor = Color.Black.copy(alpha = 0.35f))
            .clip(Pill)
            .background(Color(0xB3111829))
            .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.07f), Color.White.copy(alpha = 0.02f))))
            .drawBehind { drawLine(Color.White.copy(alpha = 0.08f), Offset(size.height / 2, 1.dp.toPx()), Offset(size.width - size.height / 2, 1.dp.toPx()), 1.dp.toPx()) }
            .border(1.dp, Color(0x24D6E0F0), Pill)
            .clickable(interactionSource = source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Fib.S13)) {
            leading?.invoke()
            Text(text, style = TType.Button.copy(color = if (color == TColors.Text) TColors.Ivoire else color), maxLines = 1)
        }
    }
}

/** Bouton lien (sans fond) : sortie discrète, cible 48 dp. */
@Composable
fun LinkButton(text: String, modifier: Modifier = Modifier, color: Color = TColors.Texte2, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(Rayons.R13))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = TType.Button.copy(color = if (enabled) color else TColors.Texte3, fontWeight = FontWeight.Medium), maxLines = 1)
    }
}

/** Bouton de danger (bloquer, retirer, supprimer) : rose plein, encre bordeaux. */
@Composable
fun DangerButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val s = pressScale(source)
    Box(
        modifier
            .scale(s)
            .height(55.dp)
            .shadow(8.dp, Pill, clip = false, ambientColor = Color.Black.copy(alpha = 0.4f), spotColor = Color.Black.copy(alpha = 0.4f))
            .clip(Pill)
            .background(Brush.verticalGradient(listOf(Color(0xFFFF9C9D), Color(0xFFFF7A7C))))
            .border(1.dp, Color(0x80FFDCDC), Pill)
            .clickable(interactionSource = source, indication = null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = TType.Button.copy(color = Color(0xFF2A0708)), maxLines = 1)
    }
}

/** Bouton rond 48 dp sans fond (retour, actions d'en-tête). */
@Composable
fun RoundIconButton(icon: String, description: String, modifier: Modifier = Modifier, tint: Color = TColors.Texte, iconSize: Dp = 22.dp, onClick: () -> Unit) {
    Box(
        modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { TIcon(icon, tint = tint, size = iconSize, stroke = 1.7f) }
}

// ------------------------------------------------------------------------------------------------- En-têtes, listes

@Composable
fun TopBar(title: String, subtitle: String? = null, onBack: (() -> Unit)? = null, trailing: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(start = if (onBack != null) 8.dp else Fib.S21, end = Fib.S13, top = Fib.S13, bottom = Fib.S8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            RoundIconButton(TIcons.Back, com.spiritua.tessera.i18n.Tr.s(com.spiritua.tessera.R.string.retour), onClick = onBack)
            Spacer(Modifier.width(Fib.S5))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = TType.T26, maxLines = 1)
            if (subtitle != null) Text(subtitle, style = TType.T13, maxLines = 1)
        }
        trailing()
    }
}

/** Fenêtre haussmannienne : arrondie en haut, presque droite en bas. */
fun formeFenetre(size: Dp): RoundedCornerShape = RoundedCornerShape(topStart = size * 0.43f, topEnd = size * 0.43f, bottomStart = size * 0.12f, bottomEnd = size * 0.12f)

/**
 * Avatar : la fenêtre du proche, à son initiale. [allumee] : un message attend, la fenêtre s'éclaire (jamais « en
 * ligne »). [ring] : filet de lueur.
 */
@Composable
fun Avatar(name: String, color: Color, size: Dp = 48.dp, ring: Boolean = false, allumee: Boolean = false) {
    val k by animateFloatAsState(if (allumee) 1f else 0f, if (motionAllowed()) tween(700) else snap(), label = "fenetre")
    val forme = formeFenetre(size)
    val eteint = lerpColor(color, TColors.Nuit3, 0.45f)
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(size * 0.86f, size)
                .drawBehind {
                    if (k > 0f) drawCircle(Brush.radialGradient(listOf(Color(0xFFF0B651).copy(alpha = 0.42f * k), Color(0x00F0B651)), center, this.size.height * 0.85f), this.size.height * 0.85f)
                }
                .clip(forme)
                .background(Brush.verticalGradient(listOf(lerpColor(eteint, Color(0xFFFFE7A8), k), lerpColor(eteint, Color(0xFFE9A94A), k))))
                .drawBehind {
                    // Croisée de la fenêtre
                    val trait = lerpColor(Color.White, Color(0xFF7A4A12), k).copy(alpha = 0.10f + 0.14f * k)
                    drawLine(trait, Offset(this.size.width / 2, 0f), Offset(this.size.width / 2, this.size.height), 1.dp.toPx())
                    drawLine(trait, Offset(0f, this.size.height * 0.36f), Offset(this.size.width, this.size.height * 0.36f), 1.dp.toPx())
                }
                .border(if (ring) 2.dp else 1.dp, if (ring) TColors.Lueur else lerpColor(Color.White.copy(alpha = 0.16f), Color(0xFFFFE9B5), k), forme),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                name.removePrefix("@").take(1).uppercase(),
                style = TextStyle(fontFamily = SerifFamily, fontWeight = FontWeight.Medium, fontSize = (size.value * 0.42f).sp, color = lerpColor(TColors.Ivoire, Color(0xFF3E2406), k)),
            )
        }
    }
}

private fun lerpColor(a: Color, b: Color, t: Float) = androidx.compose.ui.graphics.lerp(a, b, t)

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), style = TType.T11, modifier = modifier.padding(top = Fib.S21, bottom = Fib.S8))
}

/** Pastille : texte 11 sur teinte à 8 %, filet à 28 %. */
@Composable
fun Pill(text: String, color: Color = TColors.Lueur, modifier: Modifier = Modifier) {
    Box(
        modifier.clip(RoundedCornerShape(Rayons.R21)).background(color.copy(alpha = 0.08f)).border(1.dp, color.copy(alpha = 0.28f), RoundedCornerShape(Rayons.R21))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) { Text(text, style = TType.Small.copy(color = color, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)) }
}

/** Sceau « Scellé » : or, toujours visible là où un contenu est protégé. */
@Composable
fun Sceau(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier.height(21.dp).clip(RoundedCornerShape(Rayons.R21)).background(TColors.Or.copy(alpha = 0.08f))
            .border(1.dp, TColors.Or.copy(alpha = 0.28f), RoundedCornerShape(Rayons.R21)).padding(start = 5.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        TIcon(TIcons.Lock2, tint = TColors.Or, size = 13.dp, stroke = 2f)
        Text(text, style = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, letterSpacing = 0.04.em, color = TColors.Or))
    }
}

/** Interrupteur 52 × 32 : éteint zinc, allumé lueur (le bouton devient lanterne). */
@Composable
fun TSwitch(checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true, description: String? = null) {
    val knob by animateDpAsState(if (checked) 23.dp else 3.dp, tween(220, easing = FastOutSlowInEasing), label = "inter")
    val shape = RoundedCornerShape(32.dp)
    Box(
        Modifier.width(52.dp).height(32.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .clip(shape)
            .background(if (checked) TColors.Lueur.copy(alpha = 0.28f) else TColors.Zinc2.copy(alpha = 0.22f))
            .border(1.dp, if (checked) TColors.Lueur.copy(alpha = 0.5f) else Color(0x1AD6E0F0), shape)
            .clickable(enabled = enabled, role = Role.Switch) { onChange(!checked) }
            .semantics { if (description != null) contentDescription = description },
    ) {
        Box(
            Modifier.offset(x = knob, y = 3.dp).size(24.dp)
                .drawBehind { if (checked) drawCircle(TColors.Lueur.copy(alpha = 0.35f), size.minDimension * 0.9f) }
                .clip(CircleShape).background(if (checked) TColors.Coeur else Color(0xFFC8D0DC)),
        )
    }
}

/**
 * Point de lumière « luciole » (6 dp) : cœur chaud et halos. [gold] : luciole dorée (récompense rare).
 * [breathe] : respiration à 6 cycles par minute (cohérence cardiaque), coupée si « Supprimer les animations ».
 */
@Composable
fun LuciolePoint(modifier: Modifier = Modifier, size: Dp = 6.dp, gold: Boolean = false, breathe: Boolean = false) {
    val motion = com.spiritua.tessera.ui.theme.motionAllowed()
    val phase = if (breathe && motion) {
        val tr = androidx.compose.animation.core.rememberInfiniteTransition(label = "respire")
        tr.animateFloat(
            0f, 1f,
            androidx.compose.animation.core.infiniteRepeatable(tween(com.spiritua.tessera.ui.theme.Mouvement.RESPIRATION_MS, easing = androidx.compose.animation.core.LinearEasing)),
            label = "respire",
        ).value
    } else 0.45f
    // 0 → 45 % : monte, 45 % → 100 % : redescend (sinus, ease-in-out)
    val k = if (phase < 0.45f) phase / 0.45f else 1f - (phase - 0.45f) / 0.55f
    val e = (1 - kotlin.math.cos(Math.PI * k).toFloat()) / 2f
    val alpha = 0.6f + 0.4f * e
    val scale = 0.92f + 0.14f * e
    val core = if (gold) Color(0xFFFFF3CF) else TColors.Coeur
    val halo = if (gold) TColors.Or else TColors.Lueur
    Box(
        modifier.size(size).graphicsLayer { this.alpha = alpha; scaleX = scale; scaleY = scale }
            .drawBehind {
                val r = this.size.minDimension / 2
                val c = center
                drawCircle(Brush.radialGradient(listOf(halo.copy(alpha = 0.18f), halo.copy(alpha = 0f)), c, r * 8f), r * 8f, c)
                drawCircle(Brush.radialGradient(listOf(halo.copy(alpha = 0.5f), halo.copy(alpha = 0f)), c, r * 3.6f), r * 3.6f, c)
                drawCircle(Brush.radialGradient(listOf(core.copy(alpha = 0.85f), core.copy(alpha = 0f)), c, r * 1.9f), r * 1.9f, c)
                drawCircle(core, r, c)
            },
    )
}

/** Petit point éteint (étape à venir, chiffre non saisi). */
@Composable
fun PointEteint(modifier: Modifier = Modifier, size: Dp = 6.dp, filled: Boolean = false) {
    Box(
        modifier.size(size).clip(CircleShape)
            .then(if (filled) Modifier.background(TColors.Eteint) else Modifier.border(1.dp, TColors.Zinc, CircleShape)),
    )
}

/** Frise de ferronnerie fine (filets dorés et point central), séparateur « ou ». */
@Composable
fun Ferronnerie(modifier: Modifier = Modifier) {
    Box(
        modifier.height(5.dp).drawBehind {
            val w = size.width
            fun fade(a: Float) = Brush.horizontalGradient(listOf(TColors.Or.copy(alpha = 0f), TColors.Or.copy(alpha = a), TColors.Or.copy(alpha = a), TColors.Or.copy(alpha = 0f)))
            drawLine(fade(0.28f), Offset(0f, 1.5.dp.toPx()), Offset(w, 1.5.dp.toPx()), 1.dp.toPx())
            drawLine(fade(0.14f), Offset(0f, 3.5.dp.toPx()), Offset(w, 3.5.dp.toPx()), 1.dp.toPx())
            drawCircle(TColors.Or.copy(alpha = 0.55f), 1.5.dp.toPx(), Offset(w / 2, size.height / 2))
        },
    )
}

/** Séparateur « ou » entre deux frises. */
@Composable
fun OrDivider(text: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Fib.S13)) {
        Ferronnerie(Modifier.weight(1f))
        Text(text, style = TType.T13.copy(color = TColors.Texte3))
        Ferronnerie(Modifier.weight(1f))
    }
}

/** Encart doré (conseil, information rassurante). */
@Composable
fun EncartOr(modifier: Modifier = Modifier, icon: String = TIcons.Info, radius: Dp = Rayons.R13, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(radius)
    Row(
        modifier.fillMaxWidth().clip(shape).background(TColors.Or.copy(alpha = 0.07f)).border(1.dp, TColors.Or.copy(alpha = 0.22f), shape)
            .padding(horizontal = 16.dp, vertical = Fib.S13),
        horizontalArrangement = Arrangement.spacedBy(Fib.S13),
    ) {
        TIcon(icon, tint = TColors.Or, size = 20.dp, stroke = 1.6f, modifier = Modifier.padding(top = 1.dp))
        Column(Modifier.weight(1f), content = content)
    }
}

// ------------------------------------------------------------------------------------------------- Champs

/** État visuel d'un champ (4 états de la planche ; « Saisie en cours » vient du focus). */
enum class ChampEtat { Repos, Ok, Erreur }

/**
 * Champ « Nuit de Paris » : libellé au-dessus, boîte 55 dp rayon 13, icône à gauche, signe à droite, aide dessous.
 * Mêmes règles de saisie que l'ancien TField (InputRules : longueur bornée, caractères de contrôle et
 * bidirectionnels retirés hors mot de passe).
 */
@Composable
fun LField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String = "",
    etat: ChampEtat = ChampEtat.Repos,
    help: String? = null,
    leading: String? = null,
    prefix: String? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    password: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Next,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = true,
    maxLength: Int = if (password) InputRules.PASSWORD_MAX else if (singleLine) InputRules.SINGLE_LINE_MAX else InputRules.MESSAGE_MAX,
    showPasswordLabel: String = "",
    hidePasswordLabel: String = "",
    /** Texte de message : les jetons « :code: » de [value] sont montrés comme des emojis dessinés. */
    emojis: Boolean = false,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    var visible by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(Rayons.R13)
    val border = when {
        etat == ChampEtat.Erreur -> TColors.DangerVif.copy(alpha = 0.75f)
        focused -> TColors.Lueur.copy(alpha = 0.65f)
        etat == ChampEtat.Ok -> TColors.Lueur.copy(alpha = 0.35f)
        else -> TColors.FiletChamp
    }
    val ring = when {
        etat == ChampEtat.Erreur -> TColors.DangerVif.copy(alpha = 0.10f)
        focused -> TColors.Lueur.copy(alpha = 0.12f)
        else -> Color.Transparent
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Fib.S8)) {
        if (label != null) Text(label, style = TType.Libelle)
        val style = TextStyle(fontFamily = InterFamily, fontSize = 16.sp, lineHeight = 22.sp, color = TColors.Texte)
        val options = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else keyboardType, imeAction = imeAction, autoCorrectEnabled = !password && keyboardType == KeyboardType.Text)
        val decoration: @Composable (@Composable () -> Unit) -> Unit = { inner ->
            Row(
                Modifier.fillMaxWidth()
                    .drawBehind {
                        if (ring.alpha > 0f) {
                            val g = 3.dp.toPx()
                            drawRoundRect(ring, Offset(-g, -g), Size(size.width + 2 * g, size.height + 2 * g), CornerRadius(Rayons.R13.toPx() + g))
                            if (focused && etat != ChampEtat.Erreur) {
                                drawRoundRect(
                                    Brush.radialGradient(listOf(TColors.Lueur.copy(alpha = 0.10f), Color.Transparent), center, size.width * 0.6f),
                                    Offset(-21.dp.toPx(), -21.dp.toPx()), Size(size.width + 42.dp.toPx(), size.height + 42.dp.toPx()), CornerRadius(34.dp.toPx()),
                                )
                            }
                        }
                    }
                    .defaultMinSize(minHeight = 55.dp)
                    .clip(shape)
                    .background(TColors.Champ)
                    .drawWithContent {
                        drawContent()
                        // Ombre intérieure en haut (inset 0 1px 3px rgba(0,0,0,.5))
                        drawRect(Brush.verticalGradient(listOf(Color(0x80000000), Color.Transparent), endY = 3.dp.toPx()), size = Size(size.width, 3.dp.toPx()))
                    }
                    .border(1.dp, border, shape)
                    .padding(start = 18.dp, end = if (password || trailing != null) 5.dp else 13.dp, top = if (singleLine) 0.dp else 15.dp, bottom = if (singleLine) 0.dp else 15.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Fib.S13),
            ) {
                if (leading != null) TIcon(leading, tint = TColors.Zinc2, size = 20.dp, stroke = 1.6f)
                if (prefix != null) Text(prefix, style = TType.T16.copy(color = TColors.Texte3))
                Box(Modifier.weight(1f).padding(vertical = if (singleLine) 16.dp else 0.dp)) {
                    if (value.isEmpty()) Text(placeholder, style = TType.T16.copy(color = TColors.Placeholder), maxLines = 1)
                    inner()
                }
                trailing?.invoke(this)
                if (password) {
                    RoundIconButton(
                        if (visible) TIcons.EyeOff else TIcons.Eye,
                        if (visible) hidePasswordLabel else showPasswordLabel,
                        tint = TColors.Zinc2, iconSize = 20.dp, modifier = Modifier.size(44.dp),
                    ) { visible = !visible }
                }
            }
        }
        if (emojis) com.spiritua.tessera.ui.emoji.EmojiTokenField(
            value = value, onValueChange = onValueChange, textStyle = style, maxLength = maxLength, multiline = !singleLine,
            modifier = Modifier.fillMaxWidth(), interactionSource = source, keyboardOptions = options, keyboardActions = keyboardActions, decorationBox = decoration,
        ) else BasicTextField(
            value = value,
            onValueChange = { v ->
                onValueChange(if (password) InputRules.capChars(v, maxLength) else InputRules.cleanTyping(v, maxLength, multiline = !singleLine))
            },
            singleLine = singleLine,
            interactionSource = source,
            textStyle = style,
            cursorBrush = SolidColor(TColors.Lueur),
            visualTransformation = if (password && !visible) PasswordVisualTransformation('•') else VisualTransformation.None,
            keyboardOptions = options,
            keyboardActions = keyboardActions,
            modifier = Modifier.fillMaxWidth(),
            decorationBox = decoration,
        )
        if (help != null) Aide(help, etat)
    }
}

/** Ligne d'aide sous un champ (couleur selon l'état). */
@Composable
fun Aide(text: String, etat: ChampEtat = ChampEtat.Repos, modifier: Modifier = Modifier, textAlign: TextAlign? = null) {
    Text(
        text,
        style = TType.Aide.copy(color = when (etat) { ChampEtat.Erreur -> TColors.DangerVif; ChampEtat.Ok -> TColors.Lueur; else -> TColors.Texte3 }),
        modifier = modifier,
        textAlign = textAlign,
    )
}

/** Ancien champ : mêmes paramètres, nouvelle apparence (sans libellé). */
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
    emojis: Boolean = false,
) = LField(
    value, onValueChange, modifier, placeholder = placeholder, leading = leading, password = password, keyboardType = keyboardType,
    imeAction = imeAction, singleLine = singleLine, maxLength = maxLength,
    showPasswordLabel = com.spiritua.tessera.i18n.Tr.s(com.spiritua.tessera.R.string.np_afficher_mdp),
    hidePasswordLabel = com.spiritua.tessera.i18n.Tr.s(com.spiritua.tessera.R.string.np_masquer_mdp),
    emojis = emojis,
)

/** Ligne de réglage : libellé, détail, valeur à droite (cible ≥ 48 dp). */
@Composable
fun SettingRow(label: String, detail: String, value: String? = null, valueColor: Color = TColors.Text2, trailing: (@Composable () -> Unit)? = null, onClick: (() -> Unit)? = null) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 55.dp)
            .then(if (onClick != null) Modifier.clickable(interactionSource = interaction, indication = null, onClick = onClick) else Modifier)
            .padding(vertical = Fib.S8),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Fib.S13),
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = TType.T15)
            Text(detail, style = TType.T13)
        }
        if (value != null) Text(value, style = TType.T13.copy(color = valueColor, fontWeight = FontWeight.SemiBold))
        trailing?.invoke()
    }
}

/** Forme générique arrondie réutilisée. */
val CardShape: Shape = RoundedCornerShape(Rayons.R21)

/** Contour fin réutilisable (cartes de liste). */
fun Modifier.filet(radius: Dp = Rayons.R21, alpha: Float = 0.10f): Modifier =
    this.border(1.dp, Color(0xFFD6E0F0).copy(alpha = alpha), RoundedCornerShape(radius))

/** Trait de séparation de liste qui s'efface sur les bords. */
@Composable
fun Separateur(modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxWidth().padding(horizontal = Fib.S13).height(1.dp).background(
            Brush.horizontalGradient(0f to TColors.Zinc2.copy(alpha = 0f), 0.2f to TColors.Zinc2.copy(alpha = 0.14f), 0.8f to TColors.Zinc2.copy(alpha = 0.14f), 1f to TColors.Zinc2.copy(alpha = 0f)),
        ),
    )
}

/** Dessin utilitaire : contour arrondi fin (pour icônes de bouton). */
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.strokeRound(color: Color, r: Float, w: Float) =
    drawRoundRect(color, cornerRadius = CornerRadius(r), style = Stroke(w))
