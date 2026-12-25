package com.spiritua.tessera.transport.firebase

import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.Blob
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import com.spiritua.tessera.R
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.messaging.SignauxFrappe
import com.spiritua.tessera.transport.Schema
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import java.util.Date

/**
 * Signaux « en train d'écrire » : frappe/{f} réécrit sur place, payé par fcap/{moi}, compteur distinct de rate/{moi}.
 * Règles pas encore publiées, hors ligne ou plafond atteint : échec silencieux, sans effet sur les messages.
 */
class FirebaseFrappe : SignauxFrappe {
    private val db get() = FirebaseFirestore.getInstance()

    /** Lecture de mon compteur : permise dès que les règles de ces signaux sont publiées, refusée avant. */
    override suspend fun disponible(): Result<Unit> = try {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: throw IllegalStateException("non connecté")
        withTimeout(DELAI_MS) { compteur(db, uid).get(Source.SERVER).await() }
        Result.success(Unit)
    } catch (e: Exception) {
        if (e is CancellationException && e !is TimeoutCancellationException) throw e
        val refus = (e as? FirebaseFirestoreException)?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
        Result.failure(IllegalStateException(Tr.s(if (refus) R.string.reglage_frappe_indisponible else R.string.reglage_frappe_reseau), e))
    }

    override suspend fun poser(emplacement: String, signal: ByteArray): Result<Unit> = runCatching {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: throw IllegalStateException("non connecté")
        val cap = db.collection(Schema.FRAPPE_CAP).document(uid)
        val snap = cap.get(Source.SERVER).await()
        val now = System.currentTimeMillis()
        val ws = snap.getTimestamp("ws")?.takeIf { now < it.toDate().time + 10 * 60_000L }
        val ds = snap.getTimestamp("ds")?.takeIf { now < it.toDate().time + 24 * 3_600_000L }
        val n = if (ws == null) 1L else (snap.getLong("n") ?: 0L) + 1
        val dn = if (ds == null) 1L else (snap.getLong("dn") ?: 0L) + 1
        check(n <= Schema.FRAPPE_10_MIN && dn <= Schema.FRAPPE_JOUR) { "plafond" }
        val b = db.batch()
        b.set(cap, mapOf("ws" to (ws ?: FieldValue.serverTimestamp()), "n" to n, "ds" to (ds ?: FieldValue.serverTimestamp()), "dn" to dn, "m" to "f:$emplacement"))
        b.set(
            db.collection(Schema.FRAPPE).document(emplacement),
            mapOf("c" to Blob.fromBytes(signal), "exp" to Timestamp(Date(now + 5 * 60_000L))),
        )
        b.commit().await()
        Unit
    }

    override fun suivre(emplacement: String): Flow<ByteArray> = callbackFlow {
        val r = db.collection(Schema.FRAPPE).document(emplacement).addSnapshotListener { s, e ->
            if (e == null && s != null) s.getBlob("c")?.let { trySend(it.toBytes()) }
        }
        awaitClose { r.remove() }
    }

    companion object {
        private const val DELAI_MS = 10_000L

        /** Suppression du compte : le compteur, si les règles l'acceptent (échu) ; sinon le nettoyage quotidien. */
        internal fun compteur(db: FirebaseFirestore, uid: String): DocumentReference = db.collection(Schema.FRAPPE_CAP).document(uid)
    }
}
