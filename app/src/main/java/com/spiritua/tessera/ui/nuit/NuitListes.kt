package com.spiritua.tessera.ui.nuit

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spiritua.tessera.R
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.ui.components.GlassCard
import com.spiritua.tessera.ui.components.RoundIconButton
import com.spiritua.tessera.ui.components.Separateur
import com.spiritua.tessera.ui.components.TIcon
import com.spiritua.tessera.ui.components.TIcons
import com.spiritua.tessera.ui.components.parseSvgPath
import com.spiritua.tessera.ui.theme.Fib
import com.spiritua.tessera.ui.theme.InterFamily
import com.spiritua.tessera.ui.theme.Rayons
import com.spiritua.tessera.ui.theme.SerifFamily
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType

// =====================================================================================================
// Briques « Nuit de Paris » des planches Cercles, Bouclier et Réglages (luciole.css : .ligne, .sep, .r,
// .cle, .btn-verre pointillé, bouclier de Kanizsa). Paquet à part pour ne pas heurter les autres écrans.
// =====================================================================================================

/** Marge horizontale des cartes (13) ; les titres ajoutent 8 (→ 21, marge d'écran). */
val MargeCarte = Fib.S13

/** En-tête d'onglet : grand titre Garamond 33 et sous-titre facultatif (planches Cercles, Bouclier). */
@Composable
fun EnTeteOnglet(title: String, subtitle: String? = null, onBack: (() -> Unit)? = null, trailing: @Composable RowScope.() -> Unit = {}) {
    Column(Modifier.fillMaxWidth().statusBarsPadding().padding(top = if (onBack != null) Fib.S8 else 21.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            if (onBack != null) {
                RoundIconButton(TIcons.Back, Tr.s(R.string.retour), modifier = Modifier.padding(start = 3.dp), onClick = onBack)
            } else {
                Spacer(Modifier.width(MargeCarte + Fib.S8))
            }
            Text(title, style = TType.T33, modifier = Modifier.weight(1f), maxLines = 1)
            trailing()
        }
        if (subtitle != null) {
            Text(
                subtitle, style = TType.T13,
                modifier = Modifier.padding(start = if (onBack != null) 51.dp else MargeCarte + Fib.S8, end = 21.dp, top = 3.dp),
            )
        }
    }
}

/** En-tête d'écran secondaire : retour 48 dp puis titre Garamond 26 (planche Réglages). */
@Composable
fun EnTeteRetour(title: String, subtitle: String? = null, onBack: (() -> Unit)?, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(top = Fib.S13, end = Fib.S8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) RoundIconButton(TIcons.Back, Tr.s(R.string.retour), modifier = Modifier.padding(start = 3.dp), onClick = onBack)
        else Spacer(Modifier.width(MargeCarte + Fib.S8))
        Column(Modifier.weight(1f)) {
            Text(title, style = TType.T26, maxLines = 1)
            if (subtitle != null) Text(subtitle, style = TType.T13.copy(fontSize = 12.sp, lineHeight = 16.sp), maxLines = 2)
        }
        trailing()
    }
}

/** Titre de section (.t11, marges 21/8/8). */
@Composable
fun TitreSection(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), style = TType.T11, modifier = modifier.padding(start = Fib.S8, top = 21.dp, bottom = Fib.S8))
}

/** Carte de liste : verre, lignes séparées par des filets (padding vertical 3 ou 5). */
@Composable
fun CarteListe(modifier: Modifier = Modifier, vertical: Dp = 3.dp, content: @Composable ColumnScope.() -> Unit) {
    GlassCard(modifier.fillMaxWidth(), padding = 0.dp) {
        Column(Modifier.padding(vertical = vertical), content = content)
    }
}

/** Filet de séparation entre deux lignes (.sep). */
@Composable
fun Sep() = Separateur()

/**
 * Ligne de réglage (.r) : 52 dp min, libellé 15/500, détail 12, élément à droite.
 * [value] : valeur grise à droite ; [danger] : libellé rouge (supprimer).
 */
@Composable
fun LigneReglage(
    label: String,
    detail: String? = null,
    value: String? = null,
    valueColor: Color = TColors.Texte3,
    danger: Boolean = false,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Fib.S13),
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = TType.T15.copy(fontWeight = FontWeight.Medium, color = if (danger) TColors.DangerVif else TColors.Texte))
            if (detail != null) Text(detail, style = TType.T13.copy(fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp, color = TColors.Texte3), modifier = Modifier.padding(top = 2.dp))
        }
        if (value != null) Text(value, style = TType.T13.copy(fontSize = 14.sp, color = valueColor), textAlign = TextAlign.End, modifier = Modifier.widthIn(max = 190.dp))
        trailing?.invoke()
    }
}

/** Ligne de liste (.ligne) : 68 dp min, élément de tête, nom 16/600, détail 14 (ou 13), fin de ligne. */
@Composable
fun LigneListe(
    title: String,
    detail: String?,
    modifier: Modifier = Modifier,
    detailColor: Color = TColors.Texte3,
    onClick: (() -> Unit)? = null,
    leading: @Composable () -> Unit,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 68.dp)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = Fib.S13, vertical = Fib.S8),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Fib.S13),
    ) {
        leading()
        Column(Modifier.weight(1f)) {
            Text(title, style = TType.T16.copy(fontWeight = FontWeight.SemiBold, lineHeight = 19.sp), maxLines = 1)
            if (detail != null) Text(detail, style = TType.T13.copy(fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 18.sp, color = detailColor), modifier = Modifier.padding(top = 3.dp))
        }
        trailing()
    }
}

/** Ligne de constat (Bouclier) : coche lueur 20 dp, texte 15/500, méta à droite. [clock] : horloge or. */
@Composable
fun LigneConstat(text: String, meta: String? = null, clock: Boolean = false, ok: Boolean = true) {
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Fib.S13)) {
        when {
            clock -> TIcon(HORLOGE, tint = TColors.Or, size = 20.dp, stroke = 1.6f)
            ok -> TIcon(TIcons.CheckFine, tint = TColors.Lueur, size = 20.dp, stroke = 1.9f)
            else -> TIcon(TIcons.AlertCircle, tint = TColors.Or, size = 20.dp, stroke = 1.6f)
        }
        Text(text, style = TType.T15.copy(fontWeight = FontWeight.Medium), modifier = Modifier.weight(1f))
        if (meta != null) Text(meta, style = TType.Meta)
    }
}

const val HORLOGE = "M12 3.5a8.5 8.5 0 1 0 0 17a8.5 8.5 0 1 0 0-17zM12 7.5V12l3 2"
const val CLE = "M8 8a4 4 0 1 0 0 8a4 4 0 1 0 0-8zM12 12h9M18 12v3"
const val TELEPHONE = "M9.5 3h5A2.5 2.5 0 0 1 17 5.5v13a2.5 2.5 0 0 1-2.5 2.5h-5A2.5 2.5 0 0 1 7 18.5v-13A2.5 2.5 0 0 1 9.5 3zM11 18h2"
const val TABLETTE = "M6.5 4h11A2.5 2.5 0 0 1 20 6.5v11a2.5 2.5 0 0 1-2.5 2.5h-11A2.5 2.5 0 0 1 4 17.5v-11A2.5 2.5 0 0 1 6.5 4zM11 17h2"

/** Pastille ronde 48 dp d'un appareil (lueur pour celui-ci, filet zinc pour les autres). */
@Composable
fun PastilleAppareil(current: Boolean, tablet: Boolean) {
    Box(
        Modifier.size(48.dp).clip(CircleShape)
            .then(if (current) Modifier.background(TColors.Lueur.copy(alpha = 0.10f)) else Modifier)
            .border(1.dp, if (current) TColors.Lueur.copy(alpha = 0.30f) else Color(0x24D6E0F0), CircleShape),
        contentAlignment = Alignment.Center,
    ) { TIcon(if (tablet) TABLETTE else TELEPHONE, tint = if (current) TColors.Lueur else TColors.Texte2, size = 20.dp, stroke = 1.6f) }
}

/**
 * Clés du coffre (.cle) : [k] clés nécessaires en or lumineux, le reste éteint, puis « Coffre : k clés sur n ».
 * Plafonné à 8 pastilles (taille maximale d'un Cercle).
 */
@Composable
fun ClesCoffre(k: Int, n: Int, label: String, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(RoundedCornerShape(Rayons.R21)).background(Color(0x99060912)).padding(horizontal = Fib.S13, vertical = Fib.S8)
            .semantics(mergeDescendants = true) { contentDescription = label },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Fib.S8),
    ) {
        for (i in 0 until n.coerceIn(0, 8)) {
            val on = i < k
            Box(
                Modifier.size(21.dp)
                    .drawBehind { if (on) drawCircle(Brush.radialGradient(listOf(TColors.Or.copy(alpha = 0.40f), TColors.Or.copy(alpha = 0f)), center, size.minDimension * 0.95f), size.minDimension * 0.95f) }
                    .clip(CircleShape)
                    .then(if (on) Modifier.background(TColors.Or.copy(alpha = 0.18f)) else Modifier.border(1.dp, TColors.Zinc2.copy(alpha = 0.3f), CircleShape)),
                contentAlignment = Alignment.Center,
            ) { TIcon(CLE, tint = if (on) TColors.Or else TColors.Zinc, size = 12.dp, stroke = 2.2f) }
        }
        Text(label, style = TType.T13.copy(color = TColors.OrTexte), modifier = Modifier.padding(start = 3.dp))
    }
}

/** Bouton de verre à bord pointillé lueur (« Nouveau cercle »). */
@Composable
fun BoutonPointille(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val shape = RoundedCornerShape(Rayons.R34)
    Box(
        modifier.fillMaxWidth().height(55.dp).clip(shape)
            .background(Color(0xB3111829))
            .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.07f), Color.White.copy(alpha = 0.02f))))
            .drawBehind {
                val w = 1.dp.toPx()
                drawRoundRect(
                    TColors.Lueur.copy(alpha = if (enabled) 0.35f else 0.15f),
                    topLeft = Offset(w / 2, w / 2), size = androidx.compose.ui.geometry.Size(size.width - w, size.height - w),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2),
                    style = Stroke(w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))),
                )
            }
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Fib.S8)) {
            TIcon(TIcons.Plus, tint = if (enabled) TColors.Lueur else TColors.Texte3, size = 20.dp, stroke = 1.7f)
            Text(text, style = TType.Button.copy(color = if (enabled) TColors.LueurClaire else TColors.Texte3))
        }
    }
}

/**
 * Bouclier de Kanizsa : il n'est pas dessiné, il est découpé par trois lueurs (contour subjectif) ; à peine plus
 * clair que le fond, il paraît plus clair qu'il n'est. Coche or au centre. Image fixe (aucune animation).
 */
@Composable
fun BouclierLueurs(modifier: Modifier = Modifier, ok: Boolean = true) {
    val shield = remember { parseSvgPath("M55 8L96 20v32c0 26-17 46-41 56C31 98 14 78 14 52V20Z") }
    val check = remember { parseSvgPath("M40 58l11 11l21-22") }
    val alert = remember { parseSvgPath("M55 42v22M55 74v.5") }
    Canvas(modifier.size(110.dp, 124.dp).semantics { contentDescription = Tr.s(R.string.b3_bouclier_dessin) }) {
        val k = size.width / 110f
        scale(k, pivot = Offset.Zero) {
            for (c in listOf(Offset(14f, 20f), Offset(96f, 20f), Offset(55f, 108f))) {
                drawCircle(
                    Brush.radialGradient(0f to TColors.Coeur, 0.35f to TColors.Lueur, 1f to TColors.HaloVert.copy(alpha = 0f), center = c, radius = 14f),
                    radius = 14f, center = c,
                )
            }
            drawPath(shield, Brush.radialGradient(listOf(Color(0xFF1B2640), Color(0xFF121A2E)), center = Offset(55f, 50f), radius = 62f))
            if (ok) drawPath(check, TColors.Or, style = Stroke(2.4f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            else drawPath(alert, TColors.Or, style = Stroke(2.6f, cap = StrokeCap.Round))
        }
    }
}

/** Pied de page italique (« Luciole 1.0 · fait à Paris, la nuit »). */
@Composable
fun PiedNuit(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = TType.T13.copy(fontFamily = SerifFamily, fontStyle = FontStyle.Italic, fontWeight = FontWeight.Normal, fontSize = 16.sp, color = TColors.Texte3),
        textAlign = TextAlign.Center,
        modifier = modifier.fillMaxWidth(),
    )
}

/** Message d'état sous une action : or (information), rouge (erreur). */
@Composable
fun MessageEtat(text: String, error: Boolean = false, modifier: Modifier = Modifier) {
    Text(
        text,
        style = TType.Aide.copy(color = if (error) TColors.DangerVif else TColors.OrTexte, fontFamily = InterFamily),
        modifier = modifier.padding(horizontal = Fib.S8, vertical = Fib.S5),
    )
}
