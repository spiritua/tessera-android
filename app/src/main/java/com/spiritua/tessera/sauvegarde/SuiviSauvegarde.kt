package com.spiritua.tessera.sauvegarde

import com.spiritua.tessera.sauvegarde.SauvegardeException.Raison
import com.spiritua.tessera.security.EncryptedFileStore
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** État montré par les Réglages, le Bouclier et l'écran Sauvegarde. */
data class EtatSuivi(
    val sauvegarde: EtatSauvegarde = EtatSauvegarde(false),
    /** Dernier échec d'envoi ; null = rien à signaler. */
    val probleme: Raison? = null,
) {
    /** Demande une décision : aucun nouvel essai ne suffira. */
    val aVerifier: Boolean get() = sauvegarde.active && probleme != null && probleme !in SuiviSauvegarde.PASSAGERES
    /** Changements pas encore envoyés (réseau, quota) : nouvel essai automatique. */
    val enAttente: Boolean get() = sauvegarde.active && probleme in SuiviSauvegarde.PASSAGERES
}

/**
 * Mises à jour automatiques, appli ouverte et déverrouillée : regroupées ([REGROUPEMENT_MS] sans nouveau
 * changement), espacées ([ESPACEMENT_MS] entre deux envois), hors du fil d'affichage. Sans différence avec le
 * dernier envoi, aucun accès réseau ([SauvegardeService.mettreAJour]). Un changement resté en attente à la
 * fermeture repart à l'ouverture suivante : le contenu est comparé au dernier envoyé.
 */
class SuiviSauvegarde(
    val service: SauvegardeService,
    private val store: EncryptedFileStore,
    private val uid: () -> String,
    /** Problème qui demande une décision, signalé une seule fois. */
    private val alerter: (Raison) -> Unit = {},
    private val horloge: () -> Long = { System.currentTimeMillis() },
) {
    private val _etat = MutableStateFlow(EtatSuivi())
    val etat: StateFlow<EtatSuivi> = _etat.asStateFlow()

    /** Relit l'état local (après chaque opération, ou à l'ouverture). */
    fun relire(probleme: Raison? = _etat.value.probleme) {
        val s = service.etat()
        _etat.value = EtatSuivi(s, probleme.takeIf { s.active })
    }

    /** À chaque émission de [changements] (toute donnée qui peut entrer dans la sauvegarde). */
    @OptIn(FlowPreview::class)
    suspend fun suivre(changements: Flow<Any?>) {
        relire()
        changements.map { service.contenu() }.distinctUntilChanged().debounce(REGROUPEMENT_MS).collectLatest { envoyer() }
    }

    private suspend fun envoyer() {
        for (pause in REPRISES_MS) {
            val e = service.etat()
            if (!e.active) return
            // Borné : une horloge changée ne doit pas repousser l'envoi indéfiniment.
            delay((e.date + ESPACEMENT_MS - horloge()).coerceIn(0L, ESPACEMENT_MS))
            mettreAJour()
            if (!_etat.value.enAttente) return
            delay(pause)
        }
    }

    suspend fun mettreAJour(): Result<Boolean> = withContext(NonCancellable) {
        val r = service.mettreAJour()
        val raison = (r.exceptionOrNull() as? SauvegardeException)?.raison
        relire(raison)
        when {
            raison == null -> if (store.contains(ALERTE)) store.remove(ALERTE)
            _etat.value.aVerifier && store.getString(ALERTE) != raison.name -> {
                store.putString(ALERTE, raison.name)
                alerter(raison)
            }
        }
        r
    }

    /** Nouveau téléphone : date de la sauvegarde à proposer une fois, ou null. */
    suspend fun aProposer(): Long? {
        for (pause in PROPOSITION_MS) {
            if (service.etat().active || store.getString(PROPOSEE) == uid()) return null
            val r = service.presente()
            if (r.isSuccess) return r.getOrNull().also { if (it == null) proposee() }
            if ((r.exceptionOrNull() as? SauvegardeException)?.raison !in PASSAGERES) return null
            delay(pause)
        }
        return null
    }

    /** L'utilisateur a répondu (ou il n'y a rien) : on ne redemande plus ; Réglages → Sauvegarde reste possible. */
    fun proposee() = store.putString(PROPOSEE, uid())

    /**
     * Renvoie les demandes de contact par tranches, jusqu'à la dernière. L'avancement est dans les contacts
     * eux-mêmes : interrompu (appli fermée), l'appel suivant reprend où il en était. Après plusieurs passages
     * sans aucun envoi, on attend la prochaine ouverture.
     */
    suspend fun renouerTout() {
        var vains = 0
        while (vains < VAINS_MS.size) {
            val b = service.renouer().getOrNull()
            if (b != null && b.restants == 0) return
            if (b != null && b.demandes + b.clesChangees > 0) {
                vains = 0
                delay(TRANCHE_MS)
            } else {
                delay(VAINS_MS[vains++])
            }
        }
    }

    companion object {
        val PASSAGERES = setOf(Raison.RESEAU, Raison.QUOTA, Raison.INCONNUE)
        const val REGROUPEMENT_MS = 30_000L
        const val ESPACEMENT_MS = 10 * 60_000L
        /** Fenêtre du quota (60 unités par 10 min, dont 30 au plus pour les demandes), avec une marge. */
        const val TRANCHE_MS = 10 * 60_000L + 5_000L
        private val REPRISES_MS = longArrayOf(60_000L, 5 * 60_000L, 15 * 60_000L, 30 * 60_000L, 60 * 60_000L)
        private val PROPOSITION_MS = longArrayOf(5_000L, 30_000L, 120_000L)
        private val VAINS_MS = longArrayOf(60_000L, 5 * 60_000L, 10 * 60_000L)
        private const val ALERTE = "alerte"
        private const val PROPOSEE = "proposee"
    }
}
