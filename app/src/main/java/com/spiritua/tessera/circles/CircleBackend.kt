package com.spiritua.tessera.circles

import kotlinx.coroutines.flow.Flow

/** Cercle tel que le serveur le connaît (composition seulement : aucun nom, aucun contenu). */
data class ServerCircle(val id: String, val owner: String, val members: List<String>, val invited: List<String>)

/** Message de Cercle : un exemplaire scellé de [slot] octets par destinataire de [order]. */
class ServerCircleMsg(val id: String, val env: ByteArray, val order: List<String>, val slot: Int, val at: Long)

class ServerVault(val id: String, val members: List<String>, val k: Int, val env: ByteArray, val version: Int, /** Créateur (champ o). */ val owner: String = "")

/** [mh] : SHA-256 de l'identifiant du message transféré (jamais l'identifiant lui-même, audit X07). */
class ServerGrant(val a: String, val b: String, val c: String, val fp: ByteArray, val used: Boolean, val mh: ByteArray?)

/** Opérations serveur des Cercles, coffres et partages (Firestore, alignées sur firebase/firestore.rules « cercles »). */
interface CircleBackend {
    fun me(): String

    // --- Cercles ---
    suspend fun createCircle(cid: String, invited: List<String>): Result<Unit>
    /** Composition actuelle (lecture serveur) ; null si le Cercle n'existe plus ou si je n'y ai plus accès. */
    suspend fun fetchCircle(cid: String): Result<ServerCircle?>
    fun watchCircle(cid: String): Flow<ServerCircle?>
    suspend fun acceptInvite(cid: String): Result<Unit>
    suspend fun declineInvite(cid: String): Result<Unit>
    suspend fun leave(cid: String, newOwner: String?): Result<Unit>
    suspend fun invite(cid: String, invited: List<String>): Result<Unit>
    suspend fun exclude(cid: String, uid: String): Result<Unit>
    suspend fun dissolve(cid: String): Result<Unit>

    // --- Messages de Cercle ---
    suspend fun postMessage(cid: String, mid: String, env: ByteArray, order: List<String>, slot: Int): Result<Unit>
    /**
     * Messages de moins de 24 h déposés après [depuis] (heure du serveur, ms ; 0 : tous), des plus anciens aux plus récents,
     * puis en direct. Chaque liste suit la précédente sans trou ; des messages déjà donnés peuvent revenir.
     */
    fun messages(cid: String, depuis: Long): Flow<List<ServerCircleMsg>>
    /** Supprime les messages expirés (plus de 24 h + marge) ; renvoie leur nombre. */
    suspend fun purgeMessages(cid: String): Int

    // --- Coffres ---
    suspend fun createVault(vid: String, members: List<String>, k: Int, env: ByteArray): Result<Unit>
    suspend fun fetchVault(vid: String): ServerVault?
    suspend fun deleteVault(vid: String): Result<Unit>
    suspend fun requestOpening(vid: String, oid: String): Result<Long>
    suspend fun openingBy(vid: String, oid: String): Pair<String, Long>?
    suspend fun postPart(vid: String, oid: String, env: ByteArray): Result<Unit>
    fun parts(vid: String, oid: String): Flow<List<Pair<String, ByteArray>>>
    suspend fun closeOpening(vid: String, oid: String, partUids: List<String>)

    // --- Partage avec consentement ---
    /** Dépose chez [toUid] un message transféré ET consomme l'autorisation [grantId], dans le même lot. */
    suspend fun sendForwarded(toUid: String, accessKey: ByteArray, envelope: ByteArray, retractHash: ByteArray, grantId: String): Result<String>
    suspend fun fetchGrant(grantId: String): ServerGrant?
}
