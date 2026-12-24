package com.spiritua.tessera.position

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import com.spiritua.tessera.R
import com.spiritua.tessera.i18n.Tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Une position, une seule fois, à la demande : aucun suivi, aucune mesure en arrière-plan (la permission correspondante
 * n'est pas déclarée), aucun service Google Play. L'écran demande [PERMISSIONS] au moment de l'envoi, jamais avant.
 */
object Localisation {
    /** Android laisse choisir « approximative » : les deux se demandent ensemble. */
    val PERMISSIONS = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    private const val DELAI_MS = 25_000L

    private fun accordee(c: Context, p: String) = ContextCompat.checkSelfPermission(c, p) == PackageManager.PERMISSION_GRANTED
    fun permise(context: Context): Boolean = PERMISSIONS.any { accordee(context, it) }

    @SuppressLint("MissingPermission")
    suspend fun mesurer(context: Context): Result<Position> = runCatching {
        withContext(Dispatchers.Main) {
            check(permise(context)) { Tr.s(R.string.position_permission) }
            check(ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) { Tr.s(R.string.position_indisponible) }
            val lm = context.getSystemService(LocationManager::class.java)
            val sources = buildList {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(LocationManager.FUSED_PROVIDER)
                if (accordee(context, Manifest.permission.ACCESS_FINE_LOCATION)) add(LocationManager.GPS_PROVIDER)
                add(LocationManager.NETWORK_PROVIDER)
            }.filter { s -> runCatching { lm != null && lm.isProviderEnabled(s) }.getOrDefault(false) }
            val l = withTimeoutOrNull(DELAI_MS) { sources.firstNotNullOfOrNull { une(context, lm!!, it) } }
            l?.let { Position.creer(it.latitude, it.longitude, if (it.hasAccuracy()) it.accuracy.toInt() else null) }
                ?: throw IllegalStateException(Tr.s(R.string.position_indisponible))
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun une(context: Context, lm: LocationManager, source: String): Location? = suspendCancellableCoroutine { cont ->
        val annuler = CancellationSignal()
        cont.invokeOnCancellation { annuler.cancel() }
        LocationManagerCompat.getCurrentLocation(lm, source, annuler, ContextCompat.getMainExecutor(context)) { l: Location? ->
            if (cont.isActive) cont.resume(l)
        }
    }

    fun intentCarte(p: Position): Intent = Intent(Intent.ACTION_VIEW, Uri.parse(p.lienCarte()))

    /**
     * À n'appeler qu'au toucher : l'appli de cartes choisie apprend la position et peut interroger ses propres serveurs.
     * Faux si aucune appli ne sait l'ouvrir.
     */
    fun ouvrirCarte(context: Context, p: Position): Boolean = try {
        context.startActivity(intentCarte(p))
        true
    } catch (e: ActivityNotFoundException) {
        false
    }
}
