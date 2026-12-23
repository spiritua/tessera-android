package com.spiritua.tessera.transport.firebase

import com.spiritua.tessera.R
import com.spiritua.tessera.i18n.Tr
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.Blob
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import com.spiritua.tessera.crypto.CryptoEngine
import com.spiritua.tessera.devices.DeviceList
import com.spiritua.tessera.devices.DeviceTransport
import com.spiritua.tessera.devices.LinkDoc
import com.spiritua.tessera.devices.RemoteList
import com.spiritua.tessera.transport.Ids
import com.spiritua.tessera.transport.Schema
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import java.util.Date

/**
 * Appareils liés sur Firestore (section « appareils » de firebase/firestore.rules) :
 *  devs/{uid} (liste signée), keys/{uid}/dev/{d} (paquet de clés par appareil),
 *  dmail/{uid}/d{d}/{mid} (boîte par appareil, mêmes champs que mail/{uid}/items),
 *  links/{uid} (liaison par QR, 10 min).
 */
class FirebaseDeviceTransport(private val base: FirebaseTransport) : DeviceTransport {
    override val available = true

    private val auth: FirebaseAuth get() = FirebaseAuth.getInstance()
    private val db: FirebaseFirestore get() = FirebaseFirestore.getInstance()
    private fun me(): String = auth.currentUser?.uid ?: throw IllegalStateException(Tr.s(R.string.non_connecte))

    private fun DocumentSnapshot.bytes(field: String): ByteArray =
        getBlob(field)?.toBytes() ?: throw IllegalStateException("champ $field manquant")

    // ------------------------------------------------------------------ Liste signée

    private fun remoteList(snap: DocumentSnapshot): RemoteList? {
        if (!snap.exists()) return null
        val l = snap.getBlob("l")?.toBytes() ?: return null
        val sig = snap.getBlob("sig")?.toBytes() ?: return null
        val v = snap.getLong("v") ?: return null
        return RemoteList(l, sig, v)
    }

    override suspend fun fetchList(uid: String): Result<RemoteList?> = runCatching {
        remoteList(db.collection(DEVS).document(uid).get(Source.SERVER).await())
    }

    override fun watchList(uid: String): Flow<RemoteList?> = callbackFlow {
        val reg = db.collection(DEVS).document(uid).addSnapshotListener { snap, error ->
            if (error != null || snap == null || snap.metadata.isFromCache) return@addSnapshotListener
            trySend(remoteList(snap))
        }
        awaitClose { reg.remove() }
    }

    override suspend fun putList(list: ByteArray, signature: ByteArray, version: Long, create: Boolean): Result<Unit> = runCatching {
        val uid = me()
        // Liste + plancher de version devv/{uid} (même v, ne recule jamais : audit X13) + unité de quota.
        base.withQuota(Schema.Quota.deviceList(uid)) { b ->
            b.set(
                db.collection(DEVS).document(uid),
                mapOf(
                    "l" to Blob.fromBytes(list),
                    "sig" to Blob.fromBytes(signature),
                    "v" to version,
                    "at" to FieldValue.serverTimestamp(),
                ),
            )
            b.set(db.collection(DEVV).document(uid), mapOf("v" to version))
        }
        Unit
    }

    /** Plancher de version de MA liste (null s'il n'existe pas encore) : la prochaine version doit le dépasser. */
    override suspend fun versionFloor(): Long? = runCatching {
        db.collection(DEVV).document(me()).get(Source.SERVER).await().getLong("v")
    }.getOrNull()

    // ------------------------------------------------------------------ Paquets par appareil

    override suspend fun fetchDeviceBundle(uid: String, deviceId: Int): CryptoEngine.PublicBundle? = try {
        require(deviceId in DeviceList.LINKED_IDS)
        val s = db.collection(Schema.KEYS).document(uid).collection(DEV).document(deviceId.toString()).get(Source.SERVER).await()
        if (!s.exists()) {
            null
        } else {
            CryptoEngine.PublicBundle(
                registrationId = s.getLong("reg")!!.toInt(),
                deviceId = deviceId,
                identityKey = s.bytes("ik"),
                signedPreKeyId = s.getLong("spkId")!!.toInt(),
                signedPreKey = s.bytes("spk"),
                signedPreKeySignature = s.bytes("spkSig"),
                kyberPreKeyId = s.getLong("pqId")!!.toInt(),
                kyberPreKey = s.bytes("pq"),
                kyberPreKeySignature = s.bytes("pqSig"),
            ).takeIf { it.isAcceptable() }
        }
    } catch (e: Exception) {
        null
    }

    override suspend fun putDeviceBundle(deviceId: Int, bundle: CryptoEngine.PublicBundle): Result<Unit> = runCatching {
        require(deviceId in DeviceList.LINKED_IDS && bundle.isAcceptable())
        val ref = db.collection(Schema.KEYS).document(me()).collection(DEV).document(deviceId.toString())
        base.withQuota(Schema.Quota.deviceKeys(me(), deviceId)) { b -> b.set(ref,
            mapOf(
                "ik" to Blob.fromBytes(bundle.identityKey),
                "spk" to Blob.fromBytes(bundle.signedPreKey),
                "spkId" to bundle.signedPreKeyId.toLong(),
                "spkSig" to Blob.fromBytes(bundle.signedPreKeySignature),
                "pq" to Blob.fromBytes(bundle.kyberPreKey),
                "pqId" to bundle.kyberPreKeyId.toLong(),
                "pqSig" to Blob.fromBytes(bundle.kyberPreKeySignature),
                "reg" to bundle.registrationId.toLong(),
            ),
        ) }
        Unit
    }

    override suspend fun deleteDeviceBundle(deviceId: Int): Result<Unit> = runCatching {
        db.collection(Schema.KEYS).document(me()).collection(DEV).document(deviceId.toString()).delete().await()
        Unit
    }

    // ------------------------------------------------------------------ Boîtes par appareil

    private fun boxRef(uid: String, box: String) = db.collection(DMAIL).document(uid).collection(box)

    override suspend fun sendCopy(toUid: String, box: String, accessKey: ByteArray, envelope: ByteArray, retractHash: ByteArray): Result<String> =
        runCatching {
            require(Regex("^d[2-5]$").matches(box))
            require(envelope.size in Schema.ENVELOPE_SIZES && accessKey.size == 32 && retractHash.size == 32)
            val mid = Ids.random()
            val ref = boxRef(toUid, box).document(mid)
            base.withQuota("d:$toUid/$box/$mid") { b ->
                b.set(
                    ref,
                    mapOf(
                        Schema.Item.ENV to Blob.fromBytes(envelope),
                        Schema.Item.ACCESS_KEY to Blob.fromBytes(accessKey),
                        Schema.Item.RETRACT_HASH to Blob.fromBytes(retractHash),
                        Schema.Item.AT to FieldValue.serverTimestamp(),
                        Schema.Item.EXP to Timestamp(Date(System.currentTimeMillis() + 23L * 3_600_000 + 50 * 60_000)),
                        Schema.Item.STATE to Schema.State.SEALED,
                    ),
                )
            }
            mid
        }

    override suspend fun retractCopy(toUid: String, box: String, mid: String, retractSecret: ByteArray): Result<Unit> = runCatching {
        boxRef(toUid, box).document(mid).update(
            mapOf(
                Schema.Item.STATE to Schema.State.RETRACT_REQUESTED,
                Schema.Item.RETRACT_SECRET to Blob.fromBytes(retractSecret),
                Schema.Item.ENV to Blob.fromBytes(ByteArray(0)),
            ),
        ).await()
        Unit
    }

    override suspend fun clearBox(deviceId: Int) {
        runCatching {
            val col = boxRef(me(), "d$deviceId")
            repeat(5) {
                val docs = col.limit(200).get().await().documents
                if (docs.isEmpty()) return
                val batch = db.batch()
                docs.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }
        }
    }

    // ------------------------------------------------------------------ Liaison par QR

    private fun link() = db.collection(LINKS).document(me())

    private fun linkOf(snap: DocumentSnapshot): LinkDoc? {
        if (!snap.exists()) return null
        val e = snap.getBlob("e")?.toBytes() ?: return null
        return LinkDoc(e, snap.getBlob("r")?.toBytes(), snap.getBlob("a")?.toBytes(), snap.getTimestamp("at")?.toDate()?.time ?: 0L)
    }

    override suspend fun createLink(ephemeral: ByteArray): Result<Unit> = runCatching {
        require(ephemeral.size == 33)
        runCatching { link().delete().await() }
        // exp : purge automatique (TTL « links »), 9 à 10 min après l'heure serveur ; une unité par liaison.
        val exp = Timestamp(Date(System.currentTimeMillis() + 9L * 60_000 + 30_000))
        base.withQuota(Schema.Quota.link(me())) { b ->
            b.set(link(), mapOf("e" to Blob.fromBytes(ephemeral), "at" to FieldValue.serverTimestamp(), "exp" to exp))
        }
        Unit
    }

    override suspend fun getLink(): Result<LinkDoc?> = runCatching { linkOf(link().get(Source.SERVER).await()) }

    override fun watchLink(): Flow<LinkDoc?> = callbackFlow {
        val reg = link().addSnapshotListener { snap, error ->
            if (error != null) {
                trySend(null) // expirée (lecture refusée après 10 min) ou supprimée
                return@addSnapshotListener
            }
            if (snap == null || snap.metadata.isFromCache) return@addSnapshotListener
            trySend(linkOf(snap))
        }
        awaitClose { reg.remove() }
    }

    override suspend fun respondLink(response: ByteArray): Result<Unit> = runCatching {
        link().update("r", Blob.fromBytes(response)).await()
        Unit
    }

    override suspend fun answerLink(answer: ByteArray): Result<Unit> = runCatching {
        link().update("a", Blob.fromBytes(answer)).await()
        Unit
    }

    override suspend fun deleteLink() {
        runCatching { link().delete().await() }
    }

    companion object {
        private const val DEVS = "devs"
        private const val DEVV = "devv"
        private const val DEV = "dev"
        private const val DMAIL = "dmail"
        private const val LINKS = "links"

        /**
         * Suppression de la liste d'appareils (compte supprimé) : les règles exigent que devv/{uid} retienne
         * sa version dans le même lot (audit X13), sinon la liste pourrait renaître en v1.
         */
        suspend fun deleteDeviceList(db: FirebaseFirestore, uid: String) {
            val list = db.collection(DEVS).document(uid).get(Source.SERVER).await()
            if (!list.exists()) return
            val v = list.getLong("v") ?: return
            val floor = db.collection(DEVV).document(uid)
            val known = floor.get(Source.SERVER).await().getLong("v")
            val b = db.batch()
            b.delete(list.reference)
            if (known == null) b.set(floor, mapOf("v" to v))
            b.commit().await()
        }
    }
}
