package com.spiritua.tessera.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spiritua.tessera.R
import com.spiritua.tessera.di.AppContainer
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.FenetreRoyale
import com.spiritua.tessera.ui.components.GhostButton
import com.spiritua.tessera.ui.components.JadeButton
import com.spiritua.tessera.ui.components.Portraits
import com.spiritua.tessera.ui.components.RATIO_FENETRE
import com.spiritua.tessera.ui.components.Toits
import com.spiritua.tessera.ui.components.teinteAvatar
import com.spiritua.tessera.ui.nuit.EnTeteRetour
import com.spiritua.tessera.ui.theme.Ambiance
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType

/** Choix de mon image de profil : un animal, puis sa tenue. Le choix part scellé aux proches (Messenger.partagerAnimal). */
@Composable
fun AnimalScreen(container: AppContainer, onBack: () -> Unit) {
    val account by container.account.state.collectAsStateWithLifecycle()
    AnimalView(
        nom = account.handle.ifBlank { "L" }, actuel = account.animal, onBack = onBack,
        onChoisir = { code -> container.account.update { it.copy(animal = code) }; onBack() },
    )
}

private val NOMS_ANIMAUX = mapOf(
    "chat" to R.string.ani_chat, "panda" to R.string.ani_panda, "koala" to R.string.ani_koala, "lion" to R.string.ani_lion,
    "pingouin" to R.string.ani_pingouin, "grenouille" to R.string.ani_grenouille, "lapin" to R.string.ani_lapin,
    "elephant" to R.string.ani_elephant, "lemurien" to R.string.ani_lemurien, "renard" to R.string.ani_renard,
    "chien" to R.string.ani_chien, "tigre" to R.string.ani_tigre, "ours" to R.string.ani_ours, "singe" to R.string.ani_singe,
    "girafe" to R.string.ani_girafe, "hibou" to R.string.ani_hibou, "tortue" to R.string.ani_tortue, "herisson" to R.string.ani_herisson,
    "cochon" to R.string.ani_cochon, "loutre" to R.string.ani_loutre,
)
private val NOMS_TENUES = mapOf(
    "naturel" to R.string.ten_naturel, "soiree" to R.string.ten_soiree, "dodo" to R.string.ten_dodo, "sport" to R.string.ten_sport,
    "hiver" to R.string.ten_hiver, "plage" to R.string.ten_plage, "paris" to R.string.ten_paris, "pluie" to R.string.ten_pluie, "fete" to R.string.ten_fete,
)

@Composable
internal fun nomAnimal(a: String) = NOMS_ANIMAUX[a]?.let { stringResource(it) } ?: a.replaceFirstChar { it.uppercase() }

@Composable
internal fun nomTenue(t: String) = NOMS_TENUES[t]?.let { stringResource(it) } ?: t.replaceFirstChar { it.uppercase() }

@Composable
fun AnimalView(nom: String, actuel: String, onBack: () -> Unit, onChoisir: (String) -> Unit, instantFige: Float? = null) {
    val context = LocalContext.current
    val view = LocalView.current
    val tous = remember { Portraits.catalogue(context) }
    val animaux = remember(tous) { tous.groupBy { it.animal } }
    var choix by rememberSaveable { mutableStateOf(actuel.ifBlank { tous.firstOrNull { it.code == "renard-paris" }?.code ?: tous.firstOrNull()?.code.orEmpty() }) }
    var touche by remember { mutableStateOf(0L) }
    fun toucher(code: String) {
        choix = code
        touche = android.view.animation.AnimationUtils.currentAnimationTimeMillis()
        Ambiance.soft(view)
    }
    val animal = choix.substringBefore('-')
    val tenues = animaux[animal].orEmpty()
    Backdrop(toits = Toits.Bas, lune = false) {
        Column(Modifier.fillMaxSize().navigationBarsPadding()) {
            EnTeteRetour(stringResource(R.string.ani_titre), onBack = onBack)
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                item(key = "grand") {
                    Column(Modifier.fillMaxWidth().padding(top = 26.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.clickable(remember { MutableInteractionSource() }, indication = null) { toucher(choix) }) {
                            FenetreRoyale(choix, nom, teinteAvatar(nom), 270.dp, allumee = true, rideaux = true, toucher = { touche }, instantFige = instantFige)
                        }
                        Text(nomAnimal(animal), style = TType.T26, textAlign = TextAlign.Center)
                        Text(nomTenue(choix.substringAfter('-', "")), style = TType.T13, textAlign = TextAlign.Center)
                    }
                }
                item(key = "tenues") {
                    Column(Modifier.fillMaxWidth().padding(top = 13.dp)) {
                        Text(stringResource(R.string.ani_tenues), style = TType.Heading, modifier = Modifier.padding(horizontal = 21.dp))
                        if (tenues.size > 1) LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            items(tenues, key = { it.code }) { Case(it.code, nomTenue(it.tenue), it.code == choix, 92, instantFige) { toucher(it.code) } }
                        } else Text(stringResource(R.string.ani_bientot), style = TType.T13, modifier = Modifier.padding(horizontal = 21.dp, vertical = 8.dp))
                    }
                }
                item(key = "titre") { Text(stringResource(R.string.ani_animaux), style = TType.Heading, modifier = Modifier.fillMaxWidth().padding(start = 21.dp, top = 13.dp)) }
                items(animaux.entries.toList().chunked(4), key = { it.first().key }) { ligne ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 13.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                        ligne.forEach { (a, l) ->
                            // Sur la grille : la tenue choisie si c'est mon animal, sinon une tenue différente par animal.
                            val c = if (a == animal) choix else l[(a.hashCode() and 0xFF) % l.size].code
                            Case(c, nomAnimal(a), a == animal, 84, instantFige) { toucher(c) }
                        }
                        repeat(4 - ligne.size) { Spacer(Modifier.width((84 * RATIO_FENETRE).dp)) }
                    }
                }
                item(key = "fin") { Text(stringResource(R.string.ani_scelle), style = TType.Small, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 34.dp, vertical = 16.dp)) }
                if (actuel.isNotBlank()) item(key = "initiale") { GhostButton(stringResource(R.string.ani_initiale), Modifier.fillMaxWidth().padding(horizontal = 21.dp).padding(bottom = 13.dp)) { onChoisir("") } }
            }
            Column(Modifier.padding(horizontal = 21.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                JadeButton(stringResource(R.string.ani_choisir), Modifier.fillMaxWidth(), enabled = choix.isNotBlank() && choix != actuel) { onChoisir(choix) }
            }
        }
    }
}

@Composable
private fun Case(code: String, nom: String, choisi: Boolean, hauteur: Int, instantFige: Float?, onClick: () -> Unit) {
    Column(
        Modifier.clickable(remember { MutableInteractionSource() }, indication = null, role = Role.RadioButton, onClick = onClick)
            .semantics(mergeDescendants = true) { selected = choisi; contentDescription = nom }.padding(vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        FenetreRoyale(code, nom, TColors.Zinc, hauteur.dp, allumee = choisi, instantFige = instantFige)
        Spacer(Modifier.height(2.dp))
        Text(nom, style = TType.Label.copy(color = if (choisi) TColors.Lueur else TColors.Texte2), maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.width((hauteur * RATIO_FENETRE).dp))
    }
}
