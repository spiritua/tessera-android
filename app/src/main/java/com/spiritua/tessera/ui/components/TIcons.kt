package com.spiritua.tessera.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Icônes maison (traits fins, grille 24), dessinées depuis des chemins SVG : aucune dépendance d'icônes. */
object TIcons {
    const val Vault = "M4 6.5A2.5 2.5 0 0 1 6.5 4h11A2.5 2.5 0 0 1 20 6.5v11a2.5 2.5 0 0 1-2.5 2.5h-11A2.5 2.5 0 0 1 4 17.5zM12 9a3 3 0 1 0 0 6a3 3 0 1 0 0-6zM12 12h3M7 20v1.5M17 20v1.5"
    const val Mosaic = "M4 4h6.5v6.5H4zM13.5 4H20v6.5h-6.5zM4 13.5h6.5V20H4zM13.5 13.5H20V20h-6.5z"
    const val Requests = "M7 7h11l-3-3M17 17H6l3 3"
    const val Shield = "M12 3l7 3v5.5c0 4.6-3 7.9-7 9.5c-4-1.6-7-4.9-7-9.5V6zM9 12l2 2l4-4"
    const val Piece = "M5 7h4c0-3 6-3 6 0h4v4c-3 0-3 6 0 6v3h-4c0-3-6-3-6 0H5v-3c3 0 3-6 0-6z"
    const val Back = "M15 5l-7 7l7 7"
    const val Chevron = "M9 5l7 7l-7 7"
    const val Close = "M6 6l12 12M18 6L6 18"
    const val Check = "M5 12.5l4.5 4.5L19 7"
    const val Lock = "M6 11h12v9H6zM8.5 11V8a3.5 3.5 0 0 1 7 0v3M12 14.5v2.5"
    const val Fingerprint = "M12 3a8 8 0 0 0-8 8v2M20 13v-2a8 8 0 0 0-4-6.9M8 20c1-2 1.5-4.5 1.5-7a2.5 2.5 0 0 1 5 0c0 3-.5 5.5-1.5 8M6 17c.6-1.4 1-3 1-5a5 5 0 0 1 10 0v1M17 16.5c-.2 1.5-.6 3-1.2 4.3"
    const val Phone = "M6.5 4h3l1.5 4l-2 1.5a10 10 0 0 0 5.5 5.5l1.5-2l4 1.5v3a2 2 0 0 1-2 2A15 15 0 0 1 4.5 6a2 2 0 0 1 2-2z"
    const val Video = "M4 7h11v10H4zM15 10.5l5-3v9l-5-3"
    const val Mic = "M9 4.5a3 3 0 0 1 6 0v6a3 3 0 0 1-6 0zM5.5 10.5a6.5 6.5 0 0 0 13 0M12 17v3.5"
    const val Send = "M4 12l16-8l-6 16l-2.5-6.5z"
    const val Plus = "M12 5v14M5 12h14"
    const val Search = "M10.5 4a6.5 6.5 0 1 0 0 13a6.5 6.5 0 1 0 0-13zM15.5 15.5L20 20"
    const val Gear = "M12 9a3 3 0 1 0 0 6a3 3 0 1 0 0-6zM12 2.5v3M12 18.5v3M2.5 12h3M18.5 12h3M5.3 5.3l2.1 2.1M16.6 16.6l2.1 2.1M5.3 18.7l2.1-2.1M16.6 7.4l2.1-2.1"
    const val Bell = "M6 16V11a6 6 0 0 1 12 0v5l1.5 2h-15zM10 20.5a2 2 0 0 0 4 0"
    const val BellOff = "M6 16V11a6 6 0 0 1 12 0v5l1.5 2h-15zM10 20.5a2 2 0 0 0 4 0M4 4l16 16"
    const val Block = "M12 3.5a8.5 8.5 0 1 0 0 17a8.5 8.5 0 1 0 0-17zM6 6l12 12"
    const val Flag = "M6 21V4M6 4h10l-2 4l2 4H6"
    const val Key = "M8 10.5a4 4 0 1 0 0 3M12 12h8M17 12v3M20 12v2"
    const val Qr = "M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h2v2h-2zM18 14h2v2h-2zM14 18h2v2h-2zM18 18h2v2h-2z"
    const val Eye = "M2.5 12s3.5-6.5 9.5-6.5s9.5 6.5 9.5 6.5s-3.5 6.5-9.5 6.5S2.5 12 2.5 12zM12 9a3 3 0 1 0 0 6a3 3 0 1 0 0-6z"
    const val EyeOff = "M2.5 12s3.5-6.5 9.5-6.5s9.5 6.5 9.5 6.5s-3.5 6.5-9.5 6.5S2.5 12 2.5 12zM4 4l16 16"
    const val Play = "M8 5l11 7l-11 7z"
    const val Pause = "M7 5h3.5v14H7zM13.5 5H17v14h-3.5z"
    const val File = "M6 3h8l4 4v14H6zM14 3v4h4M9 13h6M9 16.5h6"
    const val Image = "M4 5h16v14H4zM4 16l5-5l4 4l3-3l4 4M15.5 8.5a1 1 0 1 0 0 .1"
    const val Users = "M9 11a3.5 3.5 0 1 0 0-7a3.5 3.5 0 1 0 0 7zM2.5 20a6.5 6.5 0 0 1 13 0M16 4.3a3.5 3.5 0 0 1 0 6.4M18 14.5a6.5 6.5 0 0 1 3.5 5.5"
    const val Hourglass = "M7 3h10M7 21h10M8 3c0 5 8 5 8 9s-8 4-8 9M16 3c0 5-8 5-8 9s8 4 8 9"
    const val Book = "M5 4.5A1.5 1.5 0 0 1 6.5 3H19v15H6.5A1.5 1.5 0 0 0 5 19.5zM5 19.5A1.5 1.5 0 0 0 6.5 21H19"
    const val Undo = "M9 7L4.5 11.5L9 16M5 11.5h9a5 5 0 0 1 0 10h-2"
    /** Triangle : réservé aux alertes (changement de clé). */
    const val Alert = "M12 4l9 16H3zM12 10v4.5M12 17.5h.01"
    const val Camera = "M4 8h3.5l1.5-2.5h6L16.5 8H20v11H4zM12 10.5a3.5 3.5 0 1 0 0 7a3.5 3.5 0 1 0 0-7z"
    const val Stop = "M7 7h10v10H7z"
    // ---- Nuit de Paris (traits fins de la planche)
    /** Cadenas du sceau « Scellé ». */
    const val Lock2 = "M8 10h8a3 3 0 0 1 3 3v4a3 3 0 0 1-3 3H8a3 3 0 0 1-3-3v-4a3 3 0 0 1 3-3zM8 10V7.5a4 4 0 0 1 8 0V10"
    const val Info = "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18zM12 11v5.5M12 7.6v.3"
    const val AlertCircle = "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18zM12 7.5v5.5M12 16.2v.3"
    const val Mail = "M6 5h12a3 3 0 0 1 3 3v8a3 3 0 0 1-3 3H6a3 3 0 0 1-3-3V8a3 3 0 0 1 3-3zM4 7l8 6l8-6"
    const val CheckFine = "M5 12.5l4.2 4L19 7"
    const val Wifi = "M4 9.5a12 12 0 0 1 16 0M7 13a7.5 7.5 0 0 1 10 0M10 16.4a3 3 0 0 1 4 0M12 19.2v.1"
    const val Backspace = "M8.5 5.5H20v13H8.5L3 12zM11.5 9.5l5 5M16.5 9.5l-5 5"
    const val FingerprintFine = "M12 3.5a8.5 8.5 0 0 1 8.5 8.5M5 6.6A8.5 8.5 0 0 0 3.5 12M8 20a8.5 8.5 0 0 1-1.7-2M8.5 12a3.5 3.5 0 0 1 7 0c0 2.3-.4 4.4-1.4 6.3M12 12c0 3-.8 5.6-2.4 7.6M17 15.3c-.2 1.3-.6 2.6-1.1 3.7M6.5 15.4c.4-1 .5-2.1.5-3.4a5 5 0 0 1 8.4-3.7"
    /** Icônes à contours suggérés (Kanizsa) : bulle, cercles, proche, bouclier. */
    const val Bulle = "M5 19.5c.9-.6 1.3-1.6 1.3-2.7V9.5A4.5 4.5 0 0 1 10.8 5h6.7A2.5 2.5 0 0 1 20 7.5v7a3 3 0 0 1-3 3H8"
    const val Proche = "M12 4.9a3.6 3.6 0 1 0 0 7.2a3.6 3.6 0 1 0 0-7.2zM5 20a7 7 0 0 1 14 0"
    const val BouclierFin = "M12 3.5L19 6v5.6c0 4.2-2.9 7.6-7 8.9c-4.1-1.3-7-4.7-7-8.9V6z"
    const val Smile = "M12 3.5a8.5 8.5 0 1 0 0 17a8.5 8.5 0 1 0 0-17zM8.5 14.5c1.8 2 5.2 2 7 0M9 10h.01M15 10h.01"
}

/**
 * Icône à traits fins. [dash] : trait interrompu (contours suggérés de Kanizsa : le cerveau referme la forme) ;
 * [glow] : halo de lueur de l'icône active.
 */
@Composable
fun TIcon(
    path: String,
    modifier: Modifier = Modifier,
    tint: Color = Color.White,
    size: Dp = 22.dp,
    stroke: Float = 1.7f,
    filled: Boolean = false,
    dash: FloatArray? = null,
    glow: Boolean = false,
) {
    val p: Path = remember(path) { parseSvgPath(path) }
    Canvas(modifier.size(size)) {
        val k = this.size.width / 24f
        if (glow) drawCircle(
            androidx.compose.ui.graphics.Brush.radialGradient(listOf(Color(0x40D0EC68), Color(0x00D0EC68)), center, this.size.width * 0.75f),
            this.size.width * 0.75f,
        )
        scale(k, pivot = Offset.Zero) {
            if (filled) drawPath(p, tint, style = Fill)
            else drawPath(p, tint, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = dash?.let { PathEffect.dashPathEffect(it) }))
        }
    }
}

/** Le « G » de Google, quatre couleurs adoucies (comme sur la maquette). */
@Composable
fun GoogleG(modifier: Modifier = Modifier, size: Dp = 20.dp, enabled: Boolean = true) {
    val parts = remember {
        listOf(
            parseSvgPath("M21.6 12.2c0-.7-.1-1.4-.2-2H12v3.8h5.4a4.6 4.6 0 0 1-2 3v2.5h3.2c1.9-1.7 3-4.3 3-7.3z") to Color(0xFF8FB4F0),
            parseSvgPath("M12 22c2.7 0 5-.9 6.6-2.4l-3.2-2.5c-.9.6-2 1-3.4 1a6 6 0 0 1-5.6-4.1H3.1v2.6A10 10 0 0 0 12 22z") to Color(0xFF9BD3A5),
            parseSvgPath("M6.4 14a6 6 0 0 1 0-3.9V7.5H3.1a10 10 0 0 0 0 9.1L6.4 14z") to Color(0xFFF2D38A),
            parseSvgPath("M12 6c1.5 0 2.9.5 4 1.5l2.9-2.9A10 10 0 0 0 3.1 7.5L6.4 10A6 6 0 0 1 12 6z") to Color(0xFFF29A8E),
        )
    }
    Canvas(modifier.size(size)) {
        scale(this.size.width / 24f, pivot = Offset.Zero) {
            for ((p, c) in parts) drawPath(p, if (enabled) c else Color(0xFF5E6E85), style = Fill)
        }
    }
}

/** Convertit un chemin SVG en Path Compose. */
fun parseSvgPath(d: String): Path {
    val parser = PathParser()
    parser.parsePathString(d)
    return parser.toPath(Path())
}
