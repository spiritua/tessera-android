package com.spiritua.tessera.transport.firebase

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import kotlinx.coroutines.tasks.await

/**
 * Jetons de notification FCM sur le serveur : push/{uid}/tok/{d} (d = numéro d'appareil, 1 = principal).
 * Lus seulement par les fonctions reveil* (functions/src/reveil.js), qui envoient un réveil SANS contenu.
 * Règles : titulaire seul, 32 à 4096 caractères, heure serveur, une unité de quota par publication
 * (firebase/firestore.rules, section « fonctions » ; batterie firebase/tests/attaques-fonctions.test.js).
 */
class PushTokens(private val base: FirebaseTransport) {
    private val db: FirebaseFirestore get() = FirebaseFirestore.getInstance()
    private fun uid(): String = FirebaseAuth.getInstance().currentUser?.uid ?: throw IllegalStateException("non connecté")

    /** Publie (ou remplace) le jeton de l'appareil [device], contre une unité de quota. */
    suspend fun publish(device: Int, token: String) {
        require(device in 1..5) { "appareil $device" }
        require(token.length in 32..4096) { "jeton FCM inattendu" }
        val uid = uid()
        val ref = db.collection(COLLECTION).document(uid).collection(SUB).document(device.toString())
        base.withQuota("p:$uid/$device") { b ->
            b.set(ref, mapOf("t" to token, "at" to FieldValue.serverTimestamp()))
        }
    }

    /** Supprime le jeton de l'appareil [device] s'il existe (les règles refusent la suppression d'un absent). */
    suspend fun remove(device: Int) {
        val ref = db.collection(COLLECTION).document(uid()).collection(SUB).document(device.toString())
        if (ref.get(Source.SERVER).await().exists()) ref.delete().await()
    }

    /** Suppression du compte : tous les jetons du compte. */
    suspend fun removeAll() {
        val docs = db.collection(COLLECTION).document(uid()).collection(SUB).limit(5).get(Source.SERVER).await().documents
        docs.forEach { runCatching { it.reference.delete().await() } }
    }

    companion object {
        const val COLLECTION = "push"
        const val SUB = "tok"
    }
}
