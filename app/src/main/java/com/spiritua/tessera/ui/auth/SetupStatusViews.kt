package com.spiritua.tessera.ui.auth

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.spiritua.tessera.R
import com.spiritua.tessera.ui.components.GhostButton
import com.spiritua.tessera.ui.components.GlassCard
import com.spiritua.tessera.ui.components.JadeButton
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType

/**
 * Sous le bouton d'un écran d'entrée : étape en cours pendant l'attente, ou erreur + « Réessayer » ;
 * toujours un lien discret « Détails » qui ouvre le journal de diagnostic (copiable).
 */
@Composable
fun SetupStatus(busy: Boolean, error: String?, onRetry: (() -> Unit)?, modifier: Modifier = Modifier) {
    val step by SetupJournal.step.collectAsState()
    var details by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth().padding(top = 10.dp)) {
        if (busy) {
            step?.let { Text2(stringResource(R.string.diag_etape_en_cours, stringResource(it.label))) }
        } else if (error != null && onRetry != null) {
            GhostButton(stringResource(R.string.diag_reessayer), Modifier.fillMaxWidth(), onClick = onRetry)
        }
        androidx.compose.material3.Text(
            stringResource(R.string.diag_details),
            style = TType.Small.copy(color = TColors.Muted),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp).clickable { details = true },
        )
    }
    if (details) SetupJournalDialog(onClose = { details = false })
}

@Composable
private fun Text2(text: String) {
    androidx.compose.material3.Text(text, style = TType.Small.copy(color = TColors.Gold), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
}

/** Journal de diagnostic : lecture, copie dans le presse-papiers, effacement. */
@Composable
fun SetupJournalDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    val revision by SetupJournal.revision.collectAsState()
    val text = remember(revision) { SetupJournal.text() }
    var copied by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = onClose) {
        GlassCard(Modifier.fillMaxWidth()) {
            androidx.compose.material3.Text(stringResource(R.string.diag_titre), style = TType.Heading)
            androidx.compose.material3.Text(stringResource(R.string.diag_explication), style = TType.Small)
            Spacer(Modifier.height(10.dp))
            Column(Modifier.fillMaxWidth().heightIn(max = 340.dp).verticalScroll(rememberScrollState())) {
                androidx.compose.material3.Text(
                    text.ifBlank { stringResource(R.string.diag_vide) },
                    style = TType.Small.copy(color = TColors.Text2, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp),
                )
            }
            Spacer(Modifier.height(12.dp))
            JadeButton(if (copied) stringResource(R.string.diag_copie) else stringResource(R.string.diag_copier), Modifier.fillMaxWidth(), enabled = text.isNotBlank()) {
                context.getSystemService(ClipboardManager::class.java)
                    ?.setPrimaryClip(ClipData.newPlainText("Luciole diagnostic", text))
                copied = true
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GhostButton(stringResource(R.string.diag_effacer), Modifier.weight(1f), color = TColors.Muted) { SetupJournal.clear(); copied = false }
                GhostButton(stringResource(R.string.diag_fermer), Modifier.weight(1f), onClick = onClose)
            }
        }
    }
}
