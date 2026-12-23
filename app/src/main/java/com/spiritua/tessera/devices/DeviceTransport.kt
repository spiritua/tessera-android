package com.spiritua.tessera.devices

import com.spiritua.tessera.R
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.crypto.CryptoEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/** Document devs/{uid} tel que le serveur le rend (non vérifié). */
class RemoteList(val list: ByteArray, val signature: ByteArray, val version: Long)

/** Document links/{uid} (liaison en cours). */
class LinkDoc(val ephemeral: ByteArray, val response: ByteArray?, val answer: ByteArray?, val createdAt: Long)

/**
 * Accès serveur propre aux appareils liés (devs, keys/{uid}/dev/{d}, dmail, links).
 * Implémentation Firebase : transport/firebase/FirebaseDeviceTransport.kt.
 */
interface DeviceTransport {
    val available: Boolean

    suspend fun fetchList(uid: String): Result<RemoteList?>
    fun watchList(uid: String): Flow<RemoteList?>
    /** Écrit MA liste ([create] : première version). */
    suspend fun putList(list: ByteArray, signature: ByteArray, version: Long, create: Boolean): Result<Unit>
    /** Plancher serveur de MA version de liste (devv/{uid}, audit X13) ; la prochaine version doit le dépasser. */
    suspend fun versionFloor(): Long? = null

    suspend fun fetchDeviceBundle(uid: String, deviceId: Int): CryptoEngine.PublicBundle?
    suspend fun putDeviceBundle(deviceId: Int, bundle: CryptoEngine.PublicBundle): Result<Unit>
    suspend fun deleteDeviceBundle(deviceId: Int): Result<Unit>

    /** Dépose une copie scellée dans dmail/{toUid}/{box} ; renvoie son identifiant. */
    suspend fun sendCopy(toUid: String, box: String, accessKey: ByteArray, envelope: ByteArray, retractHash: ByteArray): Result<String>
    suspend fun retractCopy(toUid: String, box: String, mid: String, retractSecret: ByteArray): Result<Unit>
    /** Efface (au mieux) la boîte d'un appareil révoqué de MON compte. */
    suspend fun clearBox(deviceId: Int)

    suspend fun createLink(ephemeral: ByteArray): Result<Unit>
    suspend fun getLink(): Result<LinkDoc?>
    fun watchLink(): Flow<LinkDoc?>
    suspend fun respondLink(response: ByteArray): Result<Unit>
    suspend fun answerLink(answer: ByteArray): Result<Unit>
    suspend fun deleteLink()
}

/** Mode démo hors ligne : pas d'appareils liés. */
class NoDeviceTransport : DeviceTransport {
    override val available = false
    private fun <T> no(): Result<T> = Result.failure(IllegalStateException(Tr.s(R.string.indisponible_mode_demo_hors_ligne)))
    override suspend fun fetchList(uid: String): Result<RemoteList?> = Result.success(null)
    override fun watchList(uid: String): Flow<RemoteList?> = flowOf(null)
    override suspend fun putList(list: ByteArray, signature: ByteArray, version: Long, create: Boolean) = no<Unit>()
    override suspend fun fetchDeviceBundle(uid: String, deviceId: Int): CryptoEngine.PublicBundle? = null
    override suspend fun putDeviceBundle(deviceId: Int, bundle: CryptoEngine.PublicBundle) = no<Unit>()
    override suspend fun deleteDeviceBundle(deviceId: Int) = no<Unit>()
    override suspend fun sendCopy(toUid: String, box: String, accessKey: ByteArray, envelope: ByteArray, retractHash: ByteArray) = no<String>()
    override suspend fun retractCopy(toUid: String, box: String, mid: String, retractSecret: ByteArray) = no<Unit>()
    override suspend fun clearBox(deviceId: Int) = Unit
    override suspend fun createLink(ephemeral: ByteArray) = no<Unit>()
    override suspend fun getLink(): Result<LinkDoc?> = no()
    override fun watchLink(): Flow<LinkDoc?> = flowOf(null)
    override suspend fun respondLink(response: ByteArray) = no<Unit>()
    override suspend fun answerLink(answer: ByteArray) = no<Unit>()
    override suspend fun deleteLink() = Unit
}
