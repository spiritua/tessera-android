package com.spiritua.tessera.data

import android.os.SystemClock
import com.spiritua.tessera.crypto.MediaCipher
import com.spiritua.tessera.domain.LocalExpiry
import com.spiritua.tessera.domain.ReadMode
import com.spiritua.tessera.transport.Ids
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Un lien (contact) de la page Coffre. */
data class Link(
    val id: String,
    val name: String,
    val color: Long,
    val state: String,
    val time: String,
    val badge: Int,
    val verified: Boolean = true,
    val readHidden: Boolean = false,
    val muted: Boolean = false,
    val blocked: Boolean = false,
)

enum class Kind { TEXT, IMAGE, VOICE, FILE }

/** Message d'une conversation. Le clair n'existe que dans [SealedMedia] chiffré, jamais en mémoire à l'état verrouillé. */
data class ChatMessage(
    val id: String,
    val linkId: String,
    val fromMe: Boolean,
    val kind: Kind,
    val mode: ReadMode,
    val sentAt: Long,
    val expiry: LocalExpiry,
    val opened: Boolean = false,
    val openedByPeer: Boolean = false,
    val retracted: Boolean = false,
    val media: SealedMedia? = null,
)

/** Contenu chiffré AES-256-GCM (clé propre au message) : texte, image JPEG ou PCM. */
class SealedMedia(val ciphertext: ByteArray, private val key: ByteArray, private val nonce: ByteArray, private val aad: ByteArray) {
    fun open(): ByteArray = MediaCipher.decrypt(ciphertext, key, nonce, aad)
    fun destroy() = key.fill(0)

    companion object {
        fun seal(plain: ByteArray, id: String): SealedMedia {
            val s = MediaCipher.encrypt(plain, id.toByteArray())
            return SealedMedia(s.ciphertext, s.key, s.nonce, id.toByteArray())
        }
    }
}

data class ShareRequest(val id: String, val from: String, val what: String, val to: String)
data class GrantLog(val title: String, val detail: String, val color: Long)

/**
 * Données de démonstration (tant que le serveur n'est pas branché) et état local du coffre.
 * Les médias de démo sont réellement chiffrés ; leur déchiffrement n'a lieu qu'à l'ouverture.
 */
class VaultRepository {
    private val now get() = System.currentTimeMillis()

    private fun expiryFor(sentAt: Long) = LocalExpiry(sentAt, System.currentTimeMillis(), SystemClock.elapsedRealtime())

    private val _links = MutableStateFlow(
        listOf(
            Link("lea", "Léa", 0xFF2ED3A0, "Image scellée · maintenir pour ouvrir", "21:42", 2),
            Link("marc", "Marc", 0xFF5FE3B8, "Lu · rebrouillé il y a 3 min", "19:08", 0),
            Link("sami", "Sami", 0xFF4C8BD6, "Vidéo scellée · 12 s", "Hier", 1, verified = false),
        ),
    )
    val links: StateFlow<List<Link>> = _links.asStateFlow()

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    private val _requests = MutableStateFlow(listOf(ShareRequest("r1", "Marc", "ta photo du 19 déc.", "Sami")))
    val requests: StateFlow<List<ShareRequest>> = _requests.asStateFlow()

    private val _logs = MutableStateFlow(
        listOf(
            GrantLog("Léa a transféré ta vidéo à Inès", "Autorisé par toi · hier 18:20 · signature vérifiée", 0xFF5FE3B8),
            GrantLog("Sami voulait partager ton texte", "Refusé par toi · 17 déc.", 0xFF2ED3A0),
            GrantLog("Tu as demandé à Léa de partager sa photo", "En attente de Léa", 0xFFA4ABA7),
        ),
    )
    val logs: StateFlow<List<GrantLog>> = _logs.asStateFlow()

    /** Pièces posées de la fresque (Mosaïque du lien), sur 120. */
    private val _mosaicPlaced = MutableStateFlow(82)
    val mosaicPlaced: StateFlow<Int> = _mosaicPlaced.asStateFlow()

    private var seeded = false

    /** Crée les messages de démo (photo et vocal chiffrés) au premier affichage. */
    @Synchronized
    fun seedDemo() {
        if (seeded) return
        seeded = true
        val t = now
        val img = DemoMedia.sceneJpeg()
        val voice = DemoMedia.shortsToBytes(DemoMedia.voicePcm())
        val list = mutableListOf<ChatMessage>()
        fun add(fromMe: Boolean, kind: Kind, mode: ReadMode, ago: Long, plain: ByteArray?, opened: Boolean = false, peer: Boolean = false) {
            val id = Ids.random()
            val sent = t - ago
            list += ChatMessage(
                id, "lea", fromMe, kind, mode, sent, expiryFor(sent), opened, peer,
                media = plain?.let { SealedMedia.seal(it, id) },
            )
        }
        add(false, Kind.TEXT, ReadMode.MURMURE, 75 * 60_000L, "On se retrouve à 21 h au port ?".toByteArray(), opened = true)
        add(false, Kind.IMAGE, ReadMode.SOUFFLE, 62 * 60_000L, img)
        add(false, Kind.TEXT, ReadMode.MURMURE, 61 * 60_000L, "Regarde la marée, elle monte vite ce soir.".toByteArray())
        add(false, Kind.VOICE, ReadMode.MURMURE, 40 * 60_000L, voice)
        add(true, Kind.TEXT, ReadMode.MURMURE, 78_000L, "J'arrive, garde-moi une place.".toByteArray())
        _messages.value = list
    }

    fun conversation(linkId: String): List<ChatMessage> = _messages.value.filter { it.linkId == linkId }

    fun message(id: String): ChatMessage? = _messages.value.firstOrNull { it.id == id }

    fun sendText(linkId: String, text: String, mode: ReadMode) {
        val id = Ids.random()
        val t = now
        _messages.value = _messages.value + ChatMessage(
            id, linkId, true, Kind.TEXT, mode, t, expiryFor(t), media = SealedMedia.seal(text.toByteArray(), id),
        )
        _mosaicPlaced.value = (_mosaicPlaced.value + 1).coerceAtMost(120)
    }

    fun markOpened(id: String) {
        _messages.value = _messages.value.map { if (it.id == id) it.copy(opened = true) else it }
    }

    /** Retrait local après accord (signé) du téléphone destinataire : clé détruite, pièces effacées. */
    fun retract(id: String) {
        _messages.value = _messages.value.map {
            if (it.id == id) { it.media?.destroy(); it.copy(retracted = true, media = null) } else it
        }
    }

    fun answerRequest(id: String, accepted: Boolean) {
        val req = _requests.value.firstOrNull { it.id == id } ?: return
        _requests.value = _requests.value.filterNot { it.id == id }
        _logs.value = listOf(
            GrantLog(
                if (accepted) "${req.from} peut transférer à ${req.to}, une fois" else "${req.from} voulait partager ${req.what}",
                if (accepted) "Autorisé par toi · à l'instant · valable 10 min" else "Refusé par toi · à l'instant",
                if (accepted) 0xFF5FE3B8 else 0xFF2ED3A0,
            ),
        ) + _logs.value
    }

    fun setMuted(linkId: String, muted: Boolean) {
        _links.value = _links.value.map { if (it.id == linkId) it.copy(muted = muted) else it }
    }

    fun block(linkId: String) {
        _links.value = _links.value.map { if (it.id == linkId) it.copy(blocked = true) else it }
    }

    /** Rebrouillage général (verrouillage de session) + purge 24 h. */
    fun relockAll() = purgeExpired()

    /** Efface du téléphone tout contenu de plus de 24 h (horloge monotone, voir LocalExpiry). */
    fun purgeExpired() {
        val nowElapsed = SystemClock.elapsedRealtime()
        val wall = System.currentTimeMillis()
        val (gone, kept) = _messages.value.partition { it.expiry.isExpiredAfterReboot(nowElapsed, wall) }
        gone.forEach { it.media?.destroy() }
        if (gone.isNotEmpty()) _messages.value = kept
    }
}
