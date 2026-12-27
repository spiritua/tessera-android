@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.spiritua.tessera.ui

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.R
import androidx.compose.ui.res.stringResource
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlinx.coroutines.delay
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.spiritua.tessera.devices.DeviceRole
import com.spiritua.tessera.di.AppContainer
import com.spiritua.tessera.ui.navigation.LinkDeviceRoute
import com.spiritua.tessera.ui.navigation.ReportRoute
import com.spiritua.tessera.ui.screens.DeviceEffects
import com.spiritua.tessera.ui.screens.LinkDeviceScreen
import com.spiritua.tessera.ui.screens.LinkedOnlyScreen
import com.spiritua.tessera.ui.screens.PendingDeviceScreen
import com.spiritua.tessera.ui.screens.ReportScreen
import com.spiritua.tessera.notify.Notifier
import com.spiritua.tessera.transport.Schema
import com.spiritua.tessera.ui.components.NavCapsule
import com.spiritua.tessera.data.Contact
import com.spiritua.tessera.ui.navigation.AddContactRoute
import com.spiritua.tessera.ui.navigation.AddQrRoute
import com.spiritua.tessera.ui.navigation.CallRoute
import com.spiritua.tessera.ui.navigation.CameraRoute
import com.spiritua.tessera.ui.navigation.ForgotPasswordRoute
import com.spiritua.tessera.ui.navigation.ScanRoute
import com.spiritua.tessera.ui.navigation.CircleRoute
import com.spiritua.tessera.ui.navigation.ContactRoute
import com.spiritua.tessera.ui.navigation.ConversationRoute
import com.spiritua.tessera.ui.navigation.EmojiRoute
import com.spiritua.tessera.ui.navigation.GoogleProfileRoute
import com.spiritua.tessera.ui.navigation.HomeRoute
import com.spiritua.tessera.ui.navigation.LexiconRoute
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.Toits
import com.spiritua.tessera.ui.navigation.LegalRoute
import com.spiritua.tessera.ui.screens.LegalDoc
import com.spiritua.tessera.ui.screens.LegalScreen
import com.spiritua.tessera.ui.navigation.LoginRoute
import com.spiritua.tessera.ui.navigation.MosaicRoute
import com.spiritua.tessera.ui.navigation.MultiKeyRoute
import com.spiritua.tessera.ui.navigation.OnboardingRoute
import com.spiritua.tessera.ui.navigation.OpenMessageRoute
import com.spiritua.tessera.ui.navigation.RequestsRoute
import com.spiritua.tessera.ui.navigation.SealRoute
import com.spiritua.tessera.ui.navigation.SettingsRoute
import com.spiritua.tessera.ui.navigation.ShieldRoute
import com.spiritua.tessera.ui.navigation.SignupRoute
import com.spiritua.tessera.ui.navigation.VerifyEmailRoute
import com.spiritua.tessera.ui.navigation.DeleteAccountRoute
import com.spiritua.tessera.ui.navigation.VideoCameraRoute
import com.spiritua.tessera.ui.screens.AccountDeletionScreen
import com.spiritua.tessera.ui.screens.VideoCameraScreen
import com.spiritua.tessera.ui.screens.AddContactScreen
import com.spiritua.tessera.ui.screens.AddQrScreen
import com.spiritua.tessera.ui.screens.CallOverlay
import com.spiritua.tessera.ui.screens.CallStartScreen
import com.spiritua.tessera.ui.screens.CameraScreen
import com.spiritua.tessera.ui.screens.ForgotPasswordScreen
import com.spiritua.tessera.ui.screens.ScanScreen
import com.spiritua.tessera.ui.screens.CircleScreen
import com.spiritua.tessera.ui.screens.ContactScreen
import com.spiritua.tessera.ui.screens.ConversationScreen
import com.spiritua.tessera.ui.screens.EmojiScreen
import com.spiritua.tessera.ui.screens.HomeScreen
import com.spiritua.tessera.ui.screens.LexiconScreen
import com.spiritua.tessera.ui.screens.GoogleProfileScreen
import com.spiritua.tessera.ui.screens.LoginScreen
import com.spiritua.tessera.ui.screens.MosaicScreen
import com.spiritua.tessera.ui.screens.MultiKeyScreen
import com.spiritua.tessera.ui.screens.OnboardingScreen
import com.spiritua.tessera.ui.screens.OpenMessageScreen
import com.spiritua.tessera.ui.screens.OpeningScreen
import com.spiritua.tessera.ui.screens.PinScreen
import com.spiritua.tessera.ui.screens.RequestsScreen
import com.spiritua.tessera.ui.screens.SealScreen
import com.spiritua.tessera.ui.screens.SettingsScreen
import com.spiritua.tessera.ui.screens.ShieldScreen
import com.spiritua.tessera.ui.screens.SignupScreen
import com.spiritua.tessera.ui.screens.VerifyEmailScreen
import com.spiritua.tessera.ui.navigation.ChallengePlayRoute
import com.spiritua.tessera.ui.navigation.ChallengesRoute
import com.spiritua.tessera.ui.navigation.CircleInfoRoute
import com.spiritua.tessera.ui.navigation.CircleNewRoute
import com.spiritua.tessera.ui.navigation.PieceCercleRoute
import com.spiritua.tessera.ui.navigation.CircleRoomRoute
import com.spiritua.tessera.ui.navigation.ShareAskRoute
import com.spiritua.tessera.ui.navigation.VaultNewRoute
import com.spiritua.tessera.ui.navigation.VaultRoute
import com.spiritua.tessera.ui.screens.ChallengePlayScreen
import com.spiritua.tessera.ui.screens.ChallengesScreen
import com.spiritua.tessera.ui.screens.CircleInfoScreen
import com.spiritua.tessera.ui.screens.CircleNewScreen
import com.spiritua.tessera.ui.screens.CircleRoomScreen
import com.spiritua.tessera.ui.screens.CirclesListScreen
import com.spiritua.tessera.ui.screens.ShareAskScreen
import com.spiritua.tessera.ui.screens.sourceCercle
import com.spiritua.tessera.ui.screens.VaultNewScreen
import com.spiritua.tessera.ui.screens.VaultScreen

/**
 * Racine : animation d'ouverture → (pas de compte) accueil/connexion/inscription → (pas de code)
 * création du code → (verrouillé) biométrie + code → appli. Le verrouillage remplace toute l'appli :
 * l'état de navigation et les contenus déchiffrés sont abandonnés.
 */
@Composable
fun TesseraRoot(container: AppContainer, activity: FragmentActivity) {
    var opening by rememberSaveable { mutableStateOf(true) }
    // Fin de l'ouverture → la connexion reprend le logo à sa place (transition partagée, 610 ms).
    var fromOpening by remember { mutableStateOf(false) }
    val account by container.account.state.collectAsStateWithLifecycle()
    val locked by container.sessionLock.locked.collectAsStateWithLifecycle()
    // Recalculé à chaque connexion : après un effacement total, le code n'existe plus.
    var pinSet by remember(account.signedIn) { mutableStateOf(container.pin.isSet) }
    val deviceRole by container.deviceStore.role.collectAsStateWithLifecycle()

    if (opening) {
        OpeningScreen(onDone = { opening = false; fromOpening = true })
        return
    }
    // Clavier : l'appli est bord à bord (adjustResize ne redimensionne plus la fenêtre), donc tout le contenu
    // est remonté ici au-dessus du clavier (WindowInsets.ime, consommé : les imePadding et
    // navigationBarsPadding des écrans n'ajoutent pas de seconde marge). Les listes et colonnes défilantes
    // rétrécissent, et le champ qui a le focus reste visible.
    // Animaux des proches et le mien : toutes les fenêtres (listes, conversations, appels) les montrent.
    val contacts by container.vault.contacts.collectAsStateWithLifecycle()
    val portraits = remember(contacts, account.animal, account.handle) {
        buildMap {
            contacts.forEach { c -> c.animal?.let { put(com.spiritua.tessera.ui.components.clePortrait(c.handle), it) } }
            if (account.animal.isNotBlank()) put(com.spiritua.tessera.ui.components.clePortrait(account.handle.ifBlank { "L" }), account.animal)
        }
    }
    androidx.compose.runtime.CompositionLocalProvider(com.spiritua.tessera.ui.components.LocalPortraits provides portraits) {
    Box(Modifier.fillMaxSize().imePadding()) {
        when {
            !account.signedIn -> AuthFlow(container, fromOpening)
            !pinSet -> PinScreen(container, activity, setup = true) { pinSet = true }
            locked -> PinScreen(container, activity, setup = false) {}
            deviceRole == DeviceRole.PENDING -> PendingDeviceScreen(container)
            else -> SessionServeurHost(container) { MainFlow(container, activity) }
        }
    }
    }
}

/**
 * Session du serveur fermée : écran de reconnexion PAR-DESSUS l'appli (qui reste composée, pour ne jamais interrompre un
 * effacement ou une suppression de compte en cours). Session rouverte : l'appli repart de zéro, ses écoutes comprises.
 */
@Composable
private fun SessionServeurHost(container: AppContainer, contenu: @Composable () -> Unit) {
    val uid by com.spiritua.tessera.ui.screens.rememberSessionServeur(container)
    val compteUid = container.account.state.collectAsStateWithLifecycle().value.uid
    // Une session d'un autre compte n'est jamais acceptée : elle vaut une session fermée.
    val ouverte = uid != null && (!container.transport.isRemote || com.spiritua.tessera.ui.screens.RepriseSession.memeCompte(compteUid, uid.orEmpty()))
    var reprises by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var perdue by remember { mutableStateOf(false) }
    LaunchedEffect(ouverte) {
        if (ouverte) {
            if (perdue) { perdue = false; reprises++; com.spiritua.tessera.notify.PushSetup.syncAsync(container) }
        } else {
            delay(1_500) // déconnexion volontaire en cours : elle remplace l'écran d'elle-même
            perdue = true
        }
    }
    Box(Modifier.fillMaxSize()) {
        androidx.compose.runtime.key(reprises) { contenu() }
        if (perdue) {
            androidx.activity.compose.BackHandler {}
            Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }) { com.spiritua.tessera.ui.screens.ReconnexionScreen(container) }
        }
    }
}

@Composable
private fun AuthFlow(container: AppContainer, fromOpening: Boolean = false) {
    val nav = rememberNavController()
    var pendingHandle by rememberSaveable { mutableStateOf("") }
    // Nuit de Paris : on entre directement sur la connexion (planche 01), dans la continuité de l'ouverture.
    var introPlayed by rememberSaveable { mutableStateOf(false) }
    NavHost(nav, startDestination = LoginRoute) {
        composable<OnboardingRoute> {
            OnboardingScreen(onLogin = { nav.navigate(LoginRoute) }, onSignup = { nav.navigate(SignupRoute) })
        }
        composable<LoginRoute> {
            LoginScreen(
                container,
                onSignup = { nav.navigate(SignupRoute) },
                onNeedVerify = { nav.navigate(VerifyEmailRoute) },
                onGoogleProfile = { nav.navigate(GoogleProfileRoute(it)) },
                onForgot = { nav.navigate(ForgotPasswordRoute) },
                fromOpening = fromOpening && !introPlayed,
            )
            LaunchedEffect(Unit) { introPlayed = true }
        }
        composable<ForgotPasswordRoute> {
            ForgotPasswordScreen(container, onBack = { nav.popBackStack() })
        }
        composable<SignupRoute> {
            SignupScreen(
                container, onLogin = { if (!nav.popBackStack(LoginRoute, inclusive = false)) nav.navigate(LoginRoute) },
                onNeedVerify = { h -> pendingHandle = h; nav.navigate(VerifyEmailRoute) },
                onGoogleProfile = { nav.navigate(GoogleProfileRoute(it)) },
                onLegal = { nav.navigate(LegalRoute(it)) },
                onBack = { if (!nav.popBackStack()) nav.navigate(LoginRoute) },
            )
        }
        composable<LegalRoute> { e -> LegalScreen(onBack = { nav.popBackStack() }, initial = e.toRoute<LegalRoute>().doc?.let { runCatching { LegalDoc.valueOf(it) }.getOrNull() }) }
        composable<GoogleProfileRoute> { entry ->
            GoogleProfileScreen(container, entry.toRoute<GoogleProfileRoute>().email, onCancel = { nav.popBackStack() })
        }
        composable<VerifyEmailRoute> {
            VerifyEmailScreen(container, pendingHandle, onBack = { nav.popBackStack() })
        }
    }
}

private fun NavHostController.goTab(key: String) {
    val route: Any = when (key) {
        "mosaique" -> MosaicRoute
        "demandes" -> RequestsRoute
        "bouclier" -> ShieldRoute
        "cercles" -> CircleRoute
        "proches" -> AddContactRoute
        else -> HomeRoute
    }
    navigate(route) {
        popUpTo(HomeRoute) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
private fun MainFlow(container: AppContainer, activity: FragmentActivity) {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val dest = backStack?.destination?.route.orEmpty()
    // Barre d'onglets cachée tant que le clavier est ouvert (pas de double marge avec le clavier).
    val imeOpen = WindowInsets.isImeVisible
    val tab = if (imeOpen) null else when {
        // Mosaïque et Demandes : la capsule reste, sans onglet allumé (elles s'ouvrent depuis l'accueil).
        dest.contains("MosaicRoute") -> ""
        dest.contains("RequestsRoute") -> ""
        dest.contains("ShieldRoute") -> "bouclier"
        dest.contains("HomeRoute") -> "messages"
        dest.endsWith("CircleRoute") -> "cercles"
        dest.endsWith("AddContactRoute") -> "proches"
        else -> null
    }

    // Permission de notification (Android 13+) : « Nouveau message scellé » seulement.
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        container.vault.purgeExpired()
        // Après chaque déverrouillage : purge serveur des documents expirés dont on est propriétaire
        // (pas de TTL sur le forfait Spark). Au plus une fois par heure.
        runCatching { container.transport.purgeServer(minIntervalMs = 60L * 60 * 1000) }
    }
    // À chaque retour dans l'appli, la notification en attente disparaît.
    val cycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    androidx.compose.runtime.DisposableEffect(cycle) {
        val o = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_START) Notifier.cancelSealed(activity) }
        cycle.addObserver(o)
        onDispose { cycle.removeObserver(o) }
    }
    // Appli ouverte : écoute de la boîte (Firestore) ; chaque nouvelle enveloppe est authentifiée,
    // déchiffrée (Signal) puis rescellée localement. Notification locale générique si nouveaux éléments.
    LaunchedEffect(container.transport) {
        if (container.transport.isRemote) {
            container.transport.inbox().collect { items ->
                runCatching { container.messenger.processInbox(items) }
                val ids = items.filter { it.state == Schema.State.SEALED }.map { it.id }.toSet()
                if (container.notifications.hasUnseen(ids)) Notifier.showSealed(activity)
                container.notifications.markSeen(ids)
            }
        }
    }
    // Appareils liés (surveillance de ma liste signée, synchronisation), livraison rapide.
    DeviceEffects(container)
    // Sauvegarde des proches : mises à jour regroupées, demandes renvoyées par tranches, restauration proposée sur un nouveau téléphone.
    com.spiritua.tessera.ui.screens.SauvegardeEffects(container, accueil = dest.contains("HomeRoute")) { nav.navigate(com.spiritua.tessera.ui.navigation.SauvegardeRoute(proposer = true)) }
    // Menu « Partager » d'Android : l'écran de choix ne s'ouvre qu'ici, donc appli déverrouillée.
    val partageAttend by container.partage.disponible.collectAsStateWithLifecycle()
    val partageNumero by container.partage.numero.collectAsStateWithLifecycle()
    LaunchedEffect(partageAttend, partageNumero) {
        if (partageAttend) nav.navigate(com.spiritua.tessera.ui.navigation.PartageRoute) { launchSingleTop = true }
    }
    // Demandes de contact reçues (req/{moi}/items), traitées puis effacées du serveur.
    // Un appareil lié ne les traite pas : c'est le téléphone principal qui gère les contacts.
    LaunchedEffect(container.transport) {
        if (container.transport.isRemote && !container.devices.isLinked) {
            container.transport.contactRequests().collect { items ->
                runCatching { container.messenger.processRequests(items) }
            }
        }
    }

    // Mon image de profil : envoyée scellée aux proches qui ne l'ont pas encore (nouveau choix, nouveau proche).
    val monCompte by container.account.state.collectAsStateWithLifecycle()
    val proches by container.vault.contacts.collectAsStateWithLifecycle()
    val sansMonAnimal = proches.count { it.status == com.spiritua.tessera.data.Contact.ACTIVE && !it.blocked && !it.keyChanged && com.spiritua.tessera.messaging.Messenger.animalAEnvoyer(it, monCompte.animal) }
    LaunchedEffect(container.transport, monCompte.animal, sansMonAnimal > 0) {
        if (container.transport.isRemote && !container.devices.isLinked && sansMonAnimal > 0) {
            // Recommence tant qu'un proche ne l'a pas (réseau coupé, clé en cours de vérification…).
            for (pause in longArrayOf(2_500, 60_000, 300_000, 900_000)) {
                delay(pause)
                container.messenger.partagerAnimal(monCompte.animal)
            }
        }
    }

    // Cercles : composition et messages de chacun de mes Cercles, purge 24 h (module circles).
    LaunchedEffect(container.transport) {
        if (container.transport.isRemote) runCatching { container.circles.run() }
    }

    // Anneaux et fleurs : éclosions, envois et téléchargements tant que l'appli est ouverte.
    LaunchedEffect(container.transport) {
        if (container.transport.isRemote && !container.devices.isLinked) container.fleurs.run()
    }
    val fleursUi = com.spiritua.tessera.ui.fleurs.rememberFleursUi()
    val etatFleurs by container.fleurs.etat.collectAsStateWithLifecycle()
    val nonVues = remember(etatFleurs, proches) { if (container.devices.isLinked) 0 else container.fleurs.nonVues(etatFleurs) }

    // Cercle à appeler ou à rejoindre : choix audio ou vidéo, puis autorisations (AppelsCercleHost).
    var appelCercle by remember { mutableStateOf<String?>(null) }
    fun linkName(id: String) = container.vault.links.value.firstOrNull { it.id == id }?.name ?: Tr.s(R.string.contact)

    // Le geste « cercle » : listes et conversations ; une fois en mode simple, partout où l'on lit.
    val simple by container.account.state.collectAsStateWithLifecycle()
    val sansGeste = listOf("Challenge", "CallRoute", "Camera", "Guide", "AddQr", "LinkDevice").any { dest.contains(it) }
    val geste = !sansGeste && (simple.simpleMode || dest.contains("HomeRoute") || dest.contains("ConversationRoute") || dest.contains("Circle"))
    com.spiritua.tessera.ui.screens.ModeSimpleHost(container, activity, geste) {
    Box(Modifier.fillMaxSize()) {
        androidx.compose.runtime.CompositionLocalProvider(com.spiritua.tessera.ui.components.LocalNavBarShown provides (tab != null)) {
        NavHost(nav, startDestination = HomeRoute, modifier = Modifier.fillMaxSize()) {
            composable<HomeRoute> {
                Backdrop(toits = Toits.Haut) { HomeScreen(
                    container,
                    onLink = { nav.navigate(ConversationRoute(it)) },
                    onRequests = { nav.goTab("demandes") },
                    onSettings = { nav.navigate(SettingsRoute) },
                    onCircle = { nav.navigate(CircleRoute) },
                    onMosaic = { nav.goTab("mosaique") },
                    onAddContact = { nav.navigate(AddContactRoute) },
                    onAnneau = fleursUi::ouvrir,
                ) }
            }
            composable<MosaicRoute> { Backdrop { MosaicScreen(container) } }
            composable<RequestsRoute> { Backdrop { RequestsScreen(container) } }
            composable<ShieldRoute> {
                ShieldScreen(
                    container, onSettings = { nav.navigate(SettingsRoute) }, onLexicon = { nav.navigate(LexiconRoute) }, onEmoji = { nav.navigate(EmojiRoute) },
                    onLinkDevice = { nav.navigate(LinkDeviceRoute) },
                )
            }
            composable<ConversationRoute> { entry ->
                val r = entry.toRoute<ConversationRoute>()
                ConversationScreen(
                    container, r.linkId,
                    onBack = { nav.popBackStack() },
                    onOpen = { nav.navigate(OpenMessageRoute(it)) },
                    onSeal = { nav.navigate(SealRoute(r.linkId)) },
                    onContact = { nav.navigate(ContactRoute(r.linkId)) },
                    onCall = { video -> nav.navigate(CallRoute(r.linkId, video)) },
                    onCamera = { nav.navigate(CameraRoute(r.linkId)) },
                    onVideoCamera = { nav.navigate(VideoCameraRoute(r.linkId)) },
                    onChallenge = { nav.navigate(ChallengesRoute(r.linkId)) },
                    onShareText = { id -> if (container.transport.isRemote) nav.navigate(ShareAskRoute(id)) else nav.goTab("demandes") },
                    onReportText = { id -> nav.navigate(ReportRoute(r.linkId, id)) },
                )
            }
            composable<OpenMessageRoute> { entry ->
                val r = entry.toRoute<OpenMessageRoute>()
                OpenMessageScreen(
                    container, activity, r.messageId, onBack = { nav.popBackStack() },
                    onShare = { if (container.transport.isRemote) nav.navigate(ShareAskRoute(r.messageId)) else nav.goTab("demandes") },
                    onReport = { link, mid -> nav.navigate(ReportRoute(link, mid)) },
                )
            }
            composable<SealRoute> { entry ->
                val r = entry.toRoute<SealRoute>()
                SealScreen(container, r.linkId, onBack = { nav.popBackStack() }, onSent = { nav.popBackStack() })
            }
            composable<CircleRoute> {
                if (container.transport.isRemote) {
                    CirclesListScreen(container, onBack = { nav.popBackStack() }, onOpen = { nav.navigate(CircleRoomRoute(it)) }, onNew = { nav.navigate(CircleNewRoute) }, onAppel = { appelCercle = it })
                } else {
                    CircleScreen(onBack = { nav.popBackStack() }, onVault = { nav.navigate(MultiKeyRoute) })
                }
            }
            composable<CircleNewRoute> {
                CircleNewScreen(container, onBack = { nav.popBackStack() }, onCreated = { cid -> nav.popBackStack(); nav.navigate(CircleRoomRoute(cid)) })
            }
            composable<CircleRoomRoute> { e ->
                val r = e.toRoute<CircleRoomRoute>()
                CircleRoomScreen(container, r.circleId, onBack = { nav.popBackStack() }, onInfos = { nav.navigate(CircleInfoRoute(r.circleId)) }, onOpen = { nav.navigate(PieceCercleRoute(it)) }, onAppel = if (container.appelsGroupe == null) null else ({ appelCercle = r.circleId }))
            }
            composable<CircleInfoRoute> { e ->
                val r = e.toRoute<CircleInfoRoute>()
                CircleInfoScreen(
                    container, r.circleId, onBack = { nav.popBackStack() },
                    onQuitte = { if (!nav.popBackStack<CircleRoomRoute>(inclusive = true)) nav.popBackStack() },
                    onVault = { nav.navigate(VaultRoute(it)) }, onNewVault = { nav.navigate(VaultNewRoute(r.circleId)) },
                    onContact = { nav.navigate(ContactRoute(it)) },
                )
            }
            composable<PieceCercleRoute> { e ->
                val id = e.toRoute<PieceCercleRoute>().messageId
                // Éclair ouvert puis quitté avant la fin : la clé est détruite tout de suite.
                androidx.compose.runtime.DisposableEffect(id) {
                    onDispose { container.circles.store.run { if (message(id)?.let { it.opened && it.mode.singleView } == true) consumeSingleView(id) } }
                }
                OpenMessageScreen(container, activity, id, onBack = { nav.popBackStack() }, onShare = null, source = remember(id) { sourceCercle(container, id) })
            }
            composable<VaultNewRoute> { e ->
                val r = e.toRoute<VaultNewRoute>()
                VaultNewScreen(container, r.circleId, onBack = { nav.popBackStack() }, onCreated = { vid -> nav.popBackStack(); nav.navigate(VaultRoute(vid)) })
            }
            composable<VaultRoute> { e -> VaultScreen(container, e.toRoute<VaultRoute>().vaultId, onBack = { nav.popBackStack() }) }
            composable<ChallengesRoute> { e ->
                ChallengesScreen(container, e.toRoute<ChallengesRoute>().linkId, onBack = { nav.popBackStack() }, onPlay = { nav.navigate(ChallengePlayRoute(it)) })
            }
            composable<ChallengePlayRoute> { e -> ChallengePlayScreen(container, e.toRoute<ChallengePlayRoute>().challengeId, onBack = { nav.popBackStack() }) }
            composable<ShareAskRoute> { e ->
                ShareAskScreen(container, e.toRoute<ShareAskRoute>().messageId, onBack = { nav.popBackStack() }, onDone = { nav.popBackStack(); nav.goTab("demandes") })
            }
            composable<MultiKeyRoute> { MultiKeyScreen(onBack = { nav.popBackStack() }) }
            composable<CallRoute> { entry ->
                val r = entry.toRoute<CallRoute>()
                CallStartScreen(container, r.linkId, linkName(r.linkId), r.video, onBack = { nav.popBackStack() })
            }
            composable<ContactRoute> { entry ->
                val r = entry.toRoute<ContactRoute>()
                ContactScreen(
                    container, r.linkId,
                    onBack = { nav.popBackStack() },
                    onCall = { video -> nav.navigate(CallRoute(r.linkId, video)) },
                    onScanVerify = { nav.navigate(ScanRoute(r.linkId)) },
                    onReport = { nav.navigate(ReportRoute(r.linkId)) },
                )
            }
            composable<AddContactRoute> {
                if (container.devices.isLinked) LinkedOnlyScreen(onBack = { nav.popBackStack() })
                else AddContactScreen(
                    container, onBack = { nav.popBackStack() }, onScan = { nav.navigate(ScanRoute(null)) },
                    onQr = { nav.navigate(AddQrRoute) }, onContact = { nav.navigate(ContactRoute(it)) },
                )
            }
            composable<AddQrRoute> {
                if (container.devices.isLinked) LinkedOnlyScreen(onBack = { nav.popBackStack() })
                else AddQrScreen(container, onBack = { nav.popBackStack() }, onScan = { nav.navigate(ScanRoute(null)) })
            }
            composable<LinkDeviceRoute> { LinkDeviceScreen(container, onBack = { nav.popBackStack() }) }
            composable<ReportRoute> { entry ->
                val r = entry.toRoute<ReportRoute>()
                ReportScreen(container, r.linkId, r.messageId, onBack = { nav.popBackStack() })
            }
            composable<ScanRoute> { entry ->
                val r = entry.toRoute<ScanRoute>()
                ScanScreen(container, r.linkId, onBack = { nav.popBackStack() }, onDone = {
                    if (r.linkId == null) nav.popBackStack(HomeRoute, inclusive = false) else nav.popBackStack()
                })
            }
            composable<CameraRoute> { entry ->
                val r = entry.toRoute<CameraRoute>()
                CameraScreen(container, r.linkId, onBack = { nav.popBackStack() }, onSent = { nav.popBackStack() })
            }
            composable<SettingsRoute> { SettingsScreen(container, onBack = { nav.popBackStack() }, onLexicon = { nav.navigate(LexiconRoute) }, onLegal = { nav.navigate(LegalRoute()) }, onDeleteAccount = { nav.navigate(DeleteAccountRoute) }, onQr = { nav.navigate(AddContactRoute) }, onGuide = { nav.navigate(com.spiritua.tessera.ui.navigation.GuideRoute()) }, onAnimal = { nav.navigate(com.spiritua.tessera.ui.navigation.AnimalRoute) }, onSauvegarde = { nav.navigate(com.spiritua.tessera.ui.navigation.SauvegardeRoute()) }) }
            composable<com.spiritua.tessera.ui.navigation.SauvegardeRoute> { e -> com.spiritua.tessera.ui.screens.SauvegardeScreen(container, e.toRoute<com.spiritua.tessera.ui.navigation.SauvegardeRoute>().proposer, onBack = { nav.popBackStack() }) }
            composable<com.spiritua.tessera.ui.navigation.AnimalRoute> { com.spiritua.tessera.ui.screens.AnimalScreen(container, onBack = { nav.popBackStack() }) }
            composable<com.spiritua.tessera.ui.navigation.GuideRoute> { e -> com.spiritua.tessera.ui.guide.GuideScreen(e.toRoute<com.spiritua.tessera.ui.navigation.GuideRoute>().start, onBack = { nav.popBackStack() }) }
            composable<DeleteAccountRoute> { AccountDeletionScreen(container, onBack = { nav.popBackStack() }, onLegal = { nav.navigate(LegalRoute(LegalDoc.DELETION.name)) }) }
            composable<VideoCameraRoute> { entry ->
                val r = entry.toRoute<VideoCameraRoute>()
                VideoCameraScreen(container, r.linkId, onBack = { nav.popBackStack() }, onSent = { nav.popBackStack() })
            }
            composable<LegalRoute> { e -> LegalScreen(onBack = { nav.popBackStack() }, initial = e.toRoute<LegalRoute>().doc?.let { runCatching { LegalDoc.valueOf(it) }.getOrNull() }) }
            composable<LexiconRoute> { LexiconScreen(container, onBack = { nav.popBackStack() }) }
            composable<com.spiritua.tessera.ui.navigation.PartageRoute> { com.spiritua.tessera.ui.screens.PartageScreen(container, onBack = { nav.popBackStack() }) }
            composable<EmojiRoute> { EmojiScreen(onBack = { nav.popBackStack() }) }
        }
        }
        if (tab != null) {
            NavCapsule(
                current = tab,
                onTab = { nav.goTab(it) },
                fleur = { com.spiritua.tessera.ui.fleurs.FleurBarre(fleursUi, nonVues) },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
        // Anneaux et Champ de fleurs, par-dessus l'écran et la barre.
        if (container.transport.isRemote) com.spiritua.tessera.ui.fleurs.FleursHost(container, fleursUi, barreVisible = tab == "messages") { uid -> fleursUi.anneau = null; nav.navigate(ReportRoute(uid)) }
        com.spiritua.tessera.ui.guide.GuideWelcome(onStart = { nav.navigate(com.spiritua.tessera.ui.navigation.GuideRoute(com.spiritua.tessera.ui.guide.GuideCatalog.PARCOURS)) })
        // Appel en cours ou entrant : au-dessus de tout (sonnerie appli ouverte et déverrouillée).
        CallOverlay(container, onCallBack = { uid, video -> nav.navigate(CallRoute(uid, video)) }, onMessage = { uid -> nav.navigate(ConversationRoute(uid)) })
        com.spiritua.tessera.ui.screens.AppelsCercleHost(container, appelCercle) { appelCercle = it }
    }
    }
}
