package com.spiritua.tessera.notify

import com.spiritua.tessera.security.EncryptedFileStore
import java.security.MessageDigest

/**
 * Se souvient (chiffré) des éléments déjà signalés, pour ne notifier que les NOUVEAUX.
 * On garde des empreintes tronquées, pas les identifiants eux-mêmes.
 */
class NotificationMemory(private val store: EncryptedFileStore) {
    private fun tag(id: String): String {
        val d = MessageDigest.getInstance("SHA-256").digest(id.toByteArray())
        return d.take(8).joinToString("") { "%02x".format(it) }
    }

    @Synchronized
    fun hasUnseen(ids: Set<String>): Boolean {
        val seen = store.getString(KEY)?.split(',')?.toSet() ?: emptySet()
        return ids.any { tag(it) !in seen }
    }

    /** Remplace la mémoire par l'ensemble courant (les éléments disparus sont oubliés). */
    @Synchronized
    fun markSeen(ids: Set<String>) {
        store.putString(KEY, ids.joinToString(",") { tag(it) })
    }

    private companion object { const val KEY = "seen" }
}
