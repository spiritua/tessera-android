package com.spiritua.tessera.ui.screens

import com.spiritua.tessera.ui.components.navBarBottom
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.spiritua.tessera.R
import com.spiritua.tessera.ui.components.AvatarNuit
import com.spiritua.tessera.ui.components.B2Icons
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.GhostButton
import com.spiritua.tessera.ui.components.LucioleLogo
import com.spiritua.tessera.ui.components.LueurButton
import com.spiritua.tessera.ui.components.RoundIconButton
import com.spiritua.tessera.ui.components.SeineReflet
import com.spiritua.tessera.ui.components.Segments
import com.spiritua.tessera.ui.components.TIcon
import com.spiritua.tessera.ui.components.TIcons
import com.spiritua.tessera.ui.components.Toits
import com.spiritua.tessera.ui.components.VuEnVrai
import com.spiritua.tessera.ui.components.glass
import com.spiritua.tessera.ui.theme.InterFamily
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType

// =====================================================================================================
// Proches (planche 11) et ajout par QR (planche 12), sans état : ContactScreens.kt les alimente.
// =====================================================================================================

/** État d'un proche dans la liste. */
enum class ProcheEtat { VuEnVrai, ParPseudo, Envoyee }

/** Une ligne de la liste des proches. [handle] : sous-titre (null si le nom est déjà le pseudo). */
data class ProcheLigne(val uid: String, val name: String, val handle: String?, val etat: ProcheEtat, val teinte: Color? = null)

private val NomStyle = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 19.sp, color = TColors.Texte)
private val PseudoStyle = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 18.sp, color = TColors.Texte3)

/**
 * « Vos proches » : deux portes d'entrée (Scanner un QR en face à face, Par @pseudo à distance), les demandes
 * reçues ([demandes]), le panneau @pseudo s'il est ouvert ([pseudoPanel]), puis la liste avec le sceau « Vu en vrai ».
 */
@Composable
fun ProchesView(
    proches: List<ProcheLigne>,
    onScanQr: () -> Unit,
    onPseudo: () -> Unit,
    onProche: (String) -> Unit,
    onBack: (() -> Unit)?,
    demandes: @Composable ColumnScope.() -> Unit = {},
    pseudoPanel: (@Composable ColumnScope.() -> Unit)? = null,
    bottomSpace: Dp = 110.dp,
) {
    Backdrop(toits = Toits.Bas, lune = false) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navBarBottom()
                .padding(start = 13.dp, end = 13.dp, top = margeHaute(42.dp, 21.dp)),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onBack != null) RoundIconButton(TIcons.Back, stringResource(R.string.retour), onClick = onBack)
                Text(stringResource(R.string.b2_vos_proches), style = TType.T33, modifier = Modifier.padding(horizontal = 8.dp))
            }
            Text(stringResource(R.string.b2_proches_sous_titre), style = TType.T13, modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 3.dp))
            Spacer(Modifier.height(21.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                PorteEntree(B2Icons.ScanQr, TColors.Lueur, stringResource(R.string.b2_scanner_un_qr), stringResource(R.string.b2_en_face), lueur = true, onClick = onScanQr)
                PorteEntree(B2Icons.Arobase, TColors.Or2, stringResource(R.string.b2_par_pseudo), stringResource(R.string.b2_a_distance), lueur = pseudoPanel != null, onClick = onPseudo)
            }
            if (pseudoPanel != null) {
                Spacer(Modifier.height(13.dp))
                Column(Modifier.fillMaxWidth().glass().padding(16.dp), content = pseudoPanel)
            }
            Spacer(Modifier.height(13.dp))
            demandes()
            Text(
                pluralStringResource(R.plurals.b2_proches_nombre, proches.size, proches.size).uppercase(),
                style = TType.T11, modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            )
            if (proches.isEmpty()) {
                Text(stringResource(R.string.b2_aucun_proche), style = TType.T13, modifier = Modifier.fillMaxWidth().glass().padding(16.dp))
            } else {
                Column(Modifier.fillMaxWidth().glass().padding(vertical = 5.dp)) {
                    proches.forEachIndexed { i, p ->
                        if (i > 0) SeparateurProche()
                        ProcheRow(p) { onProche(p.uid) }
                    }
                }
            }
            Spacer(Modifier.height(bottomSpace))
        }
    }
}

@Composable
private fun RowScope.PorteEntree(icon: String, tint: Color, title: String, detail: String, lueur: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.weight(1f)
            .glass(edge = if (lueur) TColors.Lueur.copy(alpha = 0.3f) else TColors.FiletVerre)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp),
    ) {
        TIcon(icon, tint = tint, size = 34.dp, stroke = 1.4f)
        Column {
            Text(title, style = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp, color = TColors.Ivoire), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, style = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 20.sp, color = TColors.Texte2), maxLines = 1)
        }
    }
}

@Composable
private fun SeparateurProche() {
    Box(
        Modifier.fillMaxWidth().padding(horizontal = 13.dp).height(1.dp)
            .background(Brush.horizontalGradient(0f to TColors.Zinc2.copy(alpha = 0f), 0.2f to TColors.Zinc2.copy(alpha = 0.14f), 0.8f to TColors.Zinc2.copy(alpha = 0.14f), 1f to TColors.Zinc2.copy(alpha = 0f))),
    )
}

@Composable
private fun ProcheRow(p: ProcheLigne, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 68.dp).clickable(onClick = onClick).padding(horizontal = 13.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(13.dp),
    ) {
        AvatarNuit(p.name, size = 48.dp, color = p.teinte ?: com.spiritua.tessera.ui.components.teinteAvatar(p.handle ?: p.name))
        Column(Modifier.weight(1f)) {
            Text(p.name, style = NomStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (p.handle != null) Text(p.handle, style = PseudoStyle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
        }
        when (p.etat) {
            ProcheEtat.VuEnVrai -> VuEnVrai(stringResource(R.string.b2_vu_en_vrai))
            ProcheEtat.ParPseudo -> Text(stringResource(R.string.b2_ajout_par_pseudo), style = PseudoStyle.copy(fontSize = 12.sp), maxLines = 1)
            ProcheEtat.Envoyee -> Text(stringResource(R.string.b2_demande_envoyee), style = PseudoStyle.copy(fontSize = 12.sp), maxLines = 1)
        }
    }
}

/**
 * Demande reçue : avatar, @pseudo, « veut vous ajouter », Refuser (×) et Accepter (✓, lueur). Après un échec,
 * le message d'erreur s'affiche dessous et le bouton ✓ devient « Réessayer ».
 */
@Composable
fun DemandeProcheView(
    handle: String, viaQr: Boolean, busy: Boolean, error: String?, onAccept: () -> Unit, onRefuse: () -> Unit,
    modifier: Modifier = Modifier, teinte: Color? = null,
) {
    val acceptLabel = stringResource(if (error != null) R.string.diag_reessayer else R.string.accepter)
    Box(modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().glass().padding(horizontal = 16.dp, vertical = 13.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                AvatarNuit(handle, size = 48.dp, color = teinte ?: com.spiritua.tessera.ui.components.teinteAvatar(handle))
                Column(Modifier.weight(1f)) {
                    Text("@$handle", style = NomStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        stringResource(if (viaQr) R.string.b2_a_scanne_qr else R.string.b2_veut_vous_ajouter),
                        style = PseudoStyle, maxLines = 1, modifier = Modifier.padding(top = 3.dp),
                    )
                }
                Box(
                    Modifier.size(48.dp).clip(CircleShape).border(1.dp, Color(0x24D6E0F0), CircleShape)
                        .clickable(enabled = !busy, role = Role.Button, onClick = onRefuse)
                        .semantics { contentDescription = com.spiritua.tessera.i18n.Tr.s(R.string.refuser) },
                    contentAlignment = Alignment.Center,
                ) { TIcon(B2Icons.Croix, tint = TColors.Texte2, size = 18.dp, stroke = 1.8f) }
                Box(
                    Modifier.size(48.dp)
                        .shadow(if (busy) 0.dp else 13.dp, CircleShape, clip = false, ambientColor = TColors.Lueur.copy(alpha = 0.3f), spotColor = TColors.Lueur.copy(alpha = 0.4f))
                        .clip(CircleShape)
                        .background(Brush.verticalGradient(0f to Color(0xFFE6F69A), 0.52f to TColors.Lueur, 1f to TColors.LueurSombre))
                        .border(1.dp, TColors.Coeur.copy(alpha = 0.55f), CircleShape)
                        .clickable(enabled = !busy, role = Role.Button, onClick = onAccept)
                        .semantics { contentDescription = acceptLabel },
                    contentAlignment = Alignment.Center,
                ) {
                    if (busy) Text("…", style = TType.T15.copy(color = TColors.Encre))
                    else TIcon(if (error != null) TIcons.Undo else B2Icons.Coche, tint = TColors.Encre, size = 18.dp, stroke = 2.2f)
                }
            }
            if (error != null) {
                Text(
                    "$error · $acceptLabel", style = TType.T13.copy(color = TColors.Or),
                    modifier = Modifier.padding(start = 61.dp, top = 8.dp).clickable(enabled = !busy, onClick = onAccept),
                )
            }
        }
        SeineReflet(Modifier.align(Alignment.BottomCenter))
    }
}

// ------------------------------------------------------------------------------------------------- Ajout par QR

/** Matrice du QR de contact : correction Q (25 %), pour que le logo posé au centre ne gêne pas la lecture. */
fun qrMatrixLogo(text: String): BitMatrix = QRCodeWriter().encode(
    text, BarcodeFormat.QR_CODE, 0, 0,
    mapOf(
        EncodeHintType.MARGIN to 1,
        EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.Q,
        EncodeHintType.CHARACTER_SET to "UTF-8",
    ),
)

/** Compte à rebours m:ss. */
fun compteARebours(seconds: Int): String {
    val s = seconds.coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

/** Remplace %1$s du gabarit par [value] mis en valeur (or, gras). */
@Composable
private fun avecValeurOr(template: String, value: String): AnnotatedString = remember(template, value) {
    val parts = template.split("%1\$s", limit = 2)
    buildAnnotatedString {
        append(parts[0])
        withStyle(SpanStyle(color = TColors.Or, fontWeight = FontWeight.Bold)) { append(value) }
        if (parts.size > 1) append(parts[1])
    }
}

/**
 * « Ajouter un proche » (planche 12) : onglets Mon QR / Scanner, QR sur carte ivoire (logo Luciole au centre),
 * pseudo, « valable une fois · renouvelé dans m:ss », encart « Vu en vrai », puis le bouton lumière « Scanner le QR
 * de mon proche ». [hidden] : nouveau QR impossible (réseau, quota), le code est masqué jusqu'à « Réessayer ».
 */
@Composable
fun AjoutQrView(
    handle: String,
    payload: String?,
    secondsLeft: Int,
    hidden: Boolean,
    onShowAgain: () -> Unit,
    onBack: () -> Unit,
    onScan: () -> Unit,
) {
    val montrez = stringResource(R.string.b2_qr_montrez)
    val delai = if (hidden) AnnotatedString(stringResource(R.string.b2_qr_masque))
    else avecValeurOr(stringResource(R.string.b2_qr_efface), compteARebours(secondsLeft))
    val sceau = avecValeurOr(stringResource(R.string.b2_qr_sceau), stringResource(R.string.b2_vu_en_vrai))
    Backdrop(toits = Toits.Bas, lune = false) {
        Column(
            Modifier.fillMaxSize().padding(start = 21.dp, end = 21.dp, top = margeHaute(34.dp, 13.dp), bottom = margeBasse(34.dp, 21.dp)),
        ) {
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth().offset(x = (-13).dp), verticalAlignment = Alignment.CenterVertically) {
                    RoundIconButton(TIcons.Back, stringResource(R.string.retour), onClick = onBack)
                    Text(stringResource(R.string.b2_ajouter_proche), style = TType.T26, maxLines = 1)
                }
                Spacer(Modifier.height(21.dp))
                Segments(listOf(stringResource(R.string.b2_mon_qr), stringResource(R.string.b2_scanner)), selected = 0, onSelect = { if (it == 1) onScan() })
                Spacer(Modifier.height(34.dp))
                CarteQr(handle, payload, hidden, onShowAgain)
                Spacer(Modifier.height(21.dp))
                Text("@$handle", style = TType.T26, maxLines = 1)
                Spacer(Modifier.height(5.dp))
                Text(buildAnnotatedString { append(montrez); append("\n"); append(delai) }, style = TType.T13, textAlign = TextAlign.Center)
                Spacer(Modifier.height(21.dp))
                Row(
                    Modifier.fillMaxWidth().glass().padding(horizontal = 16.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(13.dp),
                ) {
                    TIcon(B2Icons.BouclierCoche, tint = TColors.Or, size = 28.dp, stroke = 1.5f)
                    Text(sceau, style = TType.T13, modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(34.dp))
            }
            LueurButton(stringResource(R.string.b2_scanner_qr_proche), Modifier.fillMaxWidth(), icon = B2Icons.ScanLigne, onClick = onScan)
        }
    }
}

private val QrEncre = Color(0xFF141B2A)

/** Carte ivoire du QR : dégradé papier, filet or, halo doré ; logo Luciole sur pastille de nuit au centre. */
@Composable
private fun CarteQr(handle: String, payload: String?, hidden: Boolean, onShowAgain: () -> Unit) {
    val shape = RoundedCornerShape(34.dp)
    Box(
        Modifier
            .drawBehind {
                // Halos : anneau or 8 dp à 8 %, lueur dorée diffuse.
                val r = 34.dp.toPx()
                drawRoundRect(TColors.Or.copy(alpha = 0.08f), Offset(-8.dp.toPx(), -8.dp.toPx()), Size(size.width + 16.dp.toPx(), size.height + 16.dp.toPx()), androidx.compose.ui.geometry.CornerRadius(r + 8.dp.toPx()))
                drawCircle(Brush.radialGradient(listOf(TColors.Or.copy(alpha = 0.12f), TColors.Or.copy(alpha = 0f)), center, size.minDimension * 0.9f), size.minDimension * 0.9f)
            }
            .shadow(21.dp, shape, clip = false, ambientColor = Color.Black.copy(alpha = 0.55f), spotColor = Color.Black.copy(alpha = 0.55f))
            .clip(shape)
            .background(Brush.linearGradient(listOf(Color(0xFFFBF6E6), Color(0xFFEFE6CB)), start = Offset(0f, 0f), end = Offset.Infinite))
            .border(1.dp, TColors.Or.copy(alpha = 0.6f), shape)
            .padding(21.dp)
            .semantics { contentDescription = com.spiritua.tessera.i18n.Tr.s(R.string.b2_qr_de, "@$handle") },
        contentAlignment = Alignment.Center,
    ) {
        // Nouveau QR (expiré ou utilisé) : fondu doux de l'ancien vers le nouveau.
        androidx.compose.animation.Crossfade(
            targetState = payload to hidden,
            animationSpec = androidx.compose.animation.core.tween(700),
            label = "qr",
        ) { (shown, masked) ->
        val matrix = remember(shown) { shown?.let { runCatching { qrMatrixLogo(it) }.getOrNull() } }
        Box(Modifier.size(236.dp), contentAlignment = Alignment.Center) {
            when {
                masked -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(13.dp)) {
                    TIcon(B2Icons.ScanQr, tint = QrEncre.copy(alpha = 0.35f), size = 89.dp, stroke = 1.2f)
                    GhostButton(stringResource(R.string.b2_qr_afficher), Modifier.width(200.dp), height = 48.dp, onClick = onShowAgain)
                }
                matrix == null -> Text(
                    stringResource(if (shown == null) R.string.preparation else R.string.b2_qr_indisponible),
                    style = TType.T13.copy(color = QrEncre.copy(alpha = 0.6f)),
                )
                else -> {
                    Canvas(Modifier.size(236.dp)) {
                        val n = matrix.width
                        val cell = size.minDimension / n
                        for (y in 0 until n) for (x in 0 until n) {
                            if (matrix.get(x, y)) drawRect(QrEncre, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
                        }
                    }
                    Box(
                        Modifier.size(58.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xFFF7F0DA)).padding(3.dp)
                            .clip(RoundedCornerShape(13.dp)).background(TColors.Nuit),
                        contentAlignment = Alignment.Center,
                    ) { LucioleLogo(66.dp, Modifier.requiredSize(66.dp)) }
                }
            }
        }
        }
    }
}
