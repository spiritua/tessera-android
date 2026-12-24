package com.spiritua.tessera.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spiritua.tessera.R
import com.spiritua.tessera.data.Contact
import com.spiritua.tessera.di.AppContainer
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.sauvegarde.ApercuSauvegarde
import com.spiritua.tessera.sauvegarde.BilanRestauration
import com.spiritua.tessera.sauvegarde.CercleSauve
import com.spiritua.tessera.sauvegarde.CleRecuperation
import com.spiritua.tessera.sauvegarde.SaisieCle
import com.spiritua.tessera.sauvegarde.SauvegardeException
import com.spiritua.tessera.sauvegarde.SauvegardeException.Raison
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

private fun date(ms: Long): String = DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.SHORT).format(Date(ms))

private fun aRenouer(c: Contact) = c.restauration == Contact.A_RENOUER && c.status == Contact.SENT && !c.blocked && !c.keyChanged

/** Effets de la sauvegarde, appli ouverte et déverrouillée. [accueil] : l'accueil est affiché, on peut y proposer la restauration. */
@Composable
fun SauvegardeEffects(container: AppContainer, accueil: Boolean, onProposer: () -> Unit) {
    val suivi = container.suiviSauvegarde ?: return
    if (container.devices.isLinked) return
    LaunchedEffect(suivi) {
        withContext(Dispatchers.Default) {
            runCatching { suivi.suivre(combine(container.vault.contacts, container.account.state, container.circles.store.circles) { _, _, _ -> }) }
        }
    }
    val contacts by container.vault.contacts.collectAsStateWithLifecycle()
    val aRelancer = contacts.any(::aRenouer)
    LaunchedEffect(suivi, aRelancer) { if (aRelancer) withContext(Dispatchers.Default) { suivi.renouerTout() } }
    var proposer by remember { mutableStateOf(false) }
    LaunchedEffect(suivi) { proposer = withContext(Dispatchers.Default) { suivi.aProposer() } != null }
    LaunchedEffect(proposer, accueil) {
        if (proposer && accueil) {
            proposer = false
            onProposer()
        }
    }
}

/** Réglages : état en un mot, et vrai s'il demande une décision ; null si la sauvegarde n'existe pas (mode démo). */
@Composable
internal fun etatSauvegardeCourt(container: AppContainer): Pair<String, Boolean>? {
    val suivi = container.suiviSauvegarde ?: return null
    val e by suivi.etat.collectAsStateWithLifecycle()
    return when {
        !e.sauvegarde.active -> stringResource(R.string.sauv_court_non) to false
        e.aVerifier -> stringResource(R.string.sauv_court_verifier) to true
        e.enAttente -> stringResource(R.string.sauv_court_attente) to false
        else -> stringResource(R.string.sauv_court_oui) to false
    }
}

/** Bouclier : ligne présente seulement si la sauvegarde est active. */
@Composable
internal fun constatSauvegarde(container: AppContainer): ConstatUi? {
    val e = container.suiviSauvegarde?.etat?.collectAsStateWithLifecycle()?.value ?: return null
    if (!e.sauvegarde.active) return null
    return ConstatUi(stringResource(R.string.sauv_constat), etatSauvegardeCourt(container)?.first, ok = !e.aVerifier)
}

private fun texte(f: SaisieCle.Faute): ErreurCle = ErreurCle(
    when (f) {
        is SaisieCle.Faute.Longueur -> f.groupe?.let { Tr.s(R.string.sauv_faute_longueur_groupe, f.saisis, it) } ?: Tr.s(R.string.sauv_faute_longueur, f.saisis)
        is SaisieCle.Faute.Signe -> f.groupe?.let { Tr.s(R.string.sauv_faute_signe, f.signe, it) } ?: Tr.s(R.string.sauv_err_cle_caractere)
        is SaisieCle.Faute.Different -> Tr.s(R.string.sauv_faute_groupe, f.groupe)
        SaisieCle.Faute.Copie -> Tr.s(R.string.sauv_err_cle_somme)
    },
    f.groupe,
)

/** Problèmes qu'une nouvelle clé résout. */
private val REMPLACABLES = setOf(Raison.CONFLIT, Raison.ANCIENNE, Raison.ABSENTE)

/** Où en est l'utilisateur ; l'état affiché ([EtapeSauvegarde]) en est déduit. */
private enum class Page { ETAT, CLE, CONFIRMER, SAISIR, APERCU, RETROUVES }

/** Réglages → Sauvegarde, ou proposition sur un nouveau téléphone ([proposer]). */
@Composable
fun SauvegardeScreen(container: AppContainer, proposer: Boolean, onBack: () -> Unit) {
    val suivi = container.suiviSauvegarde
    if (suivi == null || container.devices.isLinked) {
        val raison = if (suivi == null) Raison.INDISPONIBLE else Raison.APPAREIL_LIE
        SauvegardeView(EtapeSauvegarde.Indisponible(stringResource(raison.texte), reessayer = false), SauvegardeActions(), onBack)
        return
    }
    val scope = rememberCoroutineScope()
    val etat by suivi.etat.collectAsStateWithLifecycle()
    val contacts by container.vault.contacts.collectAsStateWithLifecycle()
    var page by remember { mutableStateOf(Page.ETAT) }
    /** Sauvegarde du serveur : non lue, puis sa date ou null. */
    var lue by remember { mutableStateOf(false) }
    var distante by remember { mutableStateOf<Long?>(null) }
    var echec by remember { mutableStateOf<String?>(null) }
    // La clé n'existe qu'ici, en mémoire, le temps de l'écran ; jamais dans un état restauré par Android.
    var cle by remember { mutableStateOf<CleRecuperation?>(null) }
    var saisie by remember { mutableStateOf("") }
    var erreur by remember { mutableStateOf<ErreurCle?>(null) }
    var occupe by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf<String?>(null) }
    var suppression by remember { mutableStateOf(false) }
    var apercu by remember { mutableStateOf<ApercuSauvegarde?>(null) }
    var bilan by remember { mutableStateOf<BilanRestauration?>(null) }

    fun message(e: Throwable?): String = (e as? SauvegardeException)?.message ?: Tr.s(R.string.erreur_est_survenue_reessaie)

    fun oublierCle() {
        cle?.effacer()
        cle = null
        saisie = ""
        erreur = null
    }

    fun lireServeur() {
        lue = false
        echec = null
        scope.launch {
            withContext(Dispatchers.Default) { suivi.relire() }
            if (!suivi.etat.value.sauvegarde.active) {
                suivi.service.presente().fold({ distante = it }, { echec = message(it) })
                if (proposer && distante != null && page == Page.ETAT) page = Page.SAISIR
            }
            lue = true
        }
    }
    LaunchedEffect(suivi) { lireServeur() }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { cle?.effacer() } }

    /** Une opération à la fois ; le service la mène à son terme même si l'écran se ferme. */
    fun operer(bloc: suspend () -> Unit) {
        if (occupe) return
        occupe = true
        erreur = null
        echec = null
        info = null
        scope.launch {
            try { withContext(Dispatchers.Default) { bloc() } } finally { occupe = false }
        }
    }

    fun retour() {
        when (page) {
            Page.ETAT, Page.RETROUVES -> onBack()
            Page.CONFIRMER -> if (!occupe) { page = Page.CLE; saisie = ""; erreur = null }
            Page.CLE, Page.SAISIR, Page.APERCU -> if (!occupe) {
                if (page != Page.CLE && proposer) suivi.proposee()
                oublierCle()
                page = Page.ETAT
                if (proposer) onBack()
            }
        }
    }
    BackHandler(enabled = page != Page.ETAT && page != Page.RETROUVES) { retour() }

    val moi = container.account.state.value.uid
    val rejoindre = etat.sauvegarde.cerclesARejoindre.map { c -> CercleARejoindreUi(c.id, c.nom, detailCercle(c, moi)) }
    val restaures = contacts.filter { it.restauration != Contact.PAS_RESTAURE && !it.blocked }
    val renvoi = RenvoiUi(restaures.count { it.restauration == Contact.RENOUE }, restaures.size, restaures.count { it.keyChanged && it.restauration == Contact.A_RENOUER })
    val sauves = contacts.filter { it.status != Contact.RECEIVED && !it.blocked }.map { it.handle }

    val etape: EtapeSauvegarde = when (page) {
        Page.CLE -> EtapeSauvegarde.Cle(cle?.texte()?.split('-').orEmpty(), remplace = etat.sauvegarde.active || distante != null)
        Page.CONFIRMER -> EtapeSauvegarde.Confirmer(saisie, erreur, occupe)
        Page.SAISIR -> EtapeSauvegarde.Saisir(date(distante ?: 0L), saisie, erreur, occupe)
        Page.APERCU -> apercu?.let { EtapeSauvegarde.Apercu(date(it.creeLe), it.contacts, it.cercles, echec, occupe) } ?: EtapeSauvegarde.Attente
        Page.RETROUVES -> EtapeSauvegarde.Retrouves(
            restaures.map { it.handle }, renvoi, rejoindre,
            bilan?.clesDifferentes.orEmpty().mapNotNull { uid -> contacts.firstOrNull { it.uid == uid }?.handle },
        )
        Page.ETAT -> when {
            etat.sauvegarde.active -> EtapeSauvegarde.Active(
                date(etat.sauvegarde.date), sauves, etat.enAttente, occupe, info, echec, suppression,
                // Terminé quand chacun a répondu.
                renvoi.takeIf { restaures.any { it.status == Contact.SENT } }, rejoindre,
                aVerifier = if (etat.aVerifier) stringResource(etat.probleme!!.texte) else null,
                restaurable = etat.probleme == Raison.CONFLIT,
                remplacable = etat.probleme in REMPLACABLES,
            )
            occupe || !lue -> EtapeSauvegarde.Attente
            echec != null -> EtapeSauvegarde.Indisponible(echec!!, reessayer = true)
            distante != null -> EtapeSauvegarde.Existante(date(distante!!))
            else -> EtapeSauvegarde.Inactive(info = info)
        }
    }

    val actions = SauvegardeActions(
        onCreer = { oublierCle(); info = null; echec = null; cle = suivi.service.nouvelleCle(); page = Page.CLE },
        onNotee = { saisie = ""; erreur = null; page = Page.CONFIRMER },
        onSaisie = { saisie = it; erreur = null },
        onRevoir = { saisie = ""; erreur = null; page = Page.CLE },
        onConfirmer = confirmer@{
            val k = cle ?: return@confirmer
            val faute = SaisieCle.faute(saisie, k)
            if (faute != null) { erreur = texte(faute); return@confirmer }
            val remplacer = etat.sauvegarde.active || distante != null
            operer {
                val r = suivi.service.creer(k, saisie, remplacer)
                suivi.relire(if (r.isSuccess) null else suivi.etat.value.probleme)
                withContext(Dispatchers.Main) {
                    r.fold({
                        oublierCle()
                        distante = null
                        info = Tr.s(R.string.sauv_creee)
                        page = Page.ETAT
                    }, { e ->
                        // Créée entre-temps par un autre téléphone : l'accord explicite est demandé au prochain essai.
                        if ((e as? SauvegardeException)?.raison == Raison.DEJA_PRESENTE) distante = suivi.service.presente().getOrNull()
                        erreur = ErreurCle(message(e))
                    })
                }
            }
        },
        onMettreAJour = {
            operer {
                suivi.mettreAJour().fold({ info = Tr.s(if (it) R.string.sauv_maj_faite else R.string.sauv_maj_inutile) }, { echec = message(it) })
            }
        },
        onSupprimer = { suppression = it },
        onSuppressionConfirmee = {
            operer {
                suivi.service.supprimer().fold({
                    distante = null
                    lue = true
                    suppression = false
                    info = Tr.s(R.string.sauv_supprimee)
                }, { echec = message(it) })
                suivi.relire()
            }
        },
        onCommencerRestauration = {
            oublierCle()
            echec = null
            if (distante != null) page = Page.SAISIR else operer {
                // Conflit : la date montrée est celle du serveur, pas la nôtre.
                val r = suivi.service.presente()
                distante = r.getOrNull()
                echec = if (r.isFailure) message(r.exceptionOrNull()) else if (distante == null) Tr.s(R.string.sauv_err_absente) else null
                if (distante != null) page = Page.SAISIR
            }
        },
        onVerifier = verifier@{
            SaisieCle.faute(saisie)?.let { erreur = texte(it); return@verifier }
            operer {
                suivi.service.verifierCle(saisie).fold({ apercu = it; page = Page.APERCU }, { erreur = ErreurCle(message(it)) })
            }
        },
        onRestaurer = {
            operer {
                suivi.service.restaurer(saisie).fold({
                    bilan = it
                    suivi.relire(null)
                    withContext(Dispatchers.Main) { oublierCle() }
                    distante = null
                    page = Page.RETROUVES
                }, { echec = message(it) })
            }
        },
        onPlusTard = { suivi.proposee(); retour() },
        onOublierCercle = { id -> scope.launch(Dispatchers.Default) { suivi.service.oublierCercle(id); suivi.relire() } },
        onTerminer = { if (proposer) onBack() else page = Page.ETAT },
        onReessayer = { lireServeur() },
    )
    SauvegardeView(etape, actions, onBack = { retour() })
}

private fun detailCercle(c: CercleSauve, moi: String): String = when {
    c.responsable == moi -> Tr.s(R.string.sauv_cercle_a_recreer)
    c.pseudoResponsable.isBlank() -> Tr.s(R.string.sauv_cercle_invitation)
    else -> Tr.s(R.string.sauv_cercle_demander, c.pseudoResponsable)
}
