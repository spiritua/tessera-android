package com.spiritua.tessera.messaging

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * Quarantaine des messages d'un contact dont la clé d'identité a changé (AUD-08).
 *
 * Tant que l'utilisateur n'a pas accepté la nouvelle clé, rien de ce que cette clé a signé n'est
 * affiché ni traité : le contenu scellé (déjà authentifié par la session Signal, mais avec une clé
 * NON épinglée) est mis de côté ici, dans un magasin chiffré du coffre local (couche 2). À
 * l'acceptation, seuls les éléments signés par la clé acceptée sont rejoués ; les autres sont
 * détruits. Refus, blocage ou 24 h écoulées : tout est détruit.
 *
 * Code pur (tests JVM : QuarantineTest) : la persistance est injectée ([load], [save]).
 */
class Quarantine(
    private val load: () -> String?,
    private val save: (String) -> Unit,
) {
    /** Élément retenu : expéditeur, clé qui l'a signé (base64), identifiant et heure serveur, contenu encodé (base64). */
    @Serializable
    data class Entry(val from: String, val ik: String, val id: String, val sentAt: Long, val content: String)

    private val json = Json { ignoreUnknownKeys = true }
    private val ser = ListSerializer(Entry.serializer())
    private val lock = Any()

    private val _counts = MutableStateFlow<Map<String, Int>>(emptyMap())
    /** Nombre d'éléments retenus par expéditeur (bandeau de la conversation). */
    val counts: StateFlow<Map<String, Int>> = _counts.asStateFlow()

    private fun read(): List<Entry> {
        val list = load()?.let { runCatching { json.decodeFromString(ser, it) }.getOrNull() } ?: emptyList()
        _counts.value = list.groupingBy { it.from }.eachCount()
        return list
    }

    private fun write(list: List<Entry>) {
        save(json.encodeToString(ser, list))
        _counts.value = list.groupingBy { it.from }.eachCount()
    }

    /**
     * Met un élément de côté. Doublon (même identifiant) ignoré ; au plus [MAX_PER_SENDER] éléments par
     * expéditeur (les plus anciens partent) pour qu'une clé usurpée ne remplisse pas le téléphone.
     * @return vrai si l'élément a été ajouté.
     */
    fun add(e: Entry): Boolean = synchronized(lock) {
        val cur = read()
        if (cur.any { it.id == e.id }) return false
        val mine = cur.filter { it.from == e.from }.sortedBy { it.sentAt }
        val drop = if (mine.size >= MAX_PER_SENDER) mine.take(mine.size - MAX_PER_SENDER + 1).map { it.id }.toSet() else emptySet()
        write(cur.filterNot { it.id in drop } + e)
        true
    }

    fun count(from: String): Int = synchronized(lock) { read().count { it.from == from } }

    fun contains(id: String): Boolean = synchronized(lock) { read().any { it.id == id } }

    /**
     * Nouvelle clé acceptée pour [from] : renvoie (dans l'ordre d'arrivée) les éléments signés par
     * [acceptedIk] et retire TOUS les éléments de [from] (ceux d'une autre clé sont détruits).
     */
    fun release(from: String, acceptedIk: String): List<Entry> = synchronized(lock) {
        val cur = read()
        val (his, rest) = cur.partition { it.from == from }
        if (his.isNotEmpty()) write(rest)
        his.filter { it.ik == acceptedIk }.sortedBy { it.sentAt }
    }

    /** Détruit tout ce qui vient de [from] (refus, blocage, suppression du contact). */
    fun drop(from: String): Int = synchronized(lock) {
        val cur = read()
        val (his, rest) = cur.partition { it.from == from }
        if (his.isNotEmpty()) write(rest)
        his.size
    }

    /** Règle des 24 h : détruit les éléments envoyés il y a plus de [lifetimeMs] (ou datés du futur lointain). */
    fun purge(now: Long, lifetimeMs: Long = LIFETIME_MS): Int = synchronized(lock) {
        val cur = read()
        val kept = cur.filter { now - it.sentAt < lifetimeMs && it.sentAt - now < lifetimeMs }
        if (kept.size != cur.size) write(kept)
        cur.size - kept.size
    }

    fun clear() = synchronized(lock) { write(emptyList()) }

    companion object {
        const val MAX_PER_SENDER = 200
        const val LIFETIME_MS = 24L * 60 * 60 * 1000
    }
}
