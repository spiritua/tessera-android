package com.spiritua.tessera.transport.firebase

import com.spiritua.tessera.R
import com.spiritua.tessera.i18n.Tr
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.Blob
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.WriteBatch
import com.spiritua.tessera.circles.CircleBackend
import com.spiritua.tessera.circles.LectureMessages
import com.spiritua.tessera.circles.ServerCircle
import com.spiritua.tessera.circles.ServerCircleMsg
import com.spiritua.tessera.circles.ServerGrant
import com.spiritua.tessera.circles.ServerVault
import com.spiritua.tessera.transport.Ids
import com.spiritua.tessera.transport.Schema
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.tasks.await
import java.util.Date

/**
 * Cercles, coffres et partages sur Firestore (section « cercles » de firebase/firestore.rules).
 * Le serveur ne reçoit que la composition (uid), des exemplaires scellés de taille fixe et des horodatages.
 */
class FirebaseCircleBackend(private val base: FirebaseTransport) : CircleBackend {
    private val auth: FirebaseAuth get() = FirebaseAuth.getInstance()
    private val db: FirebaseFirestore get() = FirebaseFirestore.getInstance()

    override fun me(): String = auth.currentUser?.uid ?: throw IllegalStateException(Tr.s(R.string.non_connecte))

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
     * Un seul modèle de compteur pour toute l'appli : celui de [FirebaseTransport] (unités 60 / 10 min
     * et 600 / 24 h, étiquette exacte dans le même lot, volume des pièces jointes cs/cn toujours recopié,
     * attente lisible quand le quota est atteint). Réécrire le compteur ici sans cs/cn serait refusé
     * par les règles dès la première pièce jointe envoyée.
     */
    private suspend fun withQuota(label: String, writes: (WriteBatch) -> Unit) = base.withQuota(label, 0, writes)

    private fun exp24(): Timestamp = Timestamp(Date(System.currentTimeMillis() + 23L * 3_600_000 + 50 * 60_000))

    /** Borne basse des listes de messages (règle msgs : at > maintenant - 24 h ; marge d'horloge 15 min). */
    private fun listCutoff(): Timestamp = Timestamp(Date(System.currentTimeMillis() - Schema.LIST_WINDOW_MS))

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
        circleRef(cid).get(Source.SERVER).await().toCircle() ?: throw IllegalStateException(Tr.s(R.string.cercle_introuvable))

    override suspend fun acceptInvite(cid: String): Result<Unit> = runCatching {
        val c = current(cid)
        require(me() in c.invited) { Tr.s(R.string.invitation_introuvable_ou_retiree) }
        withQuota(Schema.Quota.circle(cid)) { b -> b.update(circleRef(cid), mapOf("m" to c.members + me(), "inv" to c.invited - me())) }
    }

    override suspend fun declineInvite(cid: String): Result<Unit> = runCatching {
        val c = current(cid)
        if (me() in c.invited) withQuota(Schema.Quota.circle(cid)) { b -> b.update(circleRef(cid), "inv", c.invited - me()) }
    }

    override suspend fun leave(cid: String, newOwner: String?): Result<Unit> = runCatching {
        val c = current(cid)
        val rest = c.members - me()
        if (c.owner == me()) {
            val next = newOwner?.takeIf { it in rest } ?: rest.firstOrNull() ?: throw IllegalStateException(Tr.s(R.string.dernier_membre_dissous_cercle))
            withQuota(Schema.Quota.circle(cid)) { b -> b.update(circleRef(cid), mapOf("m" to rest, "o" to next)) }
        } else {
            withQuota(Schema.Quota.circle(cid)) { b -> b.update(circleRef(cid), "m", rest) }
        }
        Unit
    }

    override suspend fun invite(cid: String, invited: List<String>): Result<Unit> = runCatching {
        val c = current(cid)
        val next = (c.invited + invited.filter { it !in c.members }).distinct()
        withQuota(Schema.Quota.circle(cid)) { b -> b.update(circleRef(cid), "inv", next) }
    }

    override suspend fun exclude(cid: String, uid: String): Result<Unit> = runCatching {
        val c = current(cid)
        withQuota(Schema.Quota.circle(cid)) { b -> b.update(circleRef(cid), "m", c.members - uid) }
    }

    override suspend fun dissolve(cid: String): Result<Unit> = runCatching {
        // Messages d'abord (leur règle lit le Cercle), puis le Cercle.
        while (true) {
            // Liste bornée à 24 h (règle) ; les messages plus anciens sont purgés par TTL (msgs.exp).
            val page = msgs(cid).whereGreaterThan("at", listCutoff()).limit(200).get(Source.SERVER).await()
            if (page.isEmpty) break
            val b = db.batch()
            page.documents.forEach { b.delete(it.reference) }
            b.commit().await()
            if (page.size() < 200) break
        }
        // Pierre tombale : un ancien membre ne pourra pas recréer ce Cercle pour lire ce qui y reste.
        val b = db.batch()
        b.delete(circleRef(cid))
        b.set(db.collection("ctomb").document(cid), mapOf("at" to FieldValue.serverTimestamp()))
        try {
            b.commit().await()
        } catch (e: com.google.firebase.firestore.FirebaseFirestoreException) {
            // Règles du serveur plus anciennes que l'appli : dissolution simple.
            if (e.code != com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED) throw e
            circleRef(cid).delete().await()
        }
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

    override fun messages(cid: String, depuis: Long): Flow<List<ServerCircleMsg>> =
        LectureMessages({ d, apres -> ecouterPage(cid, d, apres) }).suivre(depuis, Schema.LIST_WINDOW_MS)

    private fun ecouterPage(cid: String, depuis: Long, apres: LectureMessages.Repere?): Flow<LectureMessages.Page> = callbackFlow {
        var q = msgs(cid).whereGreaterThan("at", Timestamp(Date(depuis))).orderBy("at").orderBy(FieldPath.documentId())
        if (apres != null) q = q.startAfter(Timestamp(apres.secondes, apres.nanos), apres.id)
        val reg = q.limit(LectureMessages.LIMITE.toLong()).addSnapshotListener(MetadataChanges.INCLUDE) { snap, error ->
            if (error != null) {
                close(error)
                return@addSnapshotListener
            }
            // La copie locale peut avoir des trous : seule une réponse du serveur fait avancer la lecture.
            if (snap == null || snap.metadata.isFromCache) return@addSnapshotListener
            val now = System.currentTimeMillis()
            val poses = snap.documents.filter { !it.metadata.hasPendingWrites() }
            val list = poses.mapNotNull { d ->
                val env = d.getBlob("env")?.toBytes() ?: return@mapNotNull null
                val at = d.getTimestamp("at")?.toDate()?.time ?: return@mapNotNull null
                if (now - at >= 24L * 3_600_000) return@mapNotNull null
                ServerCircleMsg(d.id, env, d.strings("r"), (d.getLong("s") ?: 0L).toInt(), at)
            }
            val fin = poses.lastOrNull()?.let { d -> d.getTimestamp("at")?.let { LectureMessages.Repere(it.seconds, it.nanoseconds, d.id) } }
            trySend(LectureMessages.Page(list, fin, pleine = snap.size() >= LectureMessages.LIMITE))
        }
        awaitClose { reg.remove() }
        // Chaque état contient le précédent : si la lecture prend du retard, seul le dernier compte.
    }.conflate()

    /**
     * Les règles refusent désormais toute liste de messages de plus de 24 h (audit X19) : la purge
     * physique des messages expirés est faite par la politique TTL du groupe « msgs » (champ exp).
     */
    @Suppress("UNUSED_PARAMETER")
    override suspend fun purgeMessages(cid: String): Int = 0

    // ------------------------------------------------------------------ Coffres

    override suspend fun createVault(vid: String, members: List<String>, k: Int, env: ByteArray): Result<Unit> = runCatching {
        require(env.size in Schema.ENVELOPE_SIZES)
        withQuota(Schema.Quota.vault(vid)) { b ->
            b.set(vaultRef(vid), mapOf("o" to me(), "m" to members, "k" to k.toLong(), "env" to Blob.fromBytes(env), "v" to 1L, "at" to FieldValue.serverTimestamp()))
        }
    }

    override suspend fun fetchVault(vid: String): ServerVault? = runCatching {
        val d = vaultRef(vid).get(Source.SERVER).await()
        if (!d.exists()) return@runCatching null
        ServerVault(d.id, d.strings("m"), (d.getLong("k") ?: 0L).toInt(), d.getBlob("env")?.toBytes() ?: ByteArray(0), (d.getLong("v") ?: 0L).toInt(), d.getString("o").orEmpty())
    }.getOrNull()

    override suspend fun deleteVault(vid: String): Result<Unit> = runCatching {
        // Créateur seul ; pierre tombale vtomb/{vid} dans le même lot : le vid ne pourra pas être recréé (audit X11).
        val b = db.batch()
        b.delete(vaultRef(vid))
        b.set(db.collection(VTOMB).document(vid), mapOf("at" to FieldValue.serverTimestamp()))
        b.commit().await()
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
        // exp = celui de l'ouverture (règle parts : TTL « parts », audit AUD-07).
        val exp = openRef(vid, oid).get(Source.SERVER).await().getTimestamp("exp") ?: throw IllegalStateException(Tr.s(R.string.cercle_introuvable))
        openRef(vid, oid).collection(PARTS).document(me())
            .set(mapOf("env" to Blob.fromBytes(env), "at" to FieldValue.serverTimestamp(), "exp" to exp)).await()
    }

    override fun parts(vid: String, oid: String): Flow<List<Pair<String, ByteArray>>> = callbackFlow {
        // Règle : seules les parts déposées depuis la création de CETTE ouverture (at ≥ ouverture.at, audit X12).
        val openedAt = runCatching { openRef(vid, oid).get(Source.SERVER).await().getTimestamp("at") }.getOrNull()
        if (openedAt == null) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }
        val reg = openRef(vid, oid).collection(PARTS).whereGreaterThanOrEqualTo("at", openedAt).limit(12)
            .addSnapshotListener { snap, error ->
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
            // mh = SHA-256(mid) : l'auteur, qui lit l'autorisation, n'apprend pas mid (audit X07).
            b.update(db.collection(Schema.GRANTS).document(grantId), mapOf("u" to true, "mh" to Blob.fromBytes(Schema.grantMessageHash(mid))))
        }
        mid
    }

    override suspend fun fetchGrant(grantId: String): ServerGrant? = runCatching {
        val d = db.collection(Schema.GRANTS).document(grantId).get(Source.SERVER).await()
        if (!d.exists()) return@runCatching null
        ServerGrant(
            d.getString("a") ?: "", d.getString("b") ?: "", d.getString("c") ?: "",
            d.getBlob("fp")?.toBytes() ?: ByteArray(0), d.getBoolean("u") == true, d.getBlob("mh")?.toBytes(),
        )
    }.getOrNull()

    companion object {
        const val CIRCLES = "circles"
        const val MSGS = "msgs"
        const val OPENS = "opens"
        const val PARTS = "parts"
        const val VTOMB = "vtomb"
    }
}
