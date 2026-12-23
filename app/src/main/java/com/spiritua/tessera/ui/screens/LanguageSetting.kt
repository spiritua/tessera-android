package com.spiritua.tessera.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.spiritua.tessera.R
import com.spiritua.tessera.i18n.AppLocale
import com.spiritua.tessera.ui.components.SettingRow
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Réglages → « Langue » : valeur actuelle à droite ; un toucher déplie Système / Français / English. Le changement recrée l'écran. */
@Composable
fun LanguageSetting() {
    val context = LocalContext.current
    val current = remember { AppLocale.current(context) }
    var open by remember { mutableStateOf(false) }
    val options = listOf(
        AppLocale.SYSTEM to stringResource(R.string.settings_language_system),
        AppLocale.FR to "Français",
        AppLocale.EN to "English",
    )
    com.spiritua.tessera.ui.nuit.LigneReglage(
        stringResource(R.string.settings_language),
        if (open) stringResource(R.string.settings_language_detail) else null,
        value = options.firstOrNull { it.first == current }?.second,
        onClick = { open = !open },
    )
    if (open) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 13.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            options.forEach { (tag, label) ->
                val on = tag == current
                Box(
                    Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(50)).background(if (on) TColors.Lueur.copy(alpha = 0.14f) else TColors.Nuit2)
                        .border(1.dp, if (on) TColors.Lueur.copy(alpha = 0.5f) else TColors.FiletVerre, RoundedCornerShape(50))
                        .clickable(enabled = !on) { context.findActivity()?.let { AppLocale.set(it, tag) } }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, style = TType.T13.copy(color = if (on) TColors.Ivoire else TColors.Texte2))
                }
            }
        }
    }
}
