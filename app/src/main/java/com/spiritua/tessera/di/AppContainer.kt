package com.spiritua.tessera.di

import com.spiritua.tessera.R
import com.spiritua.tessera.i18n.Tr
import android.content.Context
import com.google.firebase.FirebaseApp
import com.spiritua.tessera.BuildConfig
import com.spiritua.tessera.calls.CallConfig
import com.spiritua.tessera.calls.CallEngine
import com.spiritua.tessera.calls.RelaisAppel
import com.spiritua.tessera.circles.CircleEngine
import com.spiritua.tessera.circles.CircleStore
import com.spiritua.tessera.circles.Direct
import com.spiritua.tessera.calls.UnavailableCallEngine
import com.spiritua.tessera.calls.WebRtcCallEngine
import com.spiritua.tessera.crypto.CryptoEngine
import com.spiritua.tessera.crypto.signal.FileBackend
import com.spiritua.tessera.crypto.signal.SignalCryptoEngine
import com.spiritua.tessera.crypto.signal.TesseraProtocolStore
import com.spiritua.tessera.data.VaultRepository
import com.spiritua.tessera.devices.DeviceManager
import com.spiritua.tessera.devices.DeviceStore
import com.spiritua.tessera.devices.DeviceTransport
import com.spiritua.tessera.devices.NoDeviceTransport
import com.spiritua.tessera.moderation.ReportService
import com.spiritua.tessera.notify.FastDelivery
import com.spiritua.tessera.notify.SecurityNotifier
import com.spiritua.tessera.transport.firebase.FirebaseDeviceTransport
import com.spiritua.tessera.fleurs.CanalDirect
import com.spiritua.tessera.fleurs.FichiersFleurs
import com.spiritua.tessera.fleurs.FleursMoteur
import com.spiritua.tessera.lex.ShorthandDictionary
import com.spiritua.tessera.messaging.Frappe
import com.spiritua.tessera.messaging.MessageService
import com.spiritua.tessera.messaging.Messenger
import com.spiritua.tessera.ui.auth.AccountSetup
import com.spiritua.tessera.notify.NotificationMemory
import com.spiritua.tessera.partage.EnvoiLuzelle
import com.spiritua.tessera.partage.PartageEntrant
import com.spiritua.tessera.sauvegarde.SauvegardeService
import com.spiritua.tessera.sauvegarde.SourceLuzelle
import com.spiritua.tessera.sauvegarde.SuiviSauvegarde
import com.spiritua.tessera.security.AccountStore
import com.spiritua.tessera.security.EncryptedFileStore
import com.spiritua.tessera.security.PinManager
import com.spiritua.tessera.security.SessionLock
import com.spiritua.tessera.security.KeystoreVault
import com.spiritua.tessera.security.VaultKeys
import com.spiritua.tessera.messaging.Quarantine
import android.os.SystemClock
import android.provider.Settings
import com.spiritua.tessera.transport.LocalDemoTransport
import com.spiritua.tessera.transport.PurgeLedger
import com.spiritua.tessera.transport.Transport
import com.spiritua.tessera.transport.firebase.FirebaseCircleBackend
import com.spiritua.tessera.transport.firebase.FirebaseFrappe
import com.spiritua.tessera.transport.firebase.FirebaseSauvegarde
import com.spiritua.tessera.transport.firebase.FirebaseTransport
import com.spiritua.tessera.transport.firebase.ServerFunctions
import java.io.File

/** Assemblage manuel des dépendances (pas de framework d'injection). */
class AppContainer(context: Context) {
    private val app = context.applicationContext
    val appContext: Context get() = app
    private val secureDir = File(app.noBackupFilesDir, "secure")
    init { com.spiritua.tessera.ui.auth.SetupJournal.attach(File(app.noBackupFilesDir, "diag")) }

    private fun store(name: String) = EncryptedFileStore(File(secureDir, "$name.bin"), "tessera/$name")

    // ----- Coffre local à deux couches (AUD-04, docs/SECURITE.md § 6) -----
    private val pinStore: EncryptedFileStore by lazy { store("pin") }
    /** Clé du coffre local (ouverte par le code ou la biométrie, CryptoObject). */
    val vaultKeys: VaultKeys by lazy { VaultKeys(pinStore) { KeystoreVault.pepper(app, it) } }
    /** Magasin sensible : couche 1 (Keystore) + couche 2 (clé du coffre, illisible sans le code). Une instance par fichier. */
    private fun sealedStore(name: String) = EncryptedFileStore(File(secureDir, "$name.bin"), "tessera/$name", vaultKeys)
    private val signalStore by lazy { sealedStore("signal") }
    private val vaultStore by lazy { sealedStore("vault") }
    private val circlesStore by lazy { sealedStore("circles") }
    private val quarantineStore by lazy { sealedStore("quarantine") }
    private val sauvegardeStore by lazy { sealedStore("sauvegarde") }
    private val fleursStore by lazy { sealedStore("fleurs") }

    val account: AccountStore by lazy { AccountStore(store("account")) }
    val pin: PinManager by lazy {
        PinManager(
            pinStore, vaultKeys,
            elapsed = { SystemClock.elapsedRealtime() },
            bootId = { runCatching { Settings.Global.getInt(app.contentResolver, Settings.Global.BOOT_COUNT).toString() }.getOrDefault("?") },
        ).also { p ->
            p.migrate = {
                // Réécriture en couche 2 de chaque magasin sensible (les fichiers absents sont ignorés).
                listOf(signalStore, vaultStore, circlesStore, mailboxKeys, quarantineStore, sauvegardeStore, fleursStore).forEach { it.rewrite() }
            }
        }
    }
    val notifications: NotificationMemory by lazy { NotificationMemory(store("notif")) }
    /** Clé d'accès de MA boîte (remise aux contacts, chiffrée de bout en bout ; seule son empreinte est publiée). */
    val mailboxKeys: EncryptedFileStore by lazy { sealedStore("mailbox") }
    /** Messages d'un contact dont la clé a changé, retenus jusqu'à acceptation de la nouvelle clé (AUD-08). */
    val quarantine: Quarantine by lazy {
        Quarantine(load = { quarantineStore.getString("q") }, save = { quarantineStore.putString("q", it) })
    }
    val sessionLock = SessionLock()

    /**
     * Les magasins sensibles sont-ils lisibles maintenant ? (coffre local ouvert, ou installation pas
     * encore migrée). Faux après un redémarrage de l'appli tant que le code n'a pas été saisi : les
     * tâches de fond ne touchent alors qu'aux magasins de couche 1 (notifications, purge serveur).
     */
    val sensitiveReadable: Boolean get() = vaultKeys.isUnlocked || vaultKeys.legacyAllowed()

    /** Coffre local ouvert (code ou biométrie) : relit ce qui n'avait pas pu l'être verrouillé. */
    fun onVaultUnlocked() {
        runCatching { vault.ensureLoaded() }
        if (circlesLazy.isInitialized()) runCatching { circles.store.ensureLoaded() }
        if (fleursLazy.isInitialized()) runCatching { fleurs.ensureLoaded() }
        runCatching { quarantine.purge(System.currentTimeMillis()) }
    }

    /** Firebase n'est utilisé que si l'appli a été compilée avec google-services.json. */
    val firebaseEnabled: Boolean by lazy {
        BuildConfig.FIREBASE_CONFIGURED && runCatching { FirebaseApp.getApps(app).isNotEmpty() }.getOrDefault(false)
    }

    /** Blobs et autorisations à supprimer du serveur après expiration (purge sans TTL, chiffré au repos). */
    val purgeLedger: PurgeLedger by lazy {
        val s = store("purge")
        PurgeLedger(load = { s.getString("ledger") }, save = { s.putString("ledger", it) })
    }

    /** Appareils liés : rôle et identifiant de CE téléphone (docs/SECURITE.md § 13). */
    val deviceStore: DeviceStore by lazy { DeviceStore(store("devices")) }

    val transport: Transport by lazy { if (firebaseEnabled) FirebaseTransport(purgeLedger) { deviceStore.deviceId() } else LocalDemoTransport() }

    val crypto: CryptoEngine by lazy {
        SignalCryptoEngine(TesseraProtocolStore(FileBackend(signalStore)), { account.state.value.uid }, { deviceStore.deviceId() })
    }

    val messages: MessageService by lazy {
        MessageService(crypto, transport, { account.state.value.uid }, { deviceStore.deviceId() }).also { it.devices = devices }
    }
    val shorthand: ShorthandDictionary by lazy { ShorthandDictionary(app) }
    /** Relais TURN des appels : identifiants temporaires, en mémoire seulement. */
    val relais: RelaisAppel by lazy {
        RelaisAppel(demander = { if (firebaseEnabled) ServerFunctions.relaisAppel() else null }, fixe = CallConfig.relaisFixe)
    }
    /** Appels WebRTC (mode serveur) ; signalisation par messages scellés (voir Messenger.onCallSignal). */
    val calls: CallEngine by lazy {
        if (firebaseEnabled) WebRtcCallEngine(app, com.spiritua.tessera.calls.CanalMessagerie(messenger, transport), { account.state.value.uid }) {
            // Signalisation adressée à l'appareil principal seulement : un appareil lié ne sonnerait pas
            // et ne recevrait pas la réponse (docs/SECURITE.md § 13.5).
            if (devices.isLinked) Tr.s(R.string.appareil_lie_appels_passent_par) else null
        }.also { e ->
            e.relayOnly = { account.state.value.relayOnly }
            e.relais = { attente -> relais.obtenir(attente) }
            e.occupeAilleurs = { groupeLazy.isInitialized() && appelsGroupe?.occupe == true }
        } else UnavailableCallEngine()
    }
    private val groupeLazy: Lazy<com.spiritua.tessera.calls.MoteurAppelGroupe?> = lazy {
        if (!firebaseEnabled) null
        else com.spiritua.tessera.calls.MoteurAppelGroupe(app, com.spiritua.tessera.calls.CanalCercle { circles }, { account.state.value.uid }) {
            if (devices.isLinked) Tr.s(R.string.appareil_lie_appels_passent_par) else null
        }.also { e ->
            e.relayOnly = { account.state.value.relayOnly }
            e.relais = { attente -> relais.obtenir(attente) }
            e.occupeAilleurs = {
                calls.state.value.phase in setOf(CallEngine.Phase.OUTGOING, CallEngine.Phase.RINGING, CallEngine.Phase.CONNECTING, CallEngine.Phase.ACTIVE)
            }
            e.ecransPrets = ECRANS_APPEL_GROUPE
        }
    }
    /** Appels de groupe d'un Cercle (docs/CERCLES.md § 1 ter) ; null en mode démo. */
    val appelsGroupe: com.spiritua.tessera.calls.MoteurAppelGroupe? by groupeLazy
    /** Mode serveur : vrais contacts et messages, persistés chiffrés. Mode démo : données de démonstration. */
    val vault: VaultRepository by lazy { VaultRepository(if (firebaseEnabled) vaultStore else null) }

    /**
     * Effacement local total (suppression du compte) : clés Signal, code, boîte, coffre, registre de
     * purge, notifications, puis tous les fichiers chiffrés et temporaires restants ; le compte passe
     * à « déconnecté » en dernier (retour à l'accueil).
     */
    fun wipeEverything() {
        runCatching { fastDelivery.set(app, false) }
        // Jeton FCM invalidé chez Google (le document serveur est supprimé par deleteAccountData).
        if (firebaseEnabled) runCatching { com.google.firebase.messaging.FirebaseMessaging.getInstance().deleteToken() }
        runCatching { relais.oublier() }
        runCatching { devices.wipe() }
        runCatching { crypto.wipe() }
        runCatching { mailboxKeys.wipe() }
        runCatching { vault.wipe() }
        runCatching { circles.wipe() }
        runCatching { fleurs.wipe() }
        runCatching { fleursStore.wipe() }
        runCatching { quarantine.clear() }
        runCatching { quarantineStore.wipe() }
        runCatching { sauvegardeStore.wipe() }
        runCatching { pin.clear() }
        runCatching { store("purge").wipe() }
        runCatching { store("notif").wipe() }
        runCatching { com.spiritua.tessera.media.VideoPrep.wipeTemp(app) }
        runCatching { secureDir.listFiles()?.filter { it.name != "account.bin" }?.forEach { it.delete() } }
        if (firebaseEnabled) runCatching { viderCacheFirestore() }
        account.signOutAndWipe()
    }

    /** Copie locale de Firestore (enveloppes chiffrées, mais aussi listes d'appareils et de Cercles) : détruite avec le reste. */
    private fun viderCacheFirestore() {
        val base = com.google.firebase.firestore.FirebaseFirestore.getInstance()
        val surPlace = java.util.concurrent.Executor { it.run() }
        val fini = java.util.concurrent.CountDownLatch(1)
        base.terminate().continueWithTask(surPlace) { base.clearPersistence() }.addOnCompleteListener(surPlace) { fini.countDown() }
        fini.await(3, java.util.concurrent.TimeUnit.SECONDS)
    }

    val messenger: Messenger by lazy {
        Messenger(crypto, transport, messages, vault, account, mailboxKeys, quarantine) { AccountSetup.rotateAccessKey(this) }
            .also { m ->
                m.onCallSignal = { from, content, at -> calls.onSignal(from, content, at) }
                m.extension = { item, from, content ->
                    if (content.kind == FleursMoteur.KIND) {
                        // Seul un nouveau pétale s'annonce ; lucioles, commentaires et accords arrivent sans bruit.
                        if (devices.isLinked || !fleurs.recevoir(item, from, content)) m.signauxAppel += item.id
                    } else circles.onDirect(item, from, content)
                }
                m.frappe = frappe
                m.avantBlocage = { uid -> if (firebaseEnabled && !devices.isLinked) fleurs.rompre(uid) }
            }
    }

    /** « En train d'écrire » (réglage éteint au départ) ; null en mode démo. */
    val frappe: Frappe? by lazy { if (firebaseEnabled) Frappe(vault, account, FirebaseFrappe(), { devices.isLinked }) else null }
    /** Contenu reçu du menu « Partager » d'Android. */
    val partage: PartageEntrant by lazy { PartageEntrant(app, { sessionLock.locked.value }, EnvoiLuzelle({ messenger }, { circles })) }

    /** Cercles, coffres de Cercle, défis puzzle, partage avec consentement (mode serveur). */
    private val direct: Direct by lazy {
        Direct(crypto, messages, { messenger }, vault, account).also { d ->
            // Cercles, défis et partages ne sont adressés qu'à l'appareil principal (docs/SECURITE.md § 13.5).
            d.blocked = { if (devices.isLinked) Tr.s(R.string.appareil_lie_cercles_defis_partages) else null }
        }
    }
    private val circlesLazy: Lazy<CircleEngine> = lazy {
        CircleEngine(
            direct,
            CircleStore(if (firebaseEnabled) circlesStore else null),
            transport,
            (transport as? FirebaseTransport)?.let { FirebaseCircleBackend(it) },
        ).also { c ->
            if (ECRANS_APPEL_GROUPE) c.onAppel = { cid, de, signal, at -> appelsGroupe?.recevoir(cid, de, signal, at) }
        }
    }
    val circles: CircleEngine by circlesLazy

    /** Anneaux et fleurs (docs/FLEURS.md) : appareil principal seulement, comme les Cercles. */
    private val fleursLazy: Lazy<FleursMoteur> = lazy {
        FleursMoteur(CanalDirect(direct), transport, { fleursStore.getString("e") }, { fleursStore.putString("e", it) }, FichiersFleurs(File(app.noBackupFilesDir, "fleurs")), reveilFond = { runCatching { com.spiritua.tessera.notify.InboxCheckWorker.runOnce(app, 8L) } })
    }
    val fleurs: FleursMoteur by fleursLazy

    // ----- Appareils liés, signalements avec preuves, livraison rapide (agent « appareils ») -----
    private val deviceTransport: DeviceTransport by lazy {
        (transport as? FirebaseTransport)?.let { FirebaseDeviceTransport(it) } ?: NoDeviceTransport()
    }
    val devices: DeviceManager by lazy {
        DeviceManager(crypto, transport, deviceTransport, deviceStore, vault, account, mailboxKeys) { SecurityNotifier.show(app, it) }
    }
    /** Sauvegarde chiffrée des contacts (docs/SECURITE.md § 21) ; null en mode démo. */
    val sauvegarde: SauvegardeService? by lazy {
        (transport as? FirebaseTransport)?.let { t ->
            SauvegardeService(
                sauvegardeStore, FirebaseSauvegarde(t),
                SourceLuzelle(vault, account, { circles.store }, crypto, t, devices, { messenger }, mailboxKeys),
                { account.state.value.uid },
            )
        }
    }
    /** Mises à jour automatiques de la sauvegarde, restauration proposée, demandes renvoyées ; null en mode démo. */
    val suiviSauvegarde: SuiviSauvegarde? by lazy {
        sauvegarde?.let { s ->
            SuiviSauvegarde(s, sauvegardeStore, { account.state.value.uid }, alerter = { SecurityNotifier.show(app, Tr.s(R.string.sauv_alerte, Tr.s(it.texte))) })
        }
    }

    /**
     * Téléphone vidé : l'état de la sauvegarde part avec les contacts. Sinon, après reconnexion au même compte,
     * la mise à jour automatique remplacerait la sauvegarde du serveur par une liste vide.
     */
    suspend fun oublierSauvegardeLocale() {
        // Laisse finir un envoi en cours, qui sinon renoterait son état juste après.
        kotlinx.coroutines.withTimeoutOrNull(5_000) { sauvegarde?.oublier() }
        sauvegardeStore.wipe()
        suiviSauvegarde?.relire(null)
    }
    val reports: ReportService by lazy { ReportService(transport, vault, messenger, account) }
    val fastDelivery: FastDelivery by lazy { FastDelivery(store("fast")) }
    /** Jeton FCM publié par CE téléphone (notify/PushSetup) : couche 1, lisible en arrière-plan. */
    val pushState: EncryptedFileStore by lazy { store("push") }

    companion object {
        /** Écrans des appels de groupe branchés (AppelGroupeScreen). Faux : les signaux reçus sont ignorés, comme par une ancienne version. */
        const val ECRANS_APPEL_GROUPE = true
    }
}
