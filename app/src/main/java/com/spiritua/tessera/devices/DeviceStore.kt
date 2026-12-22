package com.spiritua.tessera.devices

import com.spiritua.tessera.security.EncryptedFileStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/** Rôle de CE téléphone dans le compte. */
enum class DeviceRole {
    /** Installation antérieure ou compte neuf : sera considéré comme principal une fois en service. */
    UNSET,
    /** Appareil principal (identifiant 1) : sa clé d'identité est celle du compte. */
    PRIMARY,
    /** Appareil lié (identifiant 2 à 5), identité propre, contacts gérés par le principal. */
    LINKED,
    /** Connecté à un compte déjà en service ailleurs : lier par QR, ou devenir le principal. */
    PENDING,
}

/** Alerte de sécurité liée aux appareils, affichée dans le Bouclier. */
@Serializable
data class DeviceAlert(val at: Long, val text: String, val danger: Boolean = false)

/** Liste d'appareils déjà acceptée pour un compte (anti-retour arrière, détection d'ajout). */
@Serializable
data class KnownList(val v: Long, val devices: Map<Int, String>, val checkedAt: Long)

/** Copie d'un message déposée pour un autre appareil (pour la retirer avec l'original). */
@Serializable
data class CopyRef(val uid: String, val box: String, val mid: String, val at: Long)

/**
 * État local des appareils (chiffré au repos, comme le reste) : rôle, identifiant, clé du compte,
 * listes acceptées par compte, noms des appareils, alertes, copies récentes.
 */
class DeviceStore(private val store: EncryptedFileStore) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _role = MutableStateFlow(readRole())
    val role: StateFlow<DeviceRole> = _role.asStateFlow()

    private val _alerts = MutableStateFlow(readAlerts())
    val alerts: StateFlow<List<DeviceAlert>> = _alerts.asStateFlow()

    /** Ma propre liste (appareils liés de MON compte), pour l'écran. */
    private val _mine = MutableStateFlow(known(OWN))
    val mine: StateFlow<KnownList?> = _mine.asStateFlow()

    private val _names = MutableStateFlow(readNames())
    val names: StateFlow<Map<Int, String>> = _names.asStateFlow()

    private fun readRole(): DeviceRole =
        runCatching { DeviceRole.valueOf(store.getString(K_ROLE) ?: "UNSET") }.getOrDefault(DeviceRole.UNSET)

    fun setRole(role: DeviceRole, deviceId: Int = 1) {
        store.putString(K_ROLE, role.name)
        store.putInt(K_ID, deviceId)
        _role.value = role
    }

    /** Identifiant libsignal de CE téléphone (1 = principal). */
    fun deviceId(): Int = if (_role.value == DeviceRole.LINKED) store.getInt(K_ID) ?: 1 else 1

    /** Clé d'identité du compte (celle de l'appareil principal), base64 ; connue des appareils liés. */
    var accountIdentity: String?
        get() = store.getString(K_AIK)
        set(v) { if (v == null) store.remove(K_AIK) else store.putString(K_AIK, v) }

    // ---------- Listes acceptées ----------

    fun known(uid: String): KnownList? =
        store.getString(K_KNOWN + uid)?.let { runCatching { json.decodeFromString(KnownList.serializer(), it) }.getOrNull() }

    fun saveKnown(uid: String, list: KnownList, own: Boolean) {
        store.putString(K_KNOWN + (if (own) OWN else uid), json.encodeToString(KnownList.serializer(), list))
        if (own) _mine.value = list
    }

    fun ownKnown(): KnownList? = known(OWN)

    // ---------- Noms (jamais publiés en clair) ----------

    private fun readNames(): Map<Int, String> = store.getString(K_NAMES)?.let {
        runCatching { json.decodeFromString(MapSerializer(Int.serializer(), String.serializer()), it) }.getOrNull()
    } ?: emptyMap()

    fun setNames(names: Map<Int, String>) {
        store.putString(K_NAMES, json.encodeToString(MapSerializer(Int.serializer(), String.serializer()), names))
        _names.value = names
    }

    // ---------- Alertes ----------

    private fun readAlerts(): List<DeviceAlert> = store.getString(K_ALERTS)?.let {
        runCatching { json.decodeFromString(ListSerializer(DeviceAlert.serializer()), it) }.getOrNull()
    } ?: emptyList()

    @Synchronized
    fun addAlert(text: String, danger: Boolean = false) {
        val next = (listOf(DeviceAlert(System.currentTimeMillis(), text, danger)) + _alerts.value).take(20)
        store.putString(K_ALERTS, json.encodeToString(ListSerializer(DeviceAlert.serializer()), next))
        _alerts.value = next
    }

    fun clearAlerts() {
        store.remove(K_ALERTS)
        _alerts.value = emptyList()
    }

    // ---------- Copies (retrait) ----------

    @Synchronized
    fun addCopies(primaryMid: String, copies: List<CopyRef>) {
        if (copies.isEmpty()) return
        val now = System.currentTimeMillis()
        // On ne garde que les copies encore retirables (5 min, + marge).
        store.keys(K_COPY).forEach { k ->
            val list = store.getString(k)?.let { runCatching { json.decodeFromString(ListSerializer(CopyRef.serializer()), it) }.getOrNull() }
            if (list == null || list.all { now - it.at > 15 * 60_000L }) store.remove(k)
        }
        store.putString(K_COPY + primaryMid, json.encodeToString(ListSerializer(CopyRef.serializer()), copies))
    }

    fun copies(primaryMid: String): List<CopyRef> = store.getString(K_COPY + primaryMid)?.let {
        runCatching { json.decodeFromString(ListSerializer(CopyRef.serializer()), it) }.getOrNull()
    } ?: emptyList()

    // ---------- Synchronisation (empreinte du dernier envoi) ----------

    var lastSyncHash: String?
        get() = store.getString(K_SYNC)
        set(v) { if (v == null) store.remove(K_SYNC) else store.putString(K_SYNC, v) }

    fun wipe() {
        store.wipe()
        _role.value = DeviceRole.UNSET
        _alerts.value = emptyList()
        _mine.value = null
        _names.value = emptyMap()
    }

    private companion object {
        const val OWN = "~moi"
        const val K_ROLE = "role"
        const val K_ID = "id"
        const val K_AIK = "aik"
        const val K_KNOWN = "known."
        const val K_NAMES = "names"
        const val K_ALERTS = "alerts"
        const val K_COPY = "copy."
        const val K_SYNC = "sync"
    }
}
