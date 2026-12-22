package com.spiritua.tessera.transport.firebase

import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.Blob
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.WriteBatch
import com.spiritua.tessera.circles.CircleBackend
import com.spiritua.tessera.circles.ServerCircle
import com.spiritua.tessera.circles.ServerCircleMsg
import com.spiritua.tessera.circles.ServerGrant
import com.spiritua.tessera.circles.ServerVault
import com.spiritua.tessera.transport.Ids
import com.spiritua.tessera.transport.Schema
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import java.util.Date

/**
 * Cercles, coffres et partages sur Firestore (section « cercles » de firebase/firestore.rules).
 * Le serveur ne reçoit que la composition (uid), des exemplaires scellés de taille fixe et des horodatages.
 */
class FirebaseCircleBackend : CircleBackend {
    private val auth: FirebaseAuth get() = FirebaseAuth.getInstance()
    private val db: FirebaseFirestore get() = FirebaseFirestore.getInstance()

    override fun me(): String = auth.currentUser?.uid ?: throw IllegalStateException("Non connecté")

    private fun circleRef(cid: String) = db.collection(CIRCLES).document(cid)
    private fun msgs(cid: String) = circleRef(cid).collection(MSGS)
    private fun vaultRef(vid: String) = db.collection(Schema.VAULTS).document(vid)
    private fun openRef(vid: String, oid: String) = vaultRef(vid).collection(OPENS).document(oid)

    @Suppress("UNCHECKED_CAST")
    private fun DocumentSnapshot.strings(field: String): List<String> = (get(field) as? List<*>)?.filterIsInstance<String>() ?: emptyList()

    private fun DocumentSnapshot.toCircle(): ServerCircle? =
        if (!exists()) null else ServerCircle(id, getString("o") ?: "", strings("m"), strings("inv"))

    // ------------------------------------------------------------------ Quota (rate/{moi})

    /**
     * Même mécanique que FirebaseTransport : le compteur rate/{moi} est réécrit en entier avec
     * l'étiquette exacte de l'objet payé, dans le MÊME lot que cet objet ; une nouvelle tentative
     * après relecture si le lot est refusé (course entre deux envois).
     */
    private suspend fun withQuota(label: String, writes: (WriteBatch) -> Unit) {
        try {
            commitWithQuota(label, writes)
        } catch (e: Exception) {
            commitWithQuota(label, writes)
        }
    }

    private suspend fun commitWithQuota(label: String, writes: (WriteBatch) -> Unit) {
        val rateRef: DocumentReference = db.collection(Schema.RATE).document(me())
        val snap = rateRef.get(Source.SERVER).await()
        val nowMs = System.currentTimeMillis()
        val batch = db.batch()
        if (!snap.exists()) {
            batch.set(rateRef, mapOf("ws" to FieldValue.serverTimestamp(), "n" to 1L, "ds" to FieldValue.serverTimestamp(), "dn" to 1L, "m" to label))
        } else {
            val ws = snap.getTimestamp("ws")
            val ds = snap.getTimestamp("ds")
            val n = snap.getLong("n") ?: 0L
            val dn = snap.getLong("dn") ?: 0L
            val resetW = ws == null || nowMs >= ws.toDate().time + 10 * 60_000L
            val resetD = ds == null || nowMs >= ds.toDate().time + 24 * 3_600_000L
            if (!resetD && dn >= 600) throw IllegalStateException("Quota du jour atteint (600 envois par 24 h)")
            if (!resetW && n >= 60) throw IllegalStateException("Quota atteint : réessaie dans quelques minutes")
            batch.set(
                rateRef,
                mapOf(
                    "ws" to (if (resetW) FieldValue.serverTimestamp() else (ws ?: FieldValue.serverTimestamp())),
                    "n" to (if (resetW) 1L else n + 1),
                    "ds" to (if (resetD) FieldValue.serverTimestamp() else (ds ?: FieldValue.serverTimestamp())),
                    "dn" to (if (resetD) 1L else dn + 1),
                    "m" to label,
                ),
            )
        }
        writes(batch)
        batch.commit().await()
    }

    private fun exp24(): Timestamp = Timestamp(Date(System.currentTimeMillis() + 23L * 3_600_000 + 50 * 60_000))

    // ------------------------------------------------------------------ Cercles

    override suspend fun createCircle(cid: String, invited: List<String>): Result<Unit> = runCatching {
        withQuota("o:$cid") { b ->
            b.set(circleRef(cid), mapOf("o" to me(), "m" to listOf(me()), "inv" to invited, "at" to FieldValue.serverTimestamp()))
        }
    }

    override suspend fun fetchCircle(cid: String): Result<ServerCircle?> = runCatching {
        try {
            circleRef(cid).get(Source.SERVER).await().toCircle()
        } catch (e: com.google.firebase.firestore.FirebaseFirestoreException) {
            if (e.code == com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED) null else throw e
        }
    }

    override fun watchCircle(cid: String): Flow<ServerCircle?> = callbackFlow {
        val reg = circleRef(cid).addSnapshotListener { snap, error ->
            if (error != null) {
                // Refus = exclu, parti ou Cercle dissous.
                if (error.code == com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED) trySend(null)
                return@addSnapshotListener
            }
            trySend(snap?.toCircle())
        }
        awaitClose { reg.remove() }
    }

    private suspend fun current(cid: String): ServerCircle =
        circleRef(cid).get(Source.SERVER).await().toCircle() ?: throw IllegalStateException("Cercle introuvable")

    override suspend fun acceptInvite(cid: String): Result<Unit> = runCatching {
        val c = current(cid)
        require(me() in c.invited) { "Invitation introuvable ou retirée" }
        circleRef(cid).update(mapOf("m" to c.members + me(), "inv" to c.invited - me())).await()
        Unit
    }

    override suspend fun declineInvite(cid: String): Result<Unit> = runCatching {
        val c = current(cid)
        if (me() in c.invited) circleRef(cid).update("inv", c.invited - me()).await()
        Unit
    }

    override suspend fun leave(cid: String, newOwner: String?): Result<Unit> = runCatching {
        val c = current(cid)
        val rest = c.members - me()
        if (c.owner == me()) {
            val next = newOwner?.takeIf { it in rest } ?: rest.firstOrNull() ?: throw IllegalStateException("Dernier membre : dissous le Cercle")
            circleRef(cid).update(mapOf("m" to rest, "o" to next)).await()
        } else {
            circleRef(cid).update("m", rest).await()
        }
        Unit
    }

    override suspend fun invite(cid: String, invited: List<String>): Result<Unit> = runCatching {
        val c = current(cid)
        val next = (c.invited + invited.filter { it !in c.members }).distinct()
        circleRef(cid).update("inv", next).await()
        Unit
    }

    override suspend fun exclude(cid: String, uid: String): Result<Unit> = runCatching {
        val c = current(cid)
        circleRef(cid).update("m", c.members - uid).await()
        Unit
    }

    override suspend fun dissolve(cid: String): Result<Unit> = runCatching {
        // Messages d'abord (leur règle lit le Cercle), puis le Cercle.
        while (true) {
            val page = msgs(cid).limit(200).get(Source.SERVER).await()
            if (page.isEmpty) break
            val b = db.batch()
            page.documents.forEach { b.delete(it.reference) }
            b.commit().await()
            if (page.size() < 200) break
        }
        circleRef(cid).delete().await()
        Unit
    }

    // ------------------------------------------------------------------ Messages de Cercle

    override suspend fun postMessage(cid: String, mid: String, env: ByteArray, order: List<String>, slot: Int): Result<Unit> = runCatching {
        require(Ids.isValid(mid))
        withQuota("z:$cid/$mid") { b ->
            b.set(
                msgs(cid).document(mid),
                mapOf(
                    "env" to Blob.fromBytes(env), "r" to order, "s" to slot.toLong(),
                    "at" to FieldValue.serverTimestamp(), "exp" to exp24(),
                ),
            )
        }
    }

    override fun messages(cid: String): Flow<List<ServerCircleMsg>> = callbackFlow {
        val reg = msgs(cid).limit(200).addSnapshotListener { snap, error ->
            if (error != null || snap == null) return@addSnapshotListener
            val now = System.currentTimeMillis()
            val list = snap.documents.mapNotNull { d ->
                if (d.metadata.hasPendingWrites()) return@mapNotNull null
                val env = d.getBlob("env")?.toBytes() ?: return@mapNotNull null
                val at = d.getTimestamp("at")?.toDate()?.time ?: return@mapNotNull null
                if (now - at >= 24L * 3_600_000) return@mapNotNull null
                ServerCircleMsg(d.id, env, d.strings("r"), (d.getLong("s") ?: 0L).toInt(), at)
            }
            trySend(list)
        }
        awaitClose { reg.remove() }
    }

    override suspend fun purgeMessages(cid: String): Int = runCatching {
        val cutoff = Timestamp(Date(System.currentTimeMillis() - 24L * 3_600_000 - 10 * 60_000L))
        val page = msgs(cid).whereLessThan("at", cutoff).limit(200).get(Source.SERVER).await()
        if (page.isEmpty) return@runCatching 0
        val b = db.batch()
        page.documents.forEach { b.delete(it.reference) }
        b.commit().await()
        page.size()
    }.getOrDefault(0)

    // ------------------------------------------------------------------ Coffres

    override suspend fun createVault(vid: String, members: List<String>, k: Int, env: ByteArray): Result<Unit> = runCatching {
        require(env.size in Schema.ENVELOPE_SIZES)
        withQuota(Schema.Quota.vault(vid)) { b ->
            b.set(vaultRef(vid), mapOf("m" to members, "k" to k.toLong(), "env" to Blob.fromBytes(env), "v" to 1L, "at" to FieldValue.serverTimestamp()))
        }
    }

    override suspend fun fetchVault(vid: String): ServerVault? = runCatching {
        val d = vaultRef(vid).get(Source.SERVER).await()
        if (!d.exists()) return@runCatching null
        ServerVault(d.id, d.strings("m"), (d.getLong("k") ?: 0L).toInt(), d.getBlob("env")?.toBytes() ?: ByteArray(0), (d.getLong("v") ?: 0L).toInt())
    }.getOrNull()

    override suspend fun deleteVault(vid: String): Result<Unit> = runCatching {
        vaultRef(vid).delete().await()
        Unit
    }

    override suspend fun requestOpening(vid: String, oid: String): Result<Long> = runCatching {
        require(Ids.isValid(oid))
        // Délai de 10 min (règle : entre 9 et 10 min après l'heure serveur).
        val exp = System.currentTimeMillis() + 9L * 60_000 + 30_000
        withQuota("w:$vid/$oid") { b ->
            b.set(openRef(vid, oid), mapOf("by" to me(), "at" to FieldValue.serverTimestamp(), "exp" to Timestamp(Date(exp))))
        }
        exp
    }

    override suspend fun openingBy(vid: String, oid: String): Pair<String, Long>? = runCatching {
        val d = openRef(vid, oid).get(Source.SERVER).await()
        if (!d.exists()) return@runCatching null
        val by = d.getString("by") ?: return@runCatching null
        val exp = d.getTimestamp("exp")?.toDate()?.time ?: return@runCatching null
        by to exp
    }.getOrNull()

    override suspend fun postPart(vid: String, oid: String, env: ByteArray): Result<Unit> = runCatching {
        require(env.size in Schema.ENVELOPE_SIZES)
        openRef(vid, oid).collection(PARTS).document(me())
            .set(mapOf("env" to Blob.fromBytes(env), "at" to FieldValue.serverTimestamp())).await()
        Unit
    }

    override fun parts(vid: String, oid: String): Flow<List<Pair<String, ByteArray>>> = callbackFlow {
        val reg = openRef(vid, oid).collection(PARTS).limit(12).addSnapshotListener { snap, error ->
            if (error != null || snap == null) return@addSnapshotListener
            trySend(snap.documents.mapNotNull { d -> d.getBlob("env")?.toBytes()?.let { d.id to it } })
        }
        awaitClose { reg.remove() }
    }

    override suspend fun closeOpening(vid: String, oid: String, partUids: List<String>) {
        runCatching {
            val b = db.batch()
            partUids.forEach { b.delete(openRef(vid, oid).collection(PARTS).document(it)) }
            b.delete(openRef(vid, oid))
            b.commit().await()
        }
    }

    // ------------------------------------------------------------------ Partage

    override suspend fun sendForwarded(
        toUid: String,
        accessKey: ByteArray,
        envelope: ByteArray,
        retractHash: ByteArray,
        grantId: String,
    ): Result<String> = runCatching {
        require(envelope.size in Schema.ENVELOPE_SIZES && accessKey.size == 32 && retractHash.size == 32)
        val mid = Ids.random()
        val item = db.collection(Schema.MAIL).document(toUid).collection(Schema.ITEMS).document(mid)
        withQuota(Schema.Quota.message(toUid, mid)) { b ->
            b.set(
                item,
                mapOf(
                    Schema.Item.ENV to Blob.fromBytes(envelope),
                    Schema.Item.ACCESS_KEY to Blob.fromBytes(accessKey),
                    Schema.Item.RETRACT_HASH to Blob.fromBytes(retractHash),
                    Schema.Item.AT to FieldValue.serverTimestamp(),
                    Schema.Item.EXP to exp24(),
                    Schema.Item.STATE to Schema.State.SEALED,
                    Schema.Item.GRANT to grantId,
                ),
            )
            b.update(db.collection(Schema.GRANTS).document(grantId), mapOf("u" to true, "mid" to mid))
        }
        mid
    }

    override suspend fun fetchGrant(grantId: String): ServerGrant? = runCatching {
        val d = db.collection(Schema.GRANTS).document(grantId).get(Source.SERVER).await()
        if (!d.exists()) return@runCatching null
        ServerGrant(
            d.getString("a") ?: "", d.getString("b") ?: "", d.getString("c") ?: "",
            d.getBlob("fp")?.toBytes() ?: ByteArray(0), d.getBoolean("u") == true, d.getString("mid"),
        )
    }.getOrNull()

    companion object {
        const val CIRCLES = "circles"
        const val MSGS = "msgs"
        const val OPENS = "opens"
        const val PARTS = "parts"
    }
}
