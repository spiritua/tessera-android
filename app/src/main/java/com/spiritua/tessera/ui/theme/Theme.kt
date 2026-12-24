package com.spiritua.tessera.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.spiritua.tessera.R

/**
 * Système « Nuit de Paris » (v2, déc. 2026) : la continuité de l'animation d'ouverture. Fond nuit, matière zinc,
 * chaleur or, texte ivoire ; la lueur bioluminescente est réservée aux actions et à ce qui est vivant ; le rouge
 * ne sert qu'au danger. Référence : planche « Système » (luciole-canvas/project/Systeme.dc.html, luciole.css).
 *
 * Les anciens noms (Jade, Gold, Card…) sont gardés et pointent vers les nouvelles couleurs : les écrans pas encore
 * refaits changent d'apparence sans changer de code.
 */
object TColors {
    // ---- Nuit de Paris : jetons
    val Nuit0 = Color(0xFF05070D)
    val Nuit = Color(0xFF0A0F1C)
    val Nuit2 = Color(0xFF111829)
    val Nuit3 = Color(0xFF18213A)
    /** Haut du ciel de nuit. */
    val NuitHaut = Color(0xFF0B1222)
    val NuitMilieu = Color(0xFF080C18)
    val Zinc = Color(0xFF5E6E85)
    val Zinc2 = Color(0xFF9AA8BB)
    /** Or réverbère : sceau, sécurité, valeur. */
    val Or = Color(0xFFE8C77E)
    val Or2 = Color(0xFFD9C38A)
    /** Texte doré atténué (encarts or). */
    val OrTexte = Color(0xFFD9C9A0)
    /** Ivoire : titres (15,8:1 sur nuit). */
    val Ivoire = Color(0xFFF6EEC8)
    val Texte = Color(0xFFEFEADB)
    val Texte2 = Color(0xFFB3BCCB)
    val Texte3 = Color(0xFF8C97AA)
    /** Lueur : actions, ce qui est vivant. Encre dessus : 13:1. */
    val Lueur = Color(0xFFD0EC68)
    val LueurClaire = Color(0xFFE6F69A)
    val LueurSombre = Color(0xFFBCD957)
    val Halo = Color(0xFFE0F296)
    val HaloVert = Color(0xFF96CC5C)
    /** Cœur chaud : lanterne, points. */
    val Coeur = Color(0xFFFFFBE6)
    val Encre = Color(0xFF0E1406)
    /** Danger : bloquer, retirer, supprimer. Jamais ailleurs. */
    val DangerVif = Color(0xFFFF8587)
    /** Fond des champs de saisie. */
    val Champ = Color(0xB8060912)
    /** Filet des champs au repos. */
    val FiletChamp = Color(0x339AA8BB)
    /** Filet du verre (214,224,240 à 10 %). */
    val FiletVerre = Color(0x1AD6E0F0)
    /** Points éteints (étapes, code). */
    val Eteint = Color(0xFF3A465C)
    val Placeholder = Color(0xFF7D889C)

    // ---- Anciens noms (compatibilité des écrans non refaits)
    val Bg = Nuit
    val Deep = Nuit0
    val Card = Nuit2
    val CardSelected = Color(0xFF1A2032)
    val Line = Color(0xFF2C374A)
    val Jade = Lueur
    val JadeLight = LueurClaire
    val Gold = Or
    val Steel = Zinc2
    val Lilac = Color(0xFFB7AEDC)
    val Danger = DangerVif
    val Text = Texte
    val Text2 = Texte2
    val Muted = Texte3
    val Dim = Placeholder
    val Capsule = Color(0xC70A0F1C) // rgba(10,15,28,.78)
}

/** Espacements : suite de Fibonacci (rapport → φ). Marges 21, gouttières 13, rythme vertical 8. */
object Fib {
    val S3 = 3.dp
    val S5 = 5.dp
    val S8 = 8.dp
    val S13 = 13.dp
    val S21 = 21.dp
    val S34 = 34.dp
    val S55 = 55.dp
    val S89 = 89.dp
    /** Marge d'écran. */
    val Marge = 21.dp
    /** Cible tactile minimale. */
    val Cible = 48.dp
}

/** Rayons : 8 · 13 (champs) · 21 (cartes) · 34 (capsules, feuilles). */
object Rayons {
    val R8 = 8.dp
    val R13 = 13.dp
    val R21 = 21.dp
    val R34 = 34.dp
}

/** Mouvement (planche « Mouvement ») : durées en ms. */
object Mouvement {
    const val OUVERTURE_MS = 610
    const val DECALAGE_BLOC_MS = 89
    const val LUEUR_TOUCHER_MS = 380
    const val RESPIRATION_MS = 10_000
    const val FEUILLE_MS = 340
    const val FONDU_REDUIT_MS = 120
    /** cubic-bezier(.22, .8, .24, 1) */
    val Courbe = androidx.compose.animation.core.CubicBezierEasing(0.22f, 0.8f, 0.24f, 1f)
}

/** Cormorant Garamond (OFL, embarquée) : l'émotion. 400, 500 et italique 400. */
val SerifFamily = FontFamily(
    Font(R.font.cormorant_garamond_regular, FontWeight.Normal),
    Font(R.font.cormorant_garamond_medium, FontWeight.Medium),
    Font(R.font.cormorant_garamond_italic, FontWeight.Normal, FontStyle.Italic),
)

/** Inter (OFL, embarquée) : lire. 400 à 700. */
val InterFamily = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
    Font(R.font.inter_bold, FontWeight.ExtraBold),
)

/** Ancien nom : l'interface passe à Inter. */
val ManropeFamily = InterFamily

/** Halo de luminance autour de l'ivoire (titres « allumés »). */
val HaloTexte = Shadow(Color(0x47E0F296), Offset.Zero, 48f)

/** Ombre de nuit très douce : les textes posés directement sur Paris restent lisibles à toute heure. */
val OmbreNuit = Shadow(Color(0xB305070D), Offset(0f, 1f), 9f)

/**
 * Échelle modulaire de raison √φ ≈ 1,272 à partir de 16 : 11 · 13 · 16 · 20 · 26 · 33 · 42 · 53.
 * Les noms historiques (Display, Title…) sont conservés et rangés dans la nouvelle échelle.
 */
object TType {
    private const val LNUM = "lnum"
    val T53 = TextStyle(fontFamily = SerifFamily, fontWeight = FontWeight.Medium, fontSize = 53.sp, lineHeight = 56.sp, letterSpacing = 0.01.em, color = TColors.Ivoire, fontFeatureSettings = LNUM)
    val T42 = TextStyle(fontFamily = SerifFamily, fontWeight = FontWeight.Medium, fontSize = 42.sp, lineHeight = 45.sp, color = TColors.Ivoire, fontFeatureSettings = LNUM, shadow = OmbreNuit)
    val T33 = TextStyle(fontFamily = SerifFamily, fontWeight = FontWeight.Medium, fontSize = 33.sp, lineHeight = 36.sp, color = TColors.Ivoire, fontFeatureSettings = LNUM, shadow = OmbreNuit)
    val T26 = TextStyle(fontFamily = SerifFamily, fontWeight = FontWeight.Medium, fontSize = 26.sp, lineHeight = 30.sp, color = TColors.Ivoire, fontFeatureSettings = LNUM, shadow = OmbreNuit)
    val T20 = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp, color = TColors.Texte)
    val T16 = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp, color = TColors.Texte)
    val T15 = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp, color = TColors.Texte)
    val T13 = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 19.sp, color = TColors.Texte2, shadow = OmbreNuit)
    val T11 = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.12.em, color = TColors.Texte3, shadow = OmbreNuit)
    /** Devise italique sous le nom. */
    val Devise = TextStyle(fontFamily = SerifFamily, fontStyle = FontStyle.Italic, fontWeight = FontWeight.Normal, fontSize = 20.sp, lineHeight = 26.sp, color = TColors.Texte2, shadow = OmbreNuit)
    /** Aide sous un champ. */
    val Aide = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp, color = TColors.Texte3, shadow = OmbreNuit)
    /** Libellé de champ. */
    val Libelle = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 13.sp, color = TColors.Texte2)
    val Meta = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 11.sp, color = TColors.Texte3, shadow = OmbreNuit)

    // ---- Noms historiques
    val Display = T33
    val Title = T26
    val Heading = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 22.sp, color = TColors.Texte)
    val Label = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 19.sp, color = TColors.Texte)
    val Button = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 16.sp, color = TColors.Encre)
    val Body = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.sp, color = TColors.Texte2, shadow = OmbreNuit)
    val Small = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp, color = TColors.Texte3, shadow = OmbreNuit)
    val Caps = T11
}

@Composable
fun TesseraTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = TColors.Lueur,
            onPrimary = TColors.Encre,
            secondary = TColors.Or,
            onSecondary = TColors.Encre,
            background = TColors.Nuit,
            surface = TColors.Nuit2,
            onBackground = TColors.Texte,
            onSurface = TColors.Texte,
            error = TColors.DangerVif,
        ),
        content = content,
    )
}
