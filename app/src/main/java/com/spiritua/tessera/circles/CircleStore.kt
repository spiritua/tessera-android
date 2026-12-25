package com.spiritua.tessera.circles

import com.spiritua.tessera.R
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.data.ModifEnAttente
import com.spiritua.tessera.data.SealedMedia
import com.spiritua.tessera.domain.ReadMode
import com.spiritua.tessera.security.EncryptedFileStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.Base64

/** Membre connu d'un Cercle : pseudo vérifié (handles/{h}.uid) et clé d'identité épinglée. */
@Serializable
data class CircleMember(
    val uid: String,
    val handle: String = "",
    val ik: String = "",
    val keyChanged: Boolean = false,
    /** Numéros de sécurité comparés par l'utilisateur (« vérifier ce membre »), pour la clé [ik] actuelle. */
    val verified: Boolean = false,
    /** Son image de profil (code « animal-tenue »), reçue scellée dans ses messages ; vide = son initiale. */
    val animal: String = "",
    /** Version des fonctions annoncée par son téléphone dans ce Cercle (messaging/Fonctions) ; 0 = aucune. */
    val fonctions: Int = 0,
)

@Serializable
data class Circle(
    val id: String,
    val name: String,
    val owner: String,
    /** Composition telle que le serveur la donne (ordre du serveur). */
    val members: List<String> = emptyList(),
    val invited: List<String> = emptyList(),
    val roster: Map<String, CircleMember> = emptyMap(),
    val createdAt: Long = 0L,
    /** [INVITED] : invitation reçue ; [ACTIVE] : membre ; [GONE] : parti, exclu ou dissous. */
    val status: String = ACTIVE,
    /** Qui m'a invité (invitation reçue). */
    val invitedBy: String = "",
    /** Composition signée par le responsable (AUD-03) : octets (base64), signature (base64), version acceptée. */
    val sr: String = "",
    val ss: String = "",
    val sv: Long = 0L,
    /** uid présents sur le serveur mais absents de la composition signée : ils ne reçoivent rien (alerte). */
    val unsigned: List<String> = emptyList(),
) {
    fun handleOf(uid: String): String = roster[uid]?.handle?.takeIf { it.isNotBlank() }?.let { "@$it" } ?: Tr.s(R.string.membre_2, uid.take(4))

    companion object {
        const val INVITED = "invited"
        const val ACTIVE = "active"
        const val GONE = "gone"
    }
}

/** Message de Cercle : le clair reste scellé localement (AES-GCM, clé propre) jusqu'à l'ouverture. */
data class CircleMessage(
    val id: String, val circleId: String, val from: String, val sentAt: Long, val media: SealedMedia?, val system: Boolean = false,
    val info: CircleMessageInfo = CircleMessageInfo(),
    /** Déjà ouvert sur ce téléphone. Rien n'est envoyé : un Cercle n'a pas de « lu ». */
    val opened: Boolean = false,
) {
    val mode: ReadMode get() = ReadMode.fromKey(info.mode)

    /** Attend d'être ouvert par moi : seule raison d'allumer la fenêtre de l'expéditeur (jamais « en ligne »). */
    fun awaits(me: String): Boolean = !system && !opened && from != me
}

/**
 * Ce qu'il faut savoir d'un message avant de l'ouvrir. Absent des messages enregistrés par une ancienne version :
 * valeurs par défaut = texte simple.
 */
@Serializable
data class CircleMessageInfo(
    /** [TEXT], [POLL], ou type de pièce jointe ([CircleMedia.TYPES]). */
    val kind: String = TEXT,
    /** Durée de lecture choisie par l'expéditeur (texte et pièce jointe). */
    val mode: String? = null,
    /** Pièce jointe. */
    val mime: String? = null, val fileName: String? = null, val size: Long = 0L, val durationMs: Long = 0L,
    /** Sondage : référence ([PollRules.ref]). */
    val poll: String? = null,
    /** uid mentionnés (membres signés, vérifiés). */
    val mentions: List<String> = emptyList(),
    /** Autocollant (kind reste [TEXT] : les écrans qui l'ignorent montrent le texte de repli). */
    val autocollant: Boolean = false,
    /** Nombre de modifications : > 0 = mention « modifié ». */
    val revision: Int = 0,
    /** Message reçu : je l'avais déjà ouvert quand son auteur l'a modifié. L'ancien texte n'est pas gardé. */
    val modifieApresLecture: Boolean = false,
) {
    val isMedia: Boolean get() = kind in CircleMedia.TYPES
    val modifiable: Boolean get() = kind == TEXT && !autocollant

    companion object {
        const val TEXT = "text"
        const val POLL = "poll"
    }
}

@Serializable
private data class StoredCircleMessage(
    val id: String, val circleId: String, val from: String, val sentAt: Long,
    val ct: String? = null, val key: String? = null, val nonce: String? = null, val aad: String? = null, val system: Boolean = false,
    val info: CircleMessageInfo = CircleMessageInfo(),
    val opened: Boolean = false,
)

/** Coffre de Cercle tel que je le connais : MA part seulement (jamais celles des autres). */
@Serializable
data class VaultEntry(
    val id: String,
    val circleId: String,
    val title: String,
    val members: List<String>,
    val k: Int,
    val version: Int,
    /** Ma part Shamir (x ‖ y), base64. */
    val myShare: String,
    /** Engagements SHA-256 de toutes les parts, dans l'ordre des membres (base64). */
    val commitments: List<String>,
    val createdBy: String,
    val createdAt: Long,
)

/** Demande d'ouverture d'un coffre (la mienne, ou celle d'un autre membre à qui je peux donner ma part). */
@Serializable
data class OpenRequest(val vaultId: String, val openId: String, val by: String, val expiresAt: Long, val given: Boolean = false, val refused: Boolean = false)

@Serializable
data class ChallengeRecord(
    val id: String,
    val peer: String,
    val fromMe: Boolean,
    val pieces: Int,
    val sentAt: Long,
    /** Identifiant du contenu chez l'expéditeur (référence de la réponse). */
    val ref: String,
    /** Description chiffrée localement (blob, clé, nonce) : base64 des champs SealedMedia. */
    val ct: String? = null, val key: String? = null, val nonce: String? = null, val aad: String? = null,
    val solvedMs: Long? = null,
    val played: Boolean = false,
)

/** Je demande l'accord d'un auteur pour transférer son message. */
@Serializable
data class ShareAsk(
    val id: String,
    val author: String,
    /** Identifiant serveur du message d'origine (= identifiant local chez moi, destinataire). */
    val mid: String,
    val recipient: String,
    val createdAt: Long,
    val state: String = PENDING,
    /** Autorisation reçue (signée par l'auteur). */
    val grantId: String? = null, val issuedAt: Long = 0L, val expiresAt: Long = 0L, val sig: String? = null,
) {
    companion object {
        const val PENDING = "pending"
        const val GRANTED = "granted"
        const val REFUSED = "refused"
        const val USED = "used"
        const val FAILED = "failed"
    }
}

/** Un contact me demande de pouvoir transférer un de MES messages. */
@Serializable
data class ShareIncoming(
    val id: String,
    val requester: String,
    val mid: String,
    val recipient: String,
    val recipientHandle: String,
    val createdAt: Long,
    val state: String = ShareAsk.PENDING,
)

@Serializable
data class LogEntry(val title: String, val detail: String, val color: Long, val at: Long)

/**
 * Stockage local (chiffré au repos par la clé matérielle, voir EncryptedFileStore) des Cercles,
 * coffres, défis et partages. Tout ce qui porte un contenu disparaît après 24 h.
 */
class CircleStore(private val store: EncryptedFileStore?) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val b64 = Base64.getEncoder()
    private val b64d = Base64.getDecoder()
    private val lock = Any()

    private val _circles = MutableStateFlow<List<Circle>>(emptyList())
    val circles: StateFlow<List<Circle>> = _circles.asStateFlow()
    private val _messages = MutableStateFlow<List<CircleMessage>>(emptyList())
    val messages: StateFlow<List<CircleMessage>> = _messages.asStateFlow()
    private val _pollEvents = MutableStateFlow<List<PollEvent>>(emptyList())
    /** Votes et clôtures des sondages (résultat : [PollRules.tally]). */
    val pollEvents: StateFlow<List<PollEvent>> = _pollEvents.asStateFlow()
    private val _vaults = MutableStateFlow<List<VaultEntry>>(emptyList())
    val vaults: StateFlow<List<VaultEntry>> = _vaults.asStateFlow()
    private val _opens = MutableStateFlow<List<OpenRequest>>(emptyList())
    val opens: StateFlow<List<OpenRequest>> = _opens.asStateFlow()
    private val _challenges = MutableStateFlow<List<ChallengeRecord>>(emptyList())
    val challenges: StateFlow<List<ChallengeRecord>> = _challenges.asStateFlow()
    private val _asks = MutableStateFlow<List<ShareAsk>>(emptyList())
    val asks: StateFlow<List<ShareAsk>> = _asks.asStateFlow()
    private val _incoming = MutableStateFlow<List<ShareIncoming>>(emptyList())
    val incoming: StateFlow<List<ShareIncoming>> = _incoming.asStateFlow()
    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val logs: StateFlow<List<LogEntry>> = _logs.asStateFlow()
    private val _adult = MutableStateFlow(runCatching { store?.getString(K_ADULT) == "1" }.getOrDefault(false))
    val adult: StateFlow<Boolean> = _adult.asStateFlow()

    /** Faux si le coffre local était verrouillé à la lecture (AUD-04) : relu par [ensureLoaded]. */
    @Volatile private var loadedOk = false

    init {
        load()
    }

    /** Relit le magasin s'il n'a pas pu l'être (déverrouillage du coffre local). */
    fun ensureLoaded() {
        if (store != null && !loadedOk) synchronized(lock) { if (!loadedOk) load() }
    }

    private fun <T> loadAll(prefix: String, ser: KSerializer<T>): List<T> {
        val s = store ?: return emptyList()
        return s.keys(prefix).mapNotNull { k -> s.getString(k)?.let { runCatching { json.decodeFromString(ser, it) }.getOrNull() } }
    }

    private fun load() {
        if (store != null) {
            try {
                _adult.value = store.getString(K_ADULT) == "1"
            } catch (e: com.spiritua.tessera.security.VaultLockedException) {
                return
            }
        }
        loadedOk = true
        runCatching {
            _circles.value = loadAll(K_CIRCLE, Circle.serializer()).sortedBy { it.createdAt }
            _messages.value = loadAll(K_MSG, StoredCircleMessage.serializer()).map { it.toMessage() }.sortedBy { it.sentAt }
            _pollEvents.value = loadAll(K_POLL, PollEvent.serializer())
            _vaults.value = loadAll(K_VAULT, VaultEntry.serializer()).sortedBy { it.createdAt }
            _opens.value = loadAll(K_OPEN, OpenRequest.serializer())
            _challenges.value = loadAll(K_CHAL, ChallengeRecord.serializer()).sortedBy { it.sentAt }
            _asks.value = loadAll(K_ASK, ShareAsk.serializer()).sortedBy { it.createdAt }
            _incoming.value = loadAll(K_INC, ShareIncoming.serializer()).sortedBy { it.createdAt }
            _logs.value = loadAll(K_LOG, LogEntry.serializer()).sortedByDescending { it.at }
        }
        purgeExpired(System.currentTimeMillis())
    }

    private fun StoredCircleMessage.toMessage(): CircleMessage {
        val media = if (ct != null && key != null && nonce != null && aad != null) {
            SealedMedia(b64d.decode(ct), b64d.decode(key), b64d.decode(nonce), b64d.decode(aad))
        } else {
            null
        }
        return CircleMessage(id, circleId, from, sentAt, media, system, info, opened)
    }

    private fun <T> put(prefix: String, id: String, ser: KSerializer<T>, value: T) {
        store?.putString(prefix + id, json.encodeToString(ser, value))
    }

    // ------------------------------------------------------------------ Cercles

    fun circle(id: String): Circle? = _circles.value.firstOrNull { it.id == id }

    fun upsertCircle(c: Circle) {
        synchronized(lock) {
            put(K_CIRCLE, c.id, Circle.serializer(), c)
            _circles.value = (_circles.value.filterNot { it.id == c.id } + c).sortedBy { it.createdAt }
        }
    }

    fun updateCircle(id: String, transform: (Circle) -> Circle): Circle? {
        synchronized(lock) {
            val cur = circle(id) ?: return null
            val next = transform(cur)
            put(K_CIRCLE, id, Circle.serializer(), next)
            _circles.value = _circles.value.map { if (it.id == id) next else it }
            return next
        }
    }

    fun removeCircle(id: String) {
        synchronized(lock) {
            store?.remove(K_CIRCLE + id)
            _circles.value = _circles.value.filterNot { it.id == id }
            _messages.value.filter { it.circleId == id }.forEach { it.media?.destroy(); store?.remove(K_MSG + it.id) }
            _messages.value = _messages.value.filterNot { it.circleId == id }
            _pollEvents.value.filter { it.circleId == id }.forEach { store?.remove(K_POLL + it.id) }
            _pollEvents.value = _pollEvents.value.filterNot { it.circleId == id }
            store?.removePrefix("$K_MODIF$id/")
            store?.remove(K_CURSEUR + id)
        }
    }

    /**
     * Remplace le texte d'un message : l'ancien est effacé (magasin réécrit, clé détruite). Faux si le message n'est pas
     * un texte ordinaire de [from], ou porte déjà cette version.
     */
    fun remplacerTexte(id: String, from: String, rev: Int, texte: String, mentions: List<String>): Boolean = synchronized(lock) {
        val m = _messages.value.firstOrNull { it.id == id } ?: return false
        if (m.from != from || !m.info.modifiable || m.system || m.media == null || rev <= m.info.revision) return false
        val next = m.copy(media = SealedMedia.seal(texte.toByteArray(), id), info = m.info.copy(revision = rev, mentions = mentions, modifieApresLecture = m.info.modifieApresLecture || m.opened))
        persist(next)
        _messages.value = _messages.value.map { if (it.id == id) next else it }
        m.media.destroy()
        true
    }

    /** Modification arrivée avant son message : gardée 24 h au plus, version la plus récente seulement. */
    fun garderModif(cid: String, e: ModifEnAttente) {
        synchronized(lock) {
            val s = store ?: return
            val k = K_MODIF + cid + "/" + e.cible + "/" + e.lien
            val connue = loadAll(k, ModifEnAttente.serializer()).firstOrNull()
            if (connue != null && connue.rev >= e.rev) return
            if (connue == null && s.keys(K_MODIF).size >= 50) return
            put(K_MODIF, k.removePrefix(K_MODIF), ModifEnAttente.serializer(), e)
        }
    }

    fun prendreModif(cid: String, cible: String, from: String): ModifEnAttente? = synchronized(lock) {
        val k = "$K_MODIF$cid/$cible/$from"
        loadAll(k, ModifEnAttente.serializer()).firstOrNull()?.also { store?.remove(k) }
    }

    fun addMessage(m: CircleMessage) {
        synchronized(lock) {
            if (_messages.value.any { it.id == m.id }) return
            persist(m)
            _messages.value = (_messages.value + m).sortedBy { it.sentAt }
        }
    }

    private fun persist(m: CircleMessage) {
        val media = m.media
        put(
            K_MSG, m.id, StoredCircleMessage.serializer(),
            StoredCircleMessage(
                m.id, m.circleId, m.from, m.sentAt,
                media?.let { b64.encodeToString(it.ciphertext) }, media?.let { b64.encodeToString(it.exportKey()) },
                media?.let { b64.encodeToString(it.exportNonce()) }, media?.let { b64.encodeToString(it.exportAad()) }, m.system, m.info, m.opened,
            ),
        )
    }

    fun message(id: String): CircleMessage? = _messages.value.firstOrNull { it.id == id }

    private fun updateMessage(id: String, transform: (CircleMessage) -> CircleMessage) {
        synchronized(lock) {
            val cur = message(id) ?: return
            val next = transform(cur)
            if (next === cur) return
            persist(next)
            _messages.value = _messages.value.map { if (it.id == id) next else it }
        }
    }

    fun markOpened(id: String) = updateMessage(id) { if (it.opened) it else it.copy(opened = true) }

    /** Éclair : après l'unique vue, la clé du contenu est détruite, en mémoire et sur le disque (plus rien à rouvrir). */
    fun consumeSingleView(id: String) = updateMessage(id) { if (it.media == null) it else { it.media.destroy(); it.copy(opened = true, media = null) } }

    fun addPollEvent(e: PollEvent) {
        synchronized(lock) {
            if (_pollEvents.value.any { it.id == e.id }) return
            put(K_POLL, e.id, PollEvent.serializer(), e)
            _pollEvents.value = _pollEvents.value + e
        }
    }

    /** Mon vote (ou ma clôture) [id] relu sur le serveur : son heure devient celle que voient les autres membres. */
    fun settlePollEvent(id: String, serverAt: Long) {
        if (_pollEvents.value.none { it.id == id && it.pending }) return
        synchronized(lock) {
            val next = _pollEvents.value.firstOrNull { it.id == id && it.pending }?.copy(at = serverAt, pending = false) ?: return
            put(K_POLL, id, PollEvent.serializer(), next)
            _pollEvents.value = _pollEvents.value.map { if (it.id == id) next else it }
        }
    }

    fun isSeen(id: String): Boolean = store?.contains(K_SEEN + id) == true
    /** Heure (serveur) jusqu'à laquelle tous les messages de ce Cercle ont été traités ; 0 si on ne sait pas. */
    fun curseur(cid: String): Long = store?.getString(K_CURSEUR + cid)?.toLongOrNull() ?: 0L
    fun avancerCurseur(cid: String, at: Long) { if (at > curseur(cid)) store?.putString(K_CURSEUR + cid, at.toString()) }
    fun markSeen(id: String) { store?.putString(K_SEEN + id, System.currentTimeMillis().toString()) }

    // ------------------------------------------------------------------ Coffres

    fun vault(id: String): VaultEntry? = _vaults.value.firstOrNull { it.id == id }

    fun upsertVault(v: VaultEntry) {
        synchronized(lock) {
            put(K_VAULT, v.id, VaultEntry.serializer(), v)
            _vaults.value = (_vaults.value.filterNot { it.id == v.id } + v).sortedBy { it.createdAt }
        }
    }

    fun removeVault(id: String) {
        synchronized(lock) {
            store?.remove(K_VAULT + id)
            _vaults.value = _vaults.value.filterNot { it.id == id }
        }
    }

    fun upsertOpen(o: OpenRequest) {
        synchronized(lock) {
            put(K_OPEN, o.openId, OpenRequest.serializer(), o)
            _opens.value = _opens.value.filterNot { it.openId == o.openId } + o
        }
    }

    fun removeOpen(openId: String) {
        synchronized(lock) {
            store?.remove(K_OPEN + openId)
            _opens.value = _opens.value.filterNot { it.openId == openId }
        }
    }

    // ------------------------------------------------------------------ Défis

    fun challenge(id: String): ChallengeRecord? = _challenges.value.firstOrNull { it.id == id }

    fun upsertChallenge(c: ChallengeRecord) {
        synchronized(lock) {
            put(K_CHAL, c.id, ChallengeRecord.serializer(), c)
            _challenges.value = (_challenges.value.filterNot { it.id == c.id } + c).sortedBy { it.sentAt }
        }
    }

    fun challengeMedia(c: ChallengeRecord): SealedMedia? =
        if (c.ct != null && c.key != null && c.nonce != null && c.aad != null) {
            SealedMedia(b64d.decode(c.ct), b64d.decode(c.key), b64d.decode(c.nonce), b64d.decode(c.aad))
        } else {
            null
        }

    fun withMedia(c: ChallengeRecord, media: SealedMedia?): ChallengeRecord = c.copy(
        ct = media?.let { b64.encodeToString(it.ciphertext) }, key = media?.let { b64.encodeToString(it.exportKey()) },
        nonce = media?.let { b64.encodeToString(it.exportNonce()) }, aad = media?.let { b64.encodeToString(it.exportAad()) },
    )

    fun setAdult(v: Boolean) {
        store?.putString(K_ADULT, if (v) "1" else "0")
        _adult.value = v
    }

    // ------------------------------------------------------------------ Partage

    fun upsertAsk(a: ShareAsk) {
        synchronized(lock) {
            put(K_ASK, a.id, ShareAsk.serializer(), a)
            _asks.value = (_asks.value.filterNot { it.id == a.id } + a).sortedBy { it.createdAt }
        }
    }

    fun ask(id: String): ShareAsk? = _asks.value.firstOrNull { it.id == id }

    fun upsertIncoming(i: ShareIncoming) {
        synchronized(lock) {
            put(K_INC, i.id, ShareIncoming.serializer(), i)
            _incoming.value = (_incoming.value.filterNot { it.id == i.id } + i).sortedBy { it.createdAt }
        }
    }

    fun incoming(id: String): ShareIncoming? = _incoming.value.firstOrNull { it.id == id }

    fun log(title: String, detail: String, color: Long) {
        synchronized(lock) {
            val e = LogEntry(title, detail, color, System.currentTimeMillis())
            put(K_LOG, "${e.at}-${(0..9999).random()}", LogEntry.serializer(), e)
            _logs.value = listOf(e) + _logs.value
        }
    }

    // ------------------------------------------------------------------ 24 h

    /** Efface tout contenu de plus de 24 h (messages, défis, demandes, journal) et les ouvertures échues. */
    fun purgeExpired(now: Long) {
        if (store != null && !loadedOk) return
        synchronized(lock) {
            val day = 24L * 3_600_000
            val (oldMsgs, keptMsgs) = _messages.value.partition { now - it.sentAt >= day }
            oldMsgs.forEach { it.media?.destroy(); store?.remove(K_MSG + it.id) }
            _messages.value = keptMsgs
            val (oldPoll, keptPoll) = _pollEvents.value.partition { now - it.at >= day }
            oldPoll.forEach { store?.remove(K_POLL + it.id) }
            _pollEvents.value = keptPoll
            store?.let { s ->
                s.keys(K_MODIF).forEach { k -> if (loadAll(k, ModifEnAttente.serializer()).none { now - it.at < day }) s.remove(k) }
            }
            val (oldCh, keptCh) = _challenges.value.partition { now - it.sentAt >= day }
            oldCh.forEach { store?.remove(K_CHAL + it.id) }
            _challenges.value = keptCh
            val (oldAsk, keptAsk) = _asks.value.partition { now - it.createdAt >= day }
            oldAsk.forEach { store?.remove(K_ASK + it.id) }
            _asks.value = keptAsk
            val (oldInc, keptInc) = _incoming.value.partition { now - it.createdAt >= day }
            oldInc.forEach { store?.remove(K_INC + it.id) }
            _incoming.value = keptInc
            val (oldOpen, keptOpen) = _opens.value.partition { now >= it.expiresAt + 60_000L }
            oldOpen.forEach { store?.remove(K_OPEN + it.openId) }
            _opens.value = keptOpen
            store?.let { s ->
                s.keys(K_LOG).forEach { k ->
                    val at = k.removePrefix(K_LOG).substringBefore('-').toLongOrNull() ?: 0L
                    if (now - at >= day) s.remove(k)
                }
                s.keys(K_SEEN).forEach { k -> if (now - (s.getString(k)?.toLongOrNull() ?: 0L) > day + 3_600_000L) s.remove(k) }
            }
            _logs.value = _logs.value.filter { now - it.at < day }
        }
    }

    fun wipe() {
        synchronized(lock) {
            _messages.value.forEach { it.media?.destroy() }
            _circles.value = emptyList(); _messages.value = emptyList(); _vaults.value = emptyList(); _opens.value = emptyList()
            _challenges.value = emptyList(); _asks.value = emptyList(); _incoming.value = emptyList(); _logs.value = emptyList()
            _pollEvents.value = emptyList()
            _adult.value = false
            store?.wipe()
        }
    }

    private companion object {
        const val K_CIRCLE = "c."
        const val K_MSG = "m."
        const val K_POLL = "p."
        const val K_SEEN = "s."
        const val K_MODIF = "e."
        const val K_CURSEUR = "lu."
        const val K_VAULT = "v."
        const val K_OPEN = "o."
        const val K_CHAL = "d."
        const val K_ASK = "a."
        const val K_INC = "i."
        const val K_LOG = "l."
        const val K_ADULT = "adult18"
    }
}
