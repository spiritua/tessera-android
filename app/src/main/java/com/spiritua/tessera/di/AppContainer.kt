package com.spiritua.tessera.di

import android.content.Context
import com.google.firebase.FirebaseApp
import com.spiritua.tessera.BuildConfig
import com.spiritua.tessera.calls.CallEngine
import com.spiritua.tessera.calls.UnavailableCallEngine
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
import com.spiritua.tessera.lex.ShorthandDictionary
import com.spiritua.tessera.messaging.MessageService
import com.spiritua.tessera.messaging.Messenger
import com.spiritua.tessera.ui.auth.AccountSetup
import com.spiritua.tessera.notify.NotificationMemory
import com.spiritua.tessera.security.AccountStore
import com.spiritua.tessera.security.EncryptedFileStore
import com.spiritua.tessera.security.PinManager
import com.spiritua.tessera.security.SessionLock
import com.spiritua.tessera.transport.LocalDemoTransport
import com.spiritua.tessera.transport.PurgeLedger
import com.spiritua.tessera.transport.Transport
import com.spiritua.tessera.transport.firebase.FirebaseTransport
import java.io.File

/** Assemblage manuel des dépendances (pas de framework d'injection). */
class AppContainer(context: Context) {
    private val app = context.applicationContext
    val appContext: Context get() = app
    private val secureDir = File(app.noBackupFilesDir, "secure")

    private fun store(name: String) = EncryptedFileStore(File(secureDir, "$name.bin"), "tessera/$name")

    val account: AccountStore by lazy { AccountStore(store("account")) }
    val pin: PinManager by lazy { PinManager(store("pin")) }
    val notifications: NotificationMemory by lazy { NotificationMemory(store("notif")) }
    /** Clé d'accès de MA boîte (remise aux contacts, chiffrée de bout en bout ; seule son empreinte est publiée). */
    val mailboxKeys: EncryptedFileStore by lazy { store("mailbox") }
    val sessionLock = SessionLock()

    /** Firebase n'est utilisé que si l'appli a été compilée avec google-services.json. */
    val firebaseEnabled: Boolean by lazy {
        BuildConfig.FIREBASE_CONFIGURED && runCatching { FirebaseApp.getApps(app).isNotEmpty() }.getOrDefault(false)
    }

    /** Blobs et autorisations à supprimer du serveur après expiration (purge sans TTL, chiffré au repos). */
    val purgeLedger: PurgeLedger by lazy {
        val s = store("purge")
        PurgeLedger(load = { s.getString("ledger") }, save = { s.putString("ledger", it) })
    }

    /** Appareils liés : rôle et identifiant de CE téléphone (docs/SECURITE.md § 12). */
    val deviceStore: DeviceStore by lazy { DeviceStore(store("devices")) }

    val transport: Transport by lazy { if (firebaseEnabled) FirebaseTransport(purgeLedger) { deviceStore.deviceId() } else LocalDemoTransport() }

    val crypto: CryptoEngine by lazy {
        SignalCryptoEngine(TesseraProtocolStore(FileBackend(store("signal"))), { account.state.value.uid }, { deviceStore.deviceId() })
    }

    val messages: MessageService by lazy {
        MessageService(crypto, transport, { account.state.value.uid }, { deviceStore.deviceId() }).also { it.devices = devices }
    }
    val shorthand: ShorthandDictionary by lazy { ShorthandDictionary(app) }
    val calls: CallEngine by lazy { UnavailableCallEngine() }
    /** Mode serveur : vrais contacts et messages, persistés chiffrés. Mode démo : données de démonstration. */
    val vault: VaultRepository by lazy { VaultRepository(if (firebaseEnabled) store("vault") else null) }

    val messenger: Messenger by lazy {
        Messenger(crypto, transport, messages, vault, account, mailboxKeys) { AccountSetup.rotateAccessKey(this) }
    }

    // ----- Appareils liés, signalements avec preuves, livraison rapide (agent « appareils ») -----
    private val deviceTransport: DeviceTransport by lazy {
        (transport as? FirebaseTransport)?.let { FirebaseDeviceTransport(it) } ?: NoDeviceTransport()
    }
    val devices: DeviceManager by lazy {
        DeviceManager(crypto, transport, deviceTransport, deviceStore, vault, account, mailboxKeys) { SecurityNotifier.show(app, it) }
    }
    val reports: ReportService by lazy { ReportService(transport, vault, messenger, account) }
    val fastDelivery: FastDelivery by lazy { FastDelivery(store("fast")) }
}
