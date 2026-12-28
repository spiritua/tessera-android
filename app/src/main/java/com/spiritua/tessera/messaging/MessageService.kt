package com.spiritua.tessera.messaging

import com.spiritua.tessera.R
import com.spiritua.tessera.i18n.Tr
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
import java.security.MessageDigest
import java.util.Base64

/** Contenu scellé (ce que seul le destinataire peut lire, après déchiffrement Signal). */
@Serializable
data class SealedContent(
    val id: String,
    /**
     * Messages : "text" | "image" | "voice" | "file" | "video".
     * Contrôle : "req" (demande de contact), "accept" (demande acceptée), "hello" (j'ai scanné ton QR),
     * "ak" (nouvelle clé d'accès de ma boîte, après un blocage). Appel : "call" (signalisation WebRTC).
     */
    val kind: String,
    val text: String? = null,
    val blobId: String? = null,
    val mediaKey: String? = null,  // base64, clé AES-256 propre à ce message
    val mediaNonce: String? = null,
    val mime: String? = null,
    val mode: String = ReadMode.MURMURE.name,
    val sentAt: Long,
    /** Fichier : nom affiché et taille en octets. */
    val name: String? = null,
    val size: Long = 0L,
    /** Contrôle : pseudo de l'expéditeur et clé d'accès de SA boîte (base64), pour qu'on puisse lui répondre. */
    val handle: String? = null,
    val accessKey: String? = null,
    /**
     * Appel ("call") : identifiant d'appel, opération ("offer" | "answer" | "end"), SDP complet
     * (candidats ICE et empreinte DTLS inclus : jamais en clair sur le serveur), vidéo demandée,
     * raison de fin ("hangup" | "reject" | "busy" | "timeout"). Voir calls/CallSignal.kt.
     */
    val callId: String? = null,
    val callOp: String? = null,
    val sdp: String? = null,
    val video: Boolean = false,
    val reason: String? = null,
    /** Vidéo : chiffrement par segments (taille du segment clair), durée et dimensions affichées. */
    val seg: Int = 0,
    val durationMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    /** Copie pour mes autres appareils : destinataire réel d'un message que J'AI envoyé (docs/SECURITE.md § 13). */
    val to: String? = null,
    /** Cercles, défis, partage (module circles) : charge utile JSON propre à ces types. */
    val ext: String? = null,
    /** Engagement d'expéditeur (AUD-10, moderation/Franking) : clé d'engagement et signature, base64. */
    val fk: String? = null,
    val fs: String? = null,
    /**
     * Demande par QR à usage unique ("req") : le jeton du QR, scellé avec la demande. Le destinataire vérifie
     * qu'il est identique au jeton prouvé auprès du serveur (champ q) : un serveur qui recollerait un jeton
     * valide sur une autre enveloppe serait démasqué (docs/SECURITE.md § 16).
     */
    val qrToken: String? = null,
    /** Réponse : identifiant (celui du serveur, commun aux deux téléphones) du message cité. Jamais son contenu. */
    val re: String? = null,
    /** Modification ("edit") : numéro de version du texte (1 à 5) ; [re] = message visé, [text] = nouveau texte. */
    val rev: Int = 0,
    /** Autocollant : code « animal-tenue », aussi en dernière ligne de [text] (repli des anciennes versions). */
    val stk: String? = null,
    /** Position ponctuelle : « geo:lat,lon », aussi en dernière ligne de [text]. */
    val pos: String? = null,
    /** « En train d'écrire » : clé (base64) pour m'envoyer des signaux ; absente = réglage désactivé (Frappe.kt). */
    val fr: String? = null,
    /** Version des fonctions du téléphone expéditeur ([Fonctions]), posée au scellement ; 0 = ancienne version. */
    val ver: Int = 0,
) {
    companion object {
        const val TEXT = "text"
        const val IMAGE = "image"
        const val VOICE = "voice"
        const val FILE = "file"
        const val VIDEO = "video"
        const val REQUEST = "req"
        const val ACCEPT = "accept"
        const val HELLO = "hello"
        const val ACCESS_KEY = "ak"
        const val CALL = "call"
        /** Réaction : [re] = message visé, [text] = code d'un emoji maison (vide : réaction retirée). Scellée comme le reste. */
        const val REACTION = "react"
        /** Modification d'un message texte. Ignorée par les anciennes versions, qui gardent l'original. */
        const val EDIT = "edit"
        /** Image de profil : [text] = code « animal-tenue » d'un portrait de l'appli (vide : retour à l'initiale). */
        const val ANIMAL = "animal"
        /** Appareil principal → appareils liés : contacts, pseudo, clé d'accès (texte = SyncPayload JSON). */
        const val SYNC = "sync"
        val MESSAGE_KINDS = setOf(TEXT, IMAGE, VOICE, FILE, VIDEO)
    }
}

/** Session Signal à refaire avant un envoi (sans dépendance Android, testée sur la JVM). */
object SessionPlan {
    /** Vrai si la clé de la session existante ([sessionIk], null = aucune) n'est pas la clé visée [peerIk]. */
    fun mustRebuild(sessionIk: ByteArray?, peerIk: ByteArray): Boolean =
        sessionIk != null && !MessageDigest.isEqual(sessionIk, peerIk)
}

/** La clé d'identité publiée par le contact ne correspond plus à celle épinglée : envoi bloqué. */
class IdentityMismatchException : IllegalStateException(Tr.s(R.string.cle_securite_ce_contact_change))

/** Expéditeur impossible à vérifier maintenant (réseau) : à réessayer plus tard, rien n'est consommé. */
class UnverifiableException(message: String) : IllegalStateException(message)

/** Enveloppe rejetée (usurpation, contenu corrompu) : à supprimer. */
open class RejectedException(message: String) : IllegalStateException(message)

/**
 * Enveloppe scellée pour une AUTRE clé d'identité que la mienne : soit un déchet, soit un élément destiné
 * au téléphone qui a repris le compte (« Remplacer la clé du compte ») ou à l'appareil principal (si je
 * suis un appareil lié). On ne la supprime du serveur que si ma clé est toujours celle publiée.
 */
class ForeignEnvelopeException(message: String) : RejectedException(message)

/**
 * Appareils liés (implémenté par devices/DeviceManager) : clés d'identité des appareils 2 à 5 d'un
 * compte d'après sa liste SIGNÉE, et copies des messages pour ces appareils.
 */
interface DeviceHooks {
    /**
     * Clé d'identité de l'appareil [deviceId] (2 à 5) de [uid], d'après sa liste signée vérifiée ;
     * null si cet appareil n'y figure pas (révoqué, fantôme) ; [UnverifiableException] si hors ligne.
     */
    suspend fun deviceIdentity(uid: String, deviceId: Int): ByteArray?

    /** Clé d'identité ÉPINGLÉE de mon compte (appareil lié seulement) : la seule que mon téléphone principal peut porter. */
    fun cleDuCompte(): ByteArray? = null

    /** Après un envoi réussi à l'appareil principal de [toUid] : copies pour ses appareils liés et les miens. */
    suspend fun afterSend(toUid: String, accessKey: ByteArray, content: SealedContent, retractHash: ByteArray, primaryMid: String)

    /** Message d'un autre appareil de MON compte (synchronisation, copie d'un envoi) ; true = document à supprimer. */
    suspend fun onOwnDeviceMessage(item: InboxItem, opened: MessageService.Opened): Boolean

    /** Retire aussi les copies (appareils liés) d'un message retiré. */
    suspend fun retractCopies(primaryMid: String, retractSecret: ByteArray)

    /** Modification du message [primaryMid] : à appliquer aussi à ses copies (appareils liés). */
    suspend fun editCopies(primaryMid: String, content: SealedContent) = Unit
}

/**
 * Chaîne complète d'envoi et de réception :
 * contenu → (blob AES-256-GCM) → Signal (Double Ratchet) → enveloppe interne (expéditeur) →
 * remplissage à taille fixe → expéditeur scellé (HPKE vers la clé d'identité du destinataire) → serveur.
 */
class MessageService(
    private val crypto: CryptoEngine,
    private val transport: Transport,
    private val myUid: () -> String,
    /** Identifiant de CE téléphone (1 = principal, 2 à 5 = appareil lié). */
    private val myDevice: () -> Int = { 1 },
) {
    /** Appareils liés (branché par AppContainer) ; null = un seul appareil par compte. */
    @Volatile var devices: DeviceHooks? = null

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

    /**
     * Scelle [content] pour [toUid] dont la clé d'identité épinglée est [peerIk].
     * Sans session : paquet public récupéré (prékeys à usage unique consommées) et comparé à [peerIk]
     * avant PQXDH — un paquet portant une autre clé est refusé ([IdentityMismatchException]).
     */
    suspend fun seal(
        toUid: String,
        content: SealedContent,
        peerIk: ByteArray,
        sizes: IntArray = Schema.ENVELOPE_SIZES,
        /** Demandes et messages de contrôle des contacts : refaire une session ouverte avec une autre clé. */
        refreshSession: Boolean = false,
    ): ByteArray = withContext(Dispatchers.Default) {
        // Session ouverte avec une AUTRE clé que [peerIk] (le contact a remplacé la clé de son compte, ou
        // une ancienne demande restée sans réponse) : chiffrer avec elle produirait un message illisible
        // chez lui, scellé pour sa nouvelle clé (perdu sans erreur). On la refait sur le paquet publié,
        // seulement s'il porte bien [peerIk].
        val known = if (refreshSession) crypto.peerIdentity(toUid) else null
        val stale = refreshSession && SessionPlan.mustRebuild(known, peerIk)
        if (stale) {
            // Lecture simple d'abord : ne consommer aucune prékey du contact si sa clé publiée n'est pas [peerIk].
            val published = transport.fetchIdentityKey(toUid) ?: throw IllegalStateException(Tr.s(R.string.cles_contact_introuvables))
            if (!MessageDigest.isEqual(published, peerIk)) throw IdentityMismatchException()
        }
        if (stale || !crypto.hasSession(toUid)) {
            val bundle = transport.fetchKeys(toUid) ?: throw IllegalStateException(Tr.s(R.string.cles_contact_introuvables))
            if (!MessageDigest.isEqual(bundle.identityKey, peerIk)) throw IdentityMismatchException()
            if (stale) crypto.trustPeerIdentity(toUid, peerIk) // ancienne session effacée, clé épinglée
            crypto.startSession(toUid, bundle)
        }
        val plain = json.encodeToString(SealedContent.serializer(), content.copy(ver = Fonctions.VERSION)).toByteArray()
        val signal = try {
            crypto.encrypt(toUid, plain)
        } finally {
            plain.fill(0)
        }
        val inner = EnvelopeCodec.encode(EnvelopeCodec.Inner(myUid(), myDevice(), signal.type, signal.body))
        val target = EnvelopeCodec.innerTarget(inner.size, overhead(peerIk), sizes)
        require(target > 0) { Tr.s(R.string.message_trop_long) }
        val envelope = crypto.sealTo(peerIk, EnvelopeCodec.padExact(inner, target))
        require(envelope.size in sizes) { "Taille d'enveloppe inattendue : ${envelope.size}" }
        envelope
    }

    /** Scelle et dépose dans la boîte du contact (clé d'accès [accessKey] exigée par les règles). */
    suspend fun sendContent(toUid: String, accessKey: ByteArray, content: SealedContent, peerIk: ByteArray, refreshSession: Boolean = false): Result<Sent> =
        runCatching {
            val envelope = seal(toUid, content, peerIk, refreshSession = refreshSession)
            val retractSecret = Ids.secret32()
            val retractHash = sha256(retractSecret)
            val messageId = transport.send(toUid, accessKey, envelope, retractHash).getOrThrow()
            // Copies pour ses appareils liés et les miens (même secret de retrait) ; un échec ici
            // n'annule pas l'envoi à l'appareil principal.
            runCatching { devices?.afterSend(toUid, accessKey, content, retractHash, messageId) }
            Sent(messageId, retractSecret)
        }

    /**
     * Chiffre [media] (AES-256-GCM, clé neuve, lié à l'identifiant du contenu), le dépose en morceaux
     * et renvoie le contenu complété (identifiant du blob, clé, nonce) — à sceller ensuite.
     */
    suspend fun attachMedia(content: SealedContent, media: ByteArray, readers: List<String>, onProgress: (Int, Int) -> Unit): SealedContent =
        withContext(Dispatchers.Default) {
            val sealed = MediaCipher.encrypt(media, content.id.toByteArray())
            try {
                val blobId = transport.uploadBlob(sealed.ciphertext, onProgress, readers).getOrThrow()
                content.copy(
                    blobId = blobId,
                    mediaKey = b64.encodeToString(sealed.key),
                    mediaNonce = b64.encodeToString(sealed.nonce),
                    size = media.size.toLong(),
                )
            } finally {
                sealed.wipeKey()
            }
        }

    /** Compatibilité : envoi en une étape (texte ou média). */
    suspend fun send(
        toUid: String,
        accessKey: ByteArray,
        peerIk: ByteArray,
        kind: String,
        text: String?,
        media: ByteArray?,
        mime: String?,
        mode: ReadMode,
    ): Result<Sent> = runCatching {
        var content = SealedContent(Ids.random(), kind, text, mime = mime, mode = mode.name, sentAt = System.currentTimeMillis())
        if (media != null) content = attachMedia(content, media, listOf(toUid)) { _, _ -> }
        sendContent(toUid, accessKey, content, peerIk).getOrThrow()
    }

    class Opened(val senderUid: String, val content: SealedContent, val senderIdentity: ByteArray?, val senderDevice: Int = 1)

    /**
     * Ouvre une enveloppe reçue (déchiffrement local uniquement) et AUTHENTIFIE l'expéditeur annoncé :
     *  - message d'ouverture de session (PreKey) : la clé d'identité qu'il porte doit être celle que le
     *    serveur publie pour cet uid (sinon usurpation : [RejectedException]) ; serveur injoignable :
     *    [UnverifiableException], rien n'est déchiffré (on réessaiera) ;
     *  - message de session : seule la session liée à la clé épinglée peut le déchiffrer.
     */
    suspend fun open(item: InboxItem): Result<Opened> = withContext(Dispatchers.Default) {
        runCatching {
            val padded = try {
                crypto.openSealed(item.envelope)
            } catch (e: Exception) {
                throw ForeignEnvelopeException(Tr.s(R.string.enveloppe_illisible))
            }
            val inner = try {
                EnvelopeCodec.decode(EnvelopeCodec.unpadExact(padded))
            } catch (e: Exception) {
                throw RejectedException(Tr.s(R.string.enveloppe_mal_formee))
            }
            if (!Regex("^[A-Za-z0-9]{6,128}$").matches(inner.senderUid) || inner.senderDevice !in 1..5 ||
                (inner.senderUid == myUid() && (inner.senderDevice == myDevice() || devices == null))
            ) {
                throw RejectedException(Tr.s(R.string.expediteur_invalide))
            }
            // Appareil lié (2 à 5) : il doit figurer dans la liste SIGNÉE du compte, avec la clé de la session.
            val listed: ByteArray? = if (inner.senderDevice == 1) {
                // Mon propre téléphone principal : jamais la clé que le serveur publie, qu'un voleur du mot de passe peut remplacer.
                if (inner.senderUid != myUid()) null
                else devices?.cleDuCompte() ?: throw RejectedException(Tr.s(R.string.expediteur_invalide))
            } else {
                val hooks = devices ?: throw RejectedException(Tr.s(R.string.appareils_lies_non_pris_charge))
                hooks.deviceIdentity(inner.senderUid, inner.senderDevice)
                    ?: throw RejectedException(Tr.s(R.string.appareil_absent_liste_signee_revoque))
            }
            if (inner.signalType == PREKEY_TYPE) {
                val claimed = try {
                    crypto.preKeyMessageIdentity(inner.body)
                } catch (e: Exception) {
                    throw RejectedException(Tr.s(R.string.message_ouverture_mal_forme))
                }
                val published = listed ?: transport.fetchIdentityKey(inner.senderUid)
                    ?: if (transport.compteSansCles(inner.senderUid)) throw RejectedException(Tr.s(R.string.expediteur_invalide))
                    else throw UnverifiableException(Tr.s(R.string.cle_expediteur_indisponible))
                if (!MessageDigest.isEqual(claimed, published)) throw RejectedException(Tr.s(R.string.usurpation_cle_differente_celle_publiee))
            } else if (listed != null) {
                val session = crypto.deviceIdentity(inner.senderUid, inner.senderDevice)
                if (session == null || !MessageDigest.isEqual(session, listed)) {
                    throw RejectedException(Tr.s(R.string.session_appareil_revoque_ou_remplace))
                }
            }
            val plain = try {
                crypto.decrypt(inner.senderUid, CryptoEngine.Envelope(inner.signalType, inner.body), inner.senderDevice)
            } catch (e: Exception) {
                throw RejectedException(Tr.s(R.string.dechiffrement_impossible_2))
            }
            val content = try {
                json.decodeFromString(SealedContent.serializer(), plain.toString(Charsets.UTF_8))
            } catch (e: Exception) {
                throw RejectedException(Tr.s(R.string.contenu_illisible))
            } finally {
                plain.fill(0)
            }
            Opened(inner.senderUid, content, crypto.peerIdentity(inner.senderUid), inner.senderDevice)
        }
    }

    /** Champs utiles d'une pièce jointe REÇUE, bornés ; null si elle est mal formée. */
    fun pieceJointe(c: SealedContent): SealedContent? {
        fun court(s: String?, max: Int) = s != null && s.length <= max
        if (!court(c.id, 64) || !court(c.blobId, 64) || !court(c.mediaKey, 64) || !court(c.mediaNonce, 32)) return null
        return SealedContent(
            id = c.id, kind = c.kind, blobId = c.blobId, mediaKey = c.mediaKey, mediaNonce = c.mediaNonce, mime = c.mime?.take(80),
            mode = ReadMode.fromKey(c.mode).name, sentAt = c.sentAt, name = c.name?.let { com.spiritua.tessera.security.InputRules.fileName(it) },
            size = c.size, seg = c.seg, durationMs = c.durationMs.coerceIn(0L, 86_400_000L), width = c.width.coerceIn(0, 16_384), height = c.height.coerceIn(0, 16_384),
        )
    }

    fun encodeContent(content: SealedContent): ByteArray = json.encodeToString(SealedContent.serializer(), content).toByteArray()

    fun decodeContent(bytes: ByteArray): SealedContent = json.decodeFromString(SealedContent.serializer(), bytes.toString(Charsets.UTF_8))

    /**
     * Vidéo : chiffrement AES-256-GCM PAR SEGMENTS (clé neuve, lié à l'identifiant du contenu), lu en
     * flux depuis [file] (fichier temporaire privé : c'est à l'appelant de l'effacer), puis dépôt en morceaux.
     */
    suspend fun attachVideo(content: SealedContent, file: java.io.File, readers: List<String>, onProgress: (Int, Int) -> Unit): SealedContent =
        withContext(Dispatchers.IO) {
            val size = file.length()
            require(size in 1..com.spiritua.tessera.media.VideoPrep.MAX_BYTES) { Tr.s(R.string.video_trop_lourde_16_mio) }
            val key = MediaCipher.newKey()
            val nonce = com.spiritua.tessera.crypto.SegmentedCipher.newNonce()
            try {
                val ct = file.inputStream().buffered(com.spiritua.tessera.crypto.SegmentedCipher.SEGMENT).use { input ->
                    com.spiritua.tessera.crypto.SegmentedCipher.encrypt(input, size, key, nonce, content.id.toByteArray())
                }
                val blobId = transport.uploadBlob(ct, onProgress, readers).getOrThrow()
                content.copy(
                    blobId = blobId,
                    mediaKey = b64.encodeToString(key),
                    mediaNonce = b64.encodeToString(nonce),
                    size = size,
                    seg = com.spiritua.tessera.crypto.SegmentedCipher.SEGMENT,
                )
            } finally {
                key.fill(0)
            }
        }

    /** Télécharge le chiffré d'une vidéo et l'ouvre pour une lecture déchiffrée à la volée (aucun clair entier). */
    suspend fun fetchVideo(content: SealedContent): Result<com.spiritua.tessera.media.SealedVideo> = withContext(Dispatchers.IO) {
        runCatching {
            require(content.kind == SealedContent.VIDEO && content.seg == com.spiritua.tessera.crypto.SegmentedCipher.SEGMENT) { "Format vidéo inconnu" }
            val bid = content.blobId ?: throw IllegalStateException("Pas de pièce jointe")
            val ct = transport.downloadBlob(bid).getOrThrow()
            val key = b64d.decode(content.mediaKey ?: throw IllegalStateException("Clé absente"))
            val nonce = b64d.decode(content.mediaNonce ?: throw IllegalStateException("Nonce absent"))
            try {
                com.spiritua.tessera.media.SealedVideo(
                    ct, content.size, key, nonce, content.id.toByteArray(),
                    content.durationMs, content.width, content.height,
                )
            } finally {
                key.fill(0)
            }
        }
    }

    /** Télécharge et déchiffre le blob d'un contenu (photo, vocal, fichier). */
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

    private companion object {
        /** CiphertextMessage.PREKEY_TYPE de libsignal. */
        const val PREKEY_TYPE = 3
    }
}
