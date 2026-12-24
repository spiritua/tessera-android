package com.spiritua.tessera.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spiritua.tessera.R
import com.spiritua.tessera.calls.CallEngine
import com.spiritua.tessera.di.AppContainer
import com.spiritua.tessera.guetteur.Oeil
import com.spiritua.tessera.guetteur.Raison
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.ui.components.VilleLumiere
import com.spiritua.tessera.ui.theme.Ambiance

/** Contenus ouverts à surveiller. Une seule caméra pour toute l'appli, allumée tant qu'il y en a au moins un. */
@Stable
class GuetteurApi { internal val ouverts = mutableStateMapOf<Any, (Raison) -> Unit>() }

val LocalGuetteur = staticCompositionLocalOf<GuetteurApi?> { null }

/** À placer là où un contenu déchiffré s'affiche : [onAlerte] doit le rebrouiller aussitôt. */
@Composable
fun Surveiller(ouvert: Boolean, onAlerte: (Raison) -> Unit) {
    val api = LocalGuetteur.current
    val action by rememberUpdatedState(onAlerte)
    val cle = remember { Any() }
    if (api != null && ouvert) DisposableEffect(api) {
        api.ouverts[cle] = { action(it) }
        onDispose { api.ouverts.remove(cle) }
    }
}

fun cameraAutorisee(c: Context): Boolean = ContextCompat.checkSelfPermission(c, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

/** Fait tourner le Guetteur. S'il ne PEUT PAS surveiller, il le dit : jamais de fausse impression de sécurité. */
@Composable
internal fun GuetteurHost(container: AppContainer, api: GuetteurApi, onAnnonce: (String) -> Unit) {
    val account by container.account.state.collectAsStateWithLifecycle()
    val appel by container.calls.state.collectAsStateWithLifecycle()
    val groupe = if (AppContainer.ECRANS_APPEL_GROUPE) container.appelsGroupe?.etat?.collectAsStateWithLifecycle()?.value else null
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val view = LocalView.current
    if (!account.guetteur || account.simpleMode || api.ouverts.isEmpty()) return
    // Pendant un appel, la caméra appartient à l'appel.
    val enAppel = appel.phase in setOf(CallEngine.Phase.OUTGOING, CallEngine.Phase.RINGING, CallEngine.Phase.CONNECTING, CallEngine.Phase.ACTIVE) || groupe?.occupe == true
    val permis = cameraAutorisee(context)
    if (enAppel || !permis) {
        LaunchedEffect(enAppel, permis) { onAnnonce(Tr.s(if (enAppel) R.string.guetteur_pause_appel else R.string.guetteur_sans_camera)) }
        return
    }
    DisposableEffect(owner, account.guetteurSensibilite) {
        val oeil = Oeil(
            context.applicationContext, owner, account.guetteurSensibilite,
            onAlerte = { r ->
                val aFermer = api.ouverts.values.toList()
                if (aFermer.isNotEmpty()) {
                    aFermer.forEach { it(r) }
                    VilleLumiere.eteindre()
                    Ambiance.soft(view)
                    onAnnonce(Tr.s(if (r == Raison.TELEPHONE) R.string.guetteur_alerte_telephone else R.string.guetteur_alerte_visage))
                }
            },
            onErreur = { onAnnonce(Tr.s(R.string.guetteur_indisponible)) },
        )
        oeil.ouvrir()
        onDispose { oeil.fermer() }
    }
}
