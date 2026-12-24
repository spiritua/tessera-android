package com.spiritua.tessera.transport.firebase

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.Blob
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import com.spiritua.tessera.sauvegarde.SauvegardeDistante
import com.spiritua.tessera.sauvegarde.SauvegardeTransport
import com.spiritua.tessera.transport.Schema
import kotlinx.coroutines.tasks.await

/**
 * Sauvegarde chiffrée sur le serveur : sauvegardes/{uid} = { env, v, at }. Règles : titulaire seul, tailles
 * fixes, version + 1 à chaque écriture, une unité de quota, suppression réelle avec le profil seulement.
 */
class FirebaseSauvegarde(private val base: FirebaseTransport) : SauvegardeTransport {
    private fun uid(): String = FirebaseAuth.getInstance().currentUser?.uid ?: throw IllegalStateException("non connecté")

    override suspend fun lire(): SauvegardeDistante? {
        // Toujours le serveur : une copie locale ferait croire à une ancienne version.
        val s = ref(FirebaseFirestore.getInstance(), uid()).get(Source.SERVER).await()
        if (!s.exists()) return null
        val env = s.getBlob("env")?.toBytes()
        return SauvegardeDistante(s.getLong("v") ?: 0L, env?.takeIf { it.isNotEmpty() }, s.getTimestamp("at")?.toDate()?.time ?: 0L)
    }

    override suspend fun ecrire(version: Long, enveloppe: ByteArray) {
        require(enveloppe.isNotEmpty())
        deposer(version, enveloppe)
    }

    override suspend fun effacer(version: Long) = deposer(version, ByteArray(0))

    private suspend fun deposer(version: Long, enveloppe: ByteArray) {
        val uid = uid()
        base.withQuota(Schema.Quota.sauvegarde(uid)) { b ->
            b.set(
                ref(FirebaseFirestore.getInstance(), uid),
                mapOf("env" to Blob.fromBytes(enveloppe), "v" to version, "at" to FieldValue.serverTimestamp()),
            )
        }
    }

    companion object {
        private fun ref(db: FirebaseFirestore, uid: String): DocumentReference = db.collection(Schema.SAUVEGARDES).document(uid)

        /**
         * Suppression du compte : référence à effacer dans le lot du profil, ou null si rien n'existe (ou si les
         * règles publiées ne connaissent pas encore la collection). Une panne réseau interrompt la suppression :
         * la sauvegarde ne doit pas être oubliée en silence.
         */
        internal suspend fun aSupprimer(db: FirebaseFirestore, uid: String): DocumentReference? = try {
            ref(db, uid).takeIf { it.get(Source.SERVER).await().exists() }
        } catch (e: FirebaseFirestoreException) {
            if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) null else throw e
        }
    }
}
