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

/** Réglages → « Langue : Système / Français / English ». Le changement recrée l'écran. */
@Composable
fun LanguageSetting() {
    val context = LocalContext.current
    val current = remember { AppLocale.current(context) }
    SettingRow(stringResource(R.string.settings_language), stringResource(R.string.settings_language_detail))
    Row(
        Modifier.fillMaxWidth().padding(bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(
            AppLocale.SYSTEM to stringResource(R.string.settings_language_system),
            AppLocale.FR to "Français",
            AppLocale.EN to "English",
        ).forEach { (tag, label) ->
            val on = tag == current
            Box(
                Modifier.clip(RoundedCornerShape(50)).background(if (on) TColors.CardSelected else TColors.Card)
                    .border(1.dp, if (on) TColors.Jade else TColors.Line, RoundedCornerShape(50))
                    .clickable(enabled = !on) { context.findActivity()?.let { AppLocale.set(it, tag) } }
                    .padding(horizontal = 14.dp, vertical = 7.dp),
            ) {
                Text(label, style = TType.Small.copy(color = if (on) TColors.Text else TColors.Muted))
            }
        }
    }
}
