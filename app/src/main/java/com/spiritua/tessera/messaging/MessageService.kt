package com.spiritua.tessera.messaging

import com.spiritua.tessera.crypto.CryptoEngine
import com.spiritua.tessera.crypto.MediaCipher
import com.spiritua.tessera.domain.ReadMode
import com.spiritua.tessera.domain.sha256
import com.spiritua.tessera.transport.EnvelopeCodec
import com.spiritua.tessera.transport.Ids
import com.spiritua.tessera.transport.InboxItem
import com.spiritua.tessera.transport.Schema
import com.spiritua.tessera.transport.Transport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.Base64

/** Contenu scellé (ce que seul le destinataire peut lire, après déchiffrement Signal). */
@Serializable
data class SealedContent(
    val id: String,
    val kind: String,              // "text" | "image" | "video" | "voice" | "file"
    val text: String? = null,
    val blobId: String? = null,
    val mediaKey: String? = null,  // base64, clé AES-256 propre à ce message
    val mediaNonce: String? = null,
    val mime: String? = null,
    val mode: String = ReadMode.MURMURE.name,
    val sentAt: Long,
)

/**
 * Chaîne complète d'envoi et de réception :
 * contenu → (blob AES-256-GCM) → Signal (Double Ratchet) → enveloppe interne (expéditeur) →
 * remplissage à taille fixe → expéditeur scellé (HPKE vers la clé d'identité du destinataire) → serveur.
 */
class MessageService(
    private val crypto: CryptoEngine,
    private val transport: Transport,
    private val myUid: () -> String,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val b64 = Base64.getEncoder()
    private val b64d = Base64.getDecoder()

    @Volatile private var hpkeOverhead: Int = -1

    class Sent(val messageId: String, val retractSecret: ByteArray)

    private fun overhead(recipientIdentityKey: ByteArray): Int {
        if (hpkeOverhead < 0) {
            val probe = ByteArray(16)
            hpkeOverhead = crypto.sealTo(recipientIdentityKey, probe).size - probe.size
        }
        return hpkeOverhead
    }

    /** Scelle et envoie. [media] facultatif : chiffré à part (clé neuve), puis déposé en morceaux. */
    suspend fun send(
        toUid: String,
        accessKey: ByteArray,
        kind: String,
        text: String?,
        media: ByteArray?,
        mime: String?,
        mode: ReadMode,
    ): Result<Sent> = withContext(Dispatchers.Default) {
        runCatching {
            val bundle = transport.fetchKeys(toUid) ?: throw IllegalStateException("Clés du contact introuvables")
            if (!crypto.hasSession(toUid)) crypto.startSession(toUid, bundle)

            val id = Ids.random()
            var blobId: String? = null
            var key: String? = null
            var nonce: String? = null
            if (media != null) {
                val sealed = MediaCipher.encrypt(media, id.toByteArray())
                blobId = transport.uploadBlob(sealed.ciphertext).getOrThrow()
                key = b64.encodeToString(sealed.key)
                nonce = b64.encodeToString(sealed.nonce)
                sealed.wipeKey()
            }
            val content = SealedContent(id, kind, text, blobId, key, nonce, mime, mode.name, System.currentTimeMillis())
            val signal = crypto.encrypt(toUid, json.encodeToString(SealedContent.serializer(), content).toByteArray())
            val inner = EnvelopeCodec.encode(EnvelopeCodec.Inner(myUid(), 1, signal.type, signal.body))
            val target = EnvelopeCodec.innerTarget(inner.size, overhead(bundle.identityKey))
            require(target > 0) { "Message trop long" }
            val envelope = crypto.sealTo(bundle.identityKey, EnvelopeCodec.padExact(inner, target))
            require(envelope.size in Schema.ENVELOPE_SIZES) { "Taille d'enveloppe inattendue : ${envelope.size}" }

            val retractSecret = Ids.secret32()
            val messageId = transport.send(toUid, accessKey, envelope, sha256(retractSecret)).getOrThrow()
            Sent(messageId, retractSecret)
        }
    }

    class Opened(val senderUid: String, val content: SealedContent)

    /** Ouvre une enveloppe reçue (déchiffrement local uniquement). */
    suspend fun open(item: InboxItem): Result<Opened> = withContext(Dispatchers.Default) {
        runCatching {
            val padded = crypto.openSealed(item.envelope)
            val inner = EnvelopeCodec.decode(EnvelopeCodec.unpadExact(padded))
            val plain = crypto.decrypt(inner.senderUid, CryptoEngine.Envelope(inner.signalType, inner.body), inner.senderDevice)
            val content = json.decodeFromString(SealedContent.serializer(), plain.toString(Charsets.UTF_8))
            plain.fill(0)
            Opened(inner.senderUid, content)
        }
    }

    /** Télécharge et déchiffre le blob d'un contenu (photo, vocal…). */
    suspend fun fetchMedia(content: SealedContent): Result<ByteArray> = withContext(Dispatchers.IO) {
        runCatching {
            val bid = content.blobId ?: throw IllegalStateException("Pas de pièce jointe")
            val ct = transport.downloadBlob(bid).getOrThrow()
            val key = b64d.decode(content.mediaKey ?: throw IllegalStateException("Clé absente"))
            val nonce = b64d.decode(content.mediaNonce ?: throw IllegalStateException("Nonce absent"))
            try {
                MediaCipher.decrypt(ct, key, nonce, content.id.toByteArray())
            } finally {
                key.fill(0)
            }
        }
    }
}
