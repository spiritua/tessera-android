package com.spiritua.tessera.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.googlefonts.Font
import androidx.compose.ui.text.googlefonts.GoogleFont
import androidx.compose.ui.unit.sp
import com.spiritua.tessera.R

/** Charte « Impression de sécurité » + pureté Cocktail Apprentis : verre plat, fin, lisse et brillant. */
object TColors {
    val Bg = Color(0xFF0A0C0B)
    val Deep = Color(0xFF070908)
    val Card = Color(0xFF141716)
    val CardSelected = Color(0xFF1C1A14)
    val Line = Color(0xFF2A2F2D)
    val Jade = Color(0xFF2ED3A0)
    val JadeLight = Color(0xFF5FE3B8)
    val Gold = Color(0xFFD8BE7A)
    val Steel = Color(0xFF4C8BD6)
    val Lilac = Color(0xFF9C8CE0)
    /** Rouge réservé au danger (bloquer, signaler). */
    val Danger = Color(0xFFFF6B6E)
    val Text = Color(0xFFF3F5F4)
    val Text2 = Color(0xFFA4ABA7)
    val Muted = Color(0xFF88918C)
    val Dim = Color(0xFF5F6863)
    val Capsule = Color(0xB8181B1A) // rgba(24,27,26,.72)
}

private val provider = GoogleFont.Provider(
    providerAuthority = "com.google.android.gms.fonts",
    providerPackage = "com.google.android.gms",
    certificates = R.array.com_google_android_gms_fonts_certs,
)

private val instrumentSerif = GoogleFont("Instrument Serif")
private val manrope = GoogleFont("Manrope")
private val inter = GoogleFont("Inter")

/** Titres (comme Cocktail Apprentis). Repli : serif système si les polices Google sont indisponibles. */
val SerifFamily = FontFamily(
    Font(googleFont = instrumentSerif, fontProvider = provider, weight = FontWeight.Normal),
)

/** Interface. */
val ManropeFamily = FontFamily(
    Font(googleFont = manrope, fontProvider = provider, weight = FontWeight.Medium),
    Font(googleFont = manrope, fontProvider = provider, weight = FontWeight.SemiBold),
    Font(googleFont = manrope, fontProvider = provider, weight = FontWeight.Bold),
    Font(googleFont = manrope, fontProvider = provider, weight = FontWeight.ExtraBold),
)

/** Textes courants. */
val InterFamily = FontFamily(
    Font(googleFont = inter, fontProvider = provider, weight = FontWeight.Normal),
    Font(googleFont = inter, fontProvider = provider, weight = FontWeight.Medium),
    Font(googleFont = inter, fontProvider = provider, weight = FontWeight.SemiBold),
)

object TType {
    val Display = TextStyle(fontFamily = SerifFamily, fontSize = 34.sp, lineHeight = 38.sp, color = TColors.Text)
    val Title = TextStyle(fontFamily = SerifFamily, fontSize = 26.sp, lineHeight = 30.sp, color = TColors.Text)
    val Heading = TextStyle(fontFamily = ManropeFamily, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = TColors.Text)
    val Label = TextStyle(fontFamily = ManropeFamily, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = TColors.Text)
    val Button = TextStyle(fontFamily = ManropeFamily, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, color = TColors.Bg)
    val Body = TextStyle(fontFamily = InterFamily, fontSize = 14.sp, lineHeight = 20.sp, color = TColors.Text2)
    val Small = TextStyle(fontFamily = InterFamily, fontSize = 12.sp, lineHeight = 16.sp, color = TColors.Muted)
    val Caps = TextStyle(fontFamily = ManropeFamily, fontWeight = FontWeight.Bold, fontSize = 11.sp, letterSpacing = 1.4.sp, color = TColors.Muted)
}

@Composable
fun TesseraTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = TColors.Jade,
            onPrimary = TColors.Bg,
            secondary = TColors.Gold,
            background = TColors.Bg,
            surface = TColors.Card,
            onBackground = TColors.Text,
            onSurface = TColors.Text,
            error = TColors.Danger,
        ),
        content = content,
    )
}
