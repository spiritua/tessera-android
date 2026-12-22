package com.spiritua.tessera.transport

import com.spiritua.tessera.domain.Expiry

/**
 * Purge physique sans TTL (forfait Spark : les règles TTL exigent la facturation).
 *
 * Les règles refusent déjà toute lecture après expiration ; il reste à SUPPRIMER les documents.
 * Seul le propriétaire en a le droit (firestore.rules, lignes `allow delete`), donc ce sont les
 * téléphones qui purgent :
 *  - boîte mail/{moi}/items et demandes req/{moi}/items : listables par leur propriétaire → requête ;
 *  - blobs/{bid} (+ morceaux c/{i}) et grants/{gid} : NON listables (aucune règle `list`) →
 *    on garde ici, chiffré sur le téléphone, la liste de ceux qu'on a créés/consommés, avec leur
 *    expiration, et on les supprime par identifiant.
 *
 * Logique pure (aucune dépendance Android) : la persistance passe par [load]/[save]
 * (magasin chiffré dans l'appli, mémoire dans les tests).
 */
class PurgeLedger(
    private val load: () -> String?,
    private val save: (String) -> Unit,
) {
    enum class Kind(val code: Char) { BLOB('b'), GRANT('g') }

    /** Document à supprimer : identifiant, nombre de morceaux (blob), expiration (ms), échecs. */
    data class Entry(val kind: Kind, val id: String, val chunks: Int, val expMs: Long, val failures: Int = 0)

    private val lock = Any()
    private var cache: MutableMap<String, Entry>? = null
    private var lastRunMs: Long = 0L

    private fun key(kind: Kind, id: String) = "${kind.code}:$id"

    private fun entries(): MutableMap<String, Entry> {
        cache?.let { return it }
        val map = LinkedHashMap<String, Entry>()
        val (last, list) = decode(load())
        lastRunMs = last
        list.forEach { map[key(it.kind, it.id)] = it }
        cache = map
        return map
    }

    private fun flush() {
        save(encode(lastRunMs, entries().values))
    }

    fun addBlob(blobId: String, chunks: Int, expMs: Long) = synchronized(lock) {
        require(Ids.isValid(blobId) && chunks in 1..Schema.MAX_CHUNKS)
        entries()[key(Kind.BLOB, blobId)] = Entry(Kind.BLOB, blobId, chunks, expMs)
        flush()
    }

    fun addGrant(grantId: String, expMs: Long) = synchronized(lock) {
        require(Ids.isValid(grantId))
        entries()[key(Kind.GRANT, grantId)] = Entry(Kind.GRANT, grantId, 0, expMs)
        flush()
    }

    /** Entrées expirées (avec marge [graceMs] contre le décalage d'horloge du téléphone). */
    fun due(kind: Kind, nowMs: Long, graceMs: Long = GRACE_MS): List<Entry> = synchronized(lock) {
        entries().values.filter { it.kind == kind && nowMs >= it.expMs + graceMs }
    }

    fun done(entry: Entry) = synchronized(lock) {
        entries().remove(key(entry.kind, entry.id))
        flush()
    }

    /**
     * Échec de suppression (refus des règles : document déjà absent, ou réseau). Au-delà de
     * [MAX_FAILURES] essais on abandonne l'entrée : rien d'autre n'est permis par les règles.
     */
    fun failed(entry: Entry) = synchronized(lock) {
        val k = key(entry.kind, entry.id)
        val cur = entries()[k] ?: return@synchronized
        if (cur.failures + 1 >= MAX_FAILURES) entries().remove(k) else entries()[k] = cur.copy(failures = cur.failures + 1)
        flush()
    }

    fun size(): Int = synchronized(lock) { entries().size }

    /** Vrai si une purge est permise maintenant (au plus une toutes les [minIntervalMs]) ; la note. */
    fun tryStart(nowMs: Long, minIntervalMs: Long): Boolean = synchronized(lock) {
        entries()
        if (nowMs in lastRunMs until lastRunMs + minIntervalMs) return@synchronized false
        lastRunMs = nowMs
        flush()
        true
    }

    companion object {
        /** Marge après l'expiration avant de supprimer (horloge du téléphone imprécise). */
        const val GRACE_MS: Long = 10L * 60 * 1000
        const val MAX_FAILURES = 5
        /** Limite Firestore : 500 écritures par lot. */
        const val MAX_BATCH = 500

        fun inMemory(): PurgeLedger {
            var mem: String? = null
            return PurgeLedger({ mem }, { mem = it })
        }

        /**
         * Date limite de la requête sur la boîte : `at` (heure serveur d'envoi) < maintenant − 24 h − marge.
         * On filtre sur `at` (indexé par défaut) et non sur `exp` (index désactivé pour le TTL).
         */
        fun inboxCutoffMs(nowMs: Long, graceMs: Long = GRACE_MS): Long =
            nowMs - Expiry.LIFETIME_MS - graceMs

        /** Chemins relatifs à supprimer pour un blob : morceaux d'abord, en-tête en dernier (même lot). */
        fun blobPaths(blobId: String, chunks: Int): List<String> =
            (0 until chunks).map { "${Schema.BLOBS}/$blobId/${Schema.CHUNKS}/$it" } + "${Schema.BLOBS}/$blobId"

        /** Découpe en lots de [max] écritures au plus. */
        fun <T> batches(items: List<T>, max: Int = MAX_BATCH): List<List<T>> {
            require(max in 1..MAX_BATCH)
            return items.chunked(max)
        }

        // Format : ligne 1 = dernière purge (ms) ; puis « k|id|morceaux|exp|échecs ».
        internal fun encode(lastRunMs: Long, entries: Collection<Entry>): String =
            buildString {
                append(lastRunMs)
                entries.forEach { e -> append('\n').append(e.kind.code).append('|').append(e.id).append('|')
                    .append(e.chunks).append('|').append(e.expMs).append('|').append(e.failures) }
            }

        internal fun decode(text: String?): Pair<Long, List<Entry>> {
            if (text.isNullOrBlank()) return 0L to emptyList()
            val lines = text.split('\n')
            val last = lines.first().toLongOrNull() ?: 0L
            val list = lines.drop(1).mapNotNull { line ->
                val p = line.split('|')
                if (p.size != 5) return@mapNotNull null
                val kind = Kind.values().firstOrNull { it.code.toString() == p[0] } ?: return@mapNotNull null
                val id = p[1].takeIf { Ids.isValid(it) } ?: return@mapNotNull null
                Entry(kind, id, p[2].toIntOrNull() ?: return@mapNotNull null,
                    p[3].toLongOrNull() ?: return@mapNotNull null, p[4].toIntOrNull() ?: 0)
            }
            return last to list
        }
    }
}
