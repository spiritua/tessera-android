package com.spiritua.tessera.ui.screens

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.spiritua.tessera.R
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.GlassCard
import com.spiritua.tessera.ui.components.Pill
import com.spiritua.tessera.ui.components.SectionTitle
import com.spiritua.tessera.ui.components.TopBar
import com.spiritua.tessera.ui.components.EncartOr
import com.spiritua.tessera.ui.components.Ferronnerie
import com.spiritua.tessera.ui.components.LuciolePoint
import com.spiritua.tessera.ui.components.TIcon
import com.spiritua.tessera.ui.components.TIcons
import com.spiritua.tessera.ui.nuit.CarteListe
import com.spiritua.tessera.ui.nuit.EnTeteRetour
import com.spiritua.tessera.ui.nuit.LigneReglage
import com.spiritua.tessera.ui.nuit.MargeCarte
import com.spiritua.tessera.ui.nuit.Sep
import com.spiritua.tessera.ui.nuit.TitreSection
import com.spiritua.tessera.ui.theme.Fib
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Documents légaux embarqués (app/src/main/assets/legal/{fr,en}/{fichier}.md).
 * Source : docs/legal/ — les copies des assets doivent rester identiques.
 */
enum class LegalDoc(val file: String, @StringRes val titleRes: Int, @StringRes val blurbRes: Int) {
    TERMS("cgu", R.string.legal_terms_title, R.string.legal_terms_blurb),
    PRIVACY("confidentialite", R.string.legal_privacy_title, R.string.legal_privacy_blurb),
    NOTICE("mentions", R.string.legal_notice_title, R.string.legal_notice_blurb),
    DELETION("suppression", R.string.legal_deletion_title, R.string.legal_deletion_blurb);
}

/** Ressources dans la langue choisie pour les documents (fr ou en), indépendamment de la langue de l'appli. */
private fun legalResources(context: Context, lang: String): Resources {
    val config = Configuration(context.resources.configuration)
    config.setLocale(Locale.forLanguageTag(lang))
    return context.createConfigurationContext(config).resources
}

/**
 * Écran de lecture des documents légaux. Sans dépendance au conteneur ni au réseau.
 * [initial] ouvre directement un document (ex. depuis les cases de l'inscription) ;
 * sinon l'écran affiche la liste des quatre documents.
 */
@Composable
fun LegalScreen(onBack: () -> Unit, initial: LegalDoc? = null) {
    // Langue des documents : celle de l'appli (anglais si l'appli est en anglais, français sinon) ;
    // la pastille FR · EN permet de lire l'autre version.
    val appLang = LocalConfiguration.current.locales[0].language
    var french by rememberSaveable { mutableStateOf(appLang != "en") }
    val context = LocalContext.current
    val res = remember(french) { legalResources(context, if (french) "fr" else "en") }
    var openName by rememberSaveable { mutableStateOf(initial?.name) }
    val open = openName?.let { n -> LegalDoc.entries.firstOrNull { it.name == n } }

    // Retour : du document vers la liste, sauf si l'écran a été ouvert directement sur un document.
    val closeDoc: () -> Unit = { if (initial != null) onBack() else openName = null }
    BackHandler(enabled = open != null && initial == null) { openName = null }

    val langToggle: @Composable () -> Unit = {
        Box(Modifier.heightIn(min = 48.dp).clickable { french = !french }, contentAlignment = Alignment.Center) { Pill(if (french) "FR · EN" else "EN · FR", TColors.Or) }
    }

    Backdrop(lune = false) {
        if (open == null) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
                EnTeteRetour(res.getString(R.string.legal_info_title), onBack = onBack, trailing = { langToggle() })
                Column(Modifier.padding(horizontal = MargeCarte).padding(top = Fib.S13, bottom = 34.dp)) {
                    EncartOr { Text(res.getString(R.string.legal_drafts_note), style = TType.T13.copy(color = TColors.OrTexte)) }
                    TitreSection(res.getString(R.string.legal_documents))
                    CarteListe {
                        LegalDoc.entries.forEachIndexed { i, doc ->
                            if (i > 0) Sep()
                            LigneReglage(
                                res.getString(doc.titleRes), res.getString(doc.blurbRes), onClick = { openName = doc.name },
                                trailing = { TIcon(TIcons.Chevron, tint = TColors.Texte3, size = 18.dp) },
                            )
                        }
                    }
                }
            }
        } else {
            LegalDocument(open, french, res, onClose = closeDoc, langToggle = langToggle)
        }
    }
}

@Composable
private fun LegalDocument(doc: LegalDoc, french: Boolean, res: Resources, onClose: () -> Unit, langToggle: @Composable () -> Unit) {
    val context = LocalContext.current
    val lang = if (french) "fr" else "en"
    val blocks by produceState<List<MdBlock>?>(null, doc, lang) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                context.assets.open("legal/$lang/${doc.file}.md").bufferedReader(Charsets.UTF_8).use { parseMarkdown(it.readText()) }
            }.getOrElse { listOf(MdBlock(MdKind.Paragraph, res.getString(R.string.legal_not_found))) }
        }
    }
    Column(Modifier.fillMaxSize()) {
        EnTeteRetour(res.getString(doc.titleRes), onBack = onClose, trailing = { langToggle() })
        val list = blocks
        if (list == null) {
            Text(res.getString(R.string.chargement), style = TType.T13, modifier = Modifier.padding(21.dp))
        } else {
            LazyColumn(
                Modifier.fillMaxSize().navigationBarsPadding(),
                contentPadding = PaddingValues(start = 21.dp, end = 21.dp, top = 8.dp, bottom = 34.dp),
            ) {
                items(list) { b -> MdBlockView(b) }
            }
        }
    }
}

// ------------------------------------------------------------------ Markdown minimal

internal enum class MdKind { H1, H2, H3, Bullet, Numbered, Quote, Paragraph, Rule }

internal data class MdBlock(val kind: MdKind, val text: String, val marker: String = "")

/** Sous-ensemble de Markdown utilisé par docs/legal : titres, listes, citations, paragraphes, gras, liens, tableaux simples. */
internal fun parseMarkdown(src: String): List<MdBlock> {
    val out = ArrayList<MdBlock>()
    val para = StringBuilder()
    fun flush() {
        if (para.isNotBlank()) out += MdBlock(MdKind.Paragraph, para.toString().trim())
        para.setLength(0)
    }
    val numbered = Regex("^(\\d+)\\.\\s+(.*)")
    for (raw in src.lines()) {
        val line = raw.trimEnd()
        val t = line.trim()
        when {
            t.isEmpty() -> flush()
            t.startsWith("### ") -> { flush(); out += MdBlock(MdKind.H3, t.removePrefix("### ")) }
            t.startsWith("## ") -> { flush(); out += MdBlock(MdKind.H2, t.removePrefix("## ")) }
            t.startsWith("# ") -> { flush(); out += MdBlock(MdKind.H1, t.removePrefix("# ")) }
            t == "---" -> { flush(); out += MdBlock(MdKind.Rule, "") }
            t.startsWith("> ") || t == ">" -> {
                flush()
                val q = t.removePrefix(">").trim()
                val last = out.lastOrNull()
                if (last != null && last.kind == MdKind.Quote) out[out.size - 1] = last.copy(text = last.text + "\n" + q)
                else out += MdBlock(MdKind.Quote, q)
            }
            t.startsWith("- ") || t.startsWith("* ") -> { flush(); out += MdBlock(MdKind.Bullet, t.substring(2)) }
            numbered.matches(t) -> {
                flush()
                val m = numbered.find(t)!!
                out += MdBlock(MdKind.Numbered, m.groupValues[2], m.groupValues[1] + ".")
            }
            t.startsWith("|") -> {
                // Tableau : ligne de séparation ignorée, cellules jointes par « · ».
                flush()
                val cells = t.trim('|').split('|').map { it.trim() }
                if (cells.all { c -> c.isNotEmpty() && c.all { it == '-' || it == ':' } }) continue
                out += MdBlock(MdKind.Bullet, cells.filter { it.isNotEmpty() }.joinToString(" · "))
            }
            line.startsWith("   ") && para.isEmpty() && (out.lastOrNull()?.kind == MdKind.Bullet || out.lastOrNull()?.kind == MdKind.Numbered) -> {
                // Suite indentée d'un élément de liste.
                val last = out.last()
                out[out.size - 1] = last.copy(text = last.text + " " + t.removePrefix("- "))
            }
            else -> { if (para.isNotEmpty()) para.append(' '); para.append(t) }
        }
    }
    flush()
    return out
}

/** Gras (**…**) et liens [texte](url) → « texte (url) » ; `code` → texte simple. */
internal fun inline(text: String): AnnotatedString = buildAnnotatedString {
    val s = text
        .replace(Regex("\\[([^\\]]+)]\\(([^)]+)\\)")) { m -> if (m.groupValues[1] == m.groupValues[2]) m.groupValues[1] else "${m.groupValues[1]} (${m.groupValues[2]})" }
        .replace("`", "")
    var i = 0
    var bold = false
    while (i < s.length) {
        val next = s.indexOf("**", i)
        val end = if (next < 0) s.length else next
        if (end > i) {
            if (bold) {
                pushStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = TColors.Text))
                append(s.substring(i, end))
                pop()
            } else append(s.substring(i, end))
        }
        if (next < 0) break
        bold = !bold
        i = next + 2
    }
}

@Composable
private fun MdBlockView(b: MdBlock) {
    when (b.kind) {
        MdKind.H1 -> Text(inline(b.text), style = TType.T33, modifier = Modifier.padding(top = 5.dp, bottom = 13.dp))
        MdKind.H2 -> Text(inline(b.text), style = TType.T26.copy(fontSize = 22.sp, lineHeight = 26.sp), modifier = Modifier.padding(top = 21.dp, bottom = 8.dp))
        MdKind.H3 -> Text(inline(b.text), style = TType.T15, modifier = Modifier.padding(top = 13.dp, bottom = 5.dp))
        MdKind.Paragraph -> Text(inline(b.text), style = TType.Body, modifier = Modifier.padding(vertical = 4.dp))
        MdKind.Bullet, MdKind.Numbered -> Row(Modifier.padding(vertical = 3.dp)) {
            if (b.kind == MdKind.Bullet) {
                Box(Modifier.width(21.dp).padding(top = 8.dp)) { LuciolePoint(size = 4.dp) }
            } else {
                Text(b.marker, style = TType.Body.copy(color = TColors.Or), modifier = Modifier.width(21.dp))
            }
            Text(inline(b.text), style = TType.Body, modifier = Modifier.weight(1f))
        }
        MdKind.Quote -> EncartOr(Modifier.padding(vertical = 8.dp)) {
            Text(inline(b.text), style = TType.T13.copy(color = TColors.OrTexte))
        }
        MdKind.Rule -> Ferronnerie(Modifier.fillMaxWidth().padding(vertical = 13.dp))
    }
}
