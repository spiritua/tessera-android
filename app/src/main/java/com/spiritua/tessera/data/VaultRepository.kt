package com.spiritua.tessera.data

import com.spiritua.tessera.R
import com.spiritua.tessera.i18n.Tr
import android.os.SystemClock
import com.spiritua.tessera.crypto.MediaCipher
import com.spiritua.tessera.domain.Expiry
import com.spiritua.tessera.domain.LocalExpiry
import com.spiritua.tessera.domain.ReadMode
import com.spiritua.tessera.security.EncryptedFileStore
import com.spiritua.tessera.transport.Ids
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale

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
    /** Contact réel : [Contact.ACTIVE], [Contact.SENT] (demande envoyée) ou [Contact.RECEIVED]. */
    val status: String = Contact.ACTIVE,
    /** La clé d'identité du contact a changé : alerte, envoi bloqué jusqu'à confirmation. */
    val keyChanged: Boolean = false,
)

/**
 * Contact réel (mode serveur), chiffré au repos. Épinglé par uid et clé d'identité, jamais par pseudo
 * (un pseudo libéré peut être repris par quelqu'un d'autre).
 */
@Serializable
data class Contact(
    val uid: String,
    val handle: String,
    /** Clé d'identité épinglée (base64, 33 octets). */
    val ik: String,
    /** SA clé d'accès de boîte (base64, 32 octets), nécessaire pour lui écrire ; null tant qu'il n'a pas accepté. */
    val ak: String? = null,
    val status: String = ACTIVE,
    /** Vérifié en face à face (QR) ou par numéro de sécurité comparé. */
    val verified: Boolean = false,
    val keyChanged: Boolean = false,
    val muted: Boolean = false,
    val blocked: Boolean = false,
    val addedAt: Long = 0L,
    /** Ajouté parce qu'il a scanné MON QR (pas encore accepté de mon côté). */
    val viaQr: Boolean = false,
    /** Son image de profil (code « animal-tenue »), reçue scellée ; null = son initiale. */
    val animal: String? = null,
    /** Mon image de profil telle que ce contact l'a reçue ; null = jamais envoyée. */
    val animalEnvoye: String? = null,
    /** Ce contact a reçu ma demande « envoie-moi aussi ton image » (0 : pas encore). */
    val animalDemande: Int = 0,
    /** « En train d'écrire » (messaging/Frappe) : clé remise à ce contact, et clé qu'il m'a remise (base64) ; null = réglage éteint. */
    val frappeMoi: String? = null,
    val frappeLui: String? = null,
    /** Contact revenu d'une sauvegarde chiffrée : [A_RENOUER] puis [RENOUE] ; [PAS_RESTAURE] sinon. */
    val restauration: Int = PAS_RESTAURE,
    /** Plus haute version des fonctions que son téléphone a annoncée (messaging/Fonctions) ; 0 = aucune. */
    val fonctions: Int = 0,
) {
    companion object {
        const val PAS_RESTAURE = 0
        /** Aucune demande n'est encore repartie vers lui. */
        const val A_RENOUER = 1
        /** Nouvelle demande envoyée, en attente de sa réponse. */
        const val RENOUE = 2
        const val ACTIVE = "active"
        const val SENT = "sent"
        const val RECEIVED = "received"
    }
}

enum class Kind { TEXT, IMAGE, VOICE, FILE, VIDEO }

/** Texte ordinaire, autocollant ou position (messaging/TexteForme.kt). */
enum class Forme { TEXTE, AUTOCOLLANT, POSITION }

/** État d'un retrait demandé par l'expéditeur. */
object Retract {
    const val NONE = 0
    const val PENDING = 1
    const val DONE = 2
    const val REFUSED = 3
}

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
    /** Identifiant du document serveur (ma boîte si reçu, la sienne si envoyé). */
    val serverId: String? = null,
    /** Secret de retrait (envoyé seulement), prouvé au serveur par SHA-256. */
    val retractSecret: ByteArray? = null,
    val retractState: Int = Retract.NONE,
    /** Vrai si [media] contient la description d'une pièce jointe (blob serveur) et non le contenu lui-même. */
    val remote: Boolean = false,
    val fileName: String? = null,
    val mime: String? = null,
    val size: Long = 0L,
    /** Engagement d'expéditeur vérifié à la réception (JSON de Franking.Tag), preuve pour un signalement (AUD-10). */
    val franking: String? = null,
    /** Réponse à ce message (identifiant serveur) : le texte cité n'est jamais recopié, il s'efface avec l'original. */
    val reponseA: String? = null,
    /** Réactions (code d'emoji maison) : la mienne, celle du proche. */
    val maReaction: String? = null,
    val saReaction: String? = null,
    /** Ce que le texte représente (Kind.TEXT seulement) ; les anciennes versions voient un texte lisible. */
    val forme: Forme = Forme.TEXTE,
    /** Nombre de modifications : > 0 = mention « modifié ». Un écran qui garde le texte ouvert doit le relire si elle change. */
    val revision: Int = 0,
    /** Le texte a changé après que le destinataire l'a ouvert (à dire à l'écran). */
    val modifieApresLecture: Boolean = false,
    /** Dernière version que J'AI ouverte (message reçu) ; null : inconnue, [opened] fait alors foi. */
    val revisionLue: Int? = null,
    /** Message reçu : versions que j'avais lues avant que leur auteur les remplace. Jamais affichées, seulement joignables à un signalement. */
    val versionsLues: List<VersionLue> = emptyList(),
    /** Message transféré avec l'accord de son auteur : mention écrite par CE téléphone après vérification, montrée hors de la bulle. */
    val partage: String? = null,
) {
    /** La version actuelle a déjà été ouverte sur ce téléphone. */
    val versionActuelleLue: Boolean get() = opened && (revisionLue ?: revision) >= revision
}

/**
 * Version d'un message reçu, lue puis remplacée par son auteur. Elle reste scellée avec l'engagement de l'expéditeur
 * ([franking]) et disparaît en même temps que le message (24 h), docs/SECURITE.md § 22.1.
 */
class VersionLue(val revision: Int, val media: SealedMedia, val franking: String?)

/** Contenu chiffré AES-256-GCM (clé propre au message) : texte, image JPEG, PCM, ou description de pièce jointe. */
class SealedMedia(val ciphertext: ByteArray, private val key: ByteArray, private val nonce: ByteArray, private val aad: ByteArray) {
    fun open(): ByteArray = MediaCipher.decrypt(ciphertext, key, nonce, aad)
    fun destroy() = key.fill(0)

    internal fun exportKey(): ByteArray = key.copyOf()
    internal fun exportNonce(): ByteArray = nonce.copyOf()
    internal fun exportAad(): ByteArray = aad.copyOf()

    companion object {
        fun seal(plain: ByteArray, id: String): SealedMedia {
            val s = MediaCipher.encrypt(plain, id.toByteArray())
            return SealedMedia(s.ciphertext, s.key, s.nonce, id.toByteArray())
        }
    }
}

data class ShareRequest(val id: String, val from: String, val what: String, val to: String)
data class GrantLog(val title: String, val detail: String, val color: Long)

/** Forme persistée d'un message (magasin chiffré par la clé matérielle). */
@Serializable
private data class StoredMessage(
    val id: String,
    val linkId: String,
    val fromMe: Boolean,
    val kind: String,
    val mode: String,
    val sentAt: Long,
    val receivedWall: Long,
    val receivedElapsed: Long,
    val opened: Boolean = false,
    val openedByPeer: Boolean = false,
    val retracted: Boolean = false,
    val ct: String? = null,
    val key: String? = null,
    val nonce: String? = null,
    val aad: String? = null,
    val serverId: String? = null,
    val retractSecret: String? = null,
    val retractState: Int = Retract.NONE,
    val remote: Boolean = false,
    val fileName: String? = null,
    val mime: String? = null,
    val size: Long = 0L,
    val franking: String? = null,
    /** Réponse à ce message (identifiant serveur) : le texte cité n'est jamais recopié, il s'efface avec l'original. */
    val reponseA: String? = null,
    /** Réactions (code d'emoji maison) : la mienne, celle du proche. */
    val maReaction: String? = null,
    val saReaction: String? = null,
    val forme: String = Forme.TEXTE.name,
    val revision: Int = 0,
    val modifieApresLecture: Boolean = false,
    val revisionLue: Int? = null,
    val versionsLues: List<StoredVersion> = emptyList(),
    val partage: String? = null,
)

@Serializable
private data class StoredVersion(val revision: Int, val ct: String, val key: String, val nonce: String, val aad: String, val franking: String? = null)

/** Modification arrivée avant le message qu'elle vise (chiffrée au repos, 24 h au plus). */
@Serializable
data class ModifEnAttente(
    val cible: String, val lien: String, val deMoi: Boolean, val rev: Int, val texte: String, val at: Long, val franking: String? = null,
)

/**
 * État local du coffre.
 *  - [store] null : mode démo hors ligne (données de démonstration, réellement chiffrées en mémoire) ;
 *  - [store] présent : vrais contacts et vrais messages, persistés chiffrés (Keystore), effacés après 24 h.
 */
class VaultRepository(private val store: EncryptedFileStore? = null) {
    val demo: Boolean get() = store == null
    private val now get() = System.currentTimeMillis()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val b64 = Base64.getEncoder()
    private val b64d = Base64.getDecoder()
    private val lock = Any()

    private fun expiryFor(sentAt: Long) = LocalExpiry(sentAt, System.currentTimeMillis(), SystemClock.elapsedRealtime())

    private val _links = MutableStateFlow(
        if (store == null) {
            listOf(
                Link("lea", "Léa", 0xFF2ED3A0, Tr.s(R.string.image_scellee_maintenir_pour_ouvrir), "21:42", 2),
                Link("marc", "Marc", 0xFF5FE3B8, Tr.s(R.string.lu_rebrouille_il_y_3), "19:08", 0),
                Link("sami", "Sami", 0xFF4C8BD6, Tr.s(R.string.video_scellee_12), Tr.s(R.string.hier), 1, verified = false),
            )
        } else {
            emptyList()
        },
    )
    val links: StateFlow<List<Link>> = _links.asStateFlow()

    private val _contacts = MutableStateFlow<List<Contact>>(emptyList())
    val contacts: StateFlow<List<Contact>> = _contacts.asStateFlow()

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    private val _requests = MutableStateFlow(
        if (store == null) listOf(ShareRequest("r1", "Marc", Tr.s(R.string.photo_19_dec), "Sami")) else emptyList(),
    )
    val requests: StateFlow<List<ShareRequest>> = _requests.asStateFlow()

    private val _logs = MutableStateFlow(
        if (store == null) {
            listOf(
                GrantLog(Tr.s(R.string.lea_transfere_video_ines), Tr.s(R.string.autorise_par_toi_hier_18), 0xFF5FE3B8),
                GrantLog(Tr.s(R.string.sami_voulait_partager_texte), Tr.s(R.string.refuse_par_toi_17_dec), 0xFF2ED3A0),
                GrantLog(Tr.s(R.string.tu_as_demande_lea_partager), Tr.s(R.string.attente_lea), 0xFFA4ABA7),
            )
        } else {
            emptyList()
        },
    )
    val logs: StateFlow<List<GrantLog>> = _logs.asStateFlow()

    /** Pièces posées de la fresque (Mosaïque du lien), sur 120. */
    private val _mosaicPlaced = MutableStateFlow(if (store == null) 82 else 0)
    val mosaicPlaced: StateFlow<Int> = _mosaicPlaced.asStateFlow()

    private var seeded = false

    /**
     * Vrai une fois le magasin lu. Faux si le coffre local était verrouillé (couche 2 sans clé, AUD-04) :
     * rien n'est alors affiché ni purgé, et [ensureLoaded] relit tout au déverrouillage.
     */
    @Volatile private var loadedOk = false

    init {
        if (store != null) load()
    }

    /** Relit le magasin s'il n'a pas pu l'être (appelé au déverrouillage du coffre local). */
    fun ensureLoaded() {
        if (store != null && !loadedOk) synchronized(lock) { if (!loadedOk) load() }
    }

    // ================================================================== Persistance (mode réel)

    private fun load() {
        val s = store ?: return
        try {
            s.keys(K_CONTACT)
        } catch (e: com.spiritua.tessera.security.VaultLockedException) {
            return // coffre verrouillé : relu par ensureLoaded()
        }
        loadedOk = true
        runCatching {
            _contacts.value = s.keys(K_CONTACT).mapNotNull { k ->
                s.getString(k)?.let { runCatching { json.decodeFromString(Contact.serializer(), it) }.getOrNull() }
            }.sortedBy { it.addedAt }
            _messages.value = s.keys(K_MESSAGE).mapNotNull { k ->
                s.getString(k)?.let { runCatching { fromStored(json.decodeFromString(StoredMessage.serializer(), it)) }.getOrNull() }
            }.sortedBy { it.sentAt }
        }
        purgeExpired()
        refreshLinks()
    }

    private fun toStored(m: ChatMessage) = StoredMessage(
        id = m.id, linkId = m.linkId, fromMe = m.fromMe, kind = m.kind.name, mode = m.mode.name,
        sentAt = m.sentAt, receivedWall = m.expiry.receivedWall, receivedElapsed = m.expiry.receivedElapsed,
        opened = m.opened, openedByPeer = m.openedByPeer, retracted = m.retracted,
        ct = m.media?.let { b64.encodeToString(it.ciphertext) },
        key = m.media?.let { b64.encodeToString(it.exportKey()) },
        nonce = m.media?.let { b64.encodeToString(it.exportNonce()) },
        aad = m.media?.let { b64.encodeToString(it.exportAad()) },
        serverId = m.serverId,
        retractSecret = m.retractSecret?.let { b64.encodeToString(it) },
        retractState = m.retractState, remote = m.remote, fileName = m.fileName, mime = m.mime, size = m.size, franking = m.franking, reponseA = m.reponseA, maReaction = m.maReaction, saReaction = m.saReaction,
        forme = m.forme.name, revision = m.revision, modifieApresLecture = m.modifieApresLecture, revisionLue = m.revisionLue, partage = m.partage,
        versionsLues = m.versionsLues.map { v ->
            StoredVersion(
                v.revision, b64.encodeToString(v.media.ciphertext), b64.encodeToString(v.media.exportKey()),
                b64.encodeToString(v.media.exportNonce()), b64.encodeToString(v.media.exportAad()), v.franking,
            )
        },
    )

    private fun fromStored(s: StoredMessage): ChatMessage {
        val media = if (s.ct != null && s.key != null && s.nonce != null && s.aad != null) {
            SealedMedia(b64d.decode(s.ct), b64d.decode(s.key), b64d.decode(s.nonce), b64d.decode(s.aad))
        } else {
            null
        }
        return ChatMessage(
            id = s.id, linkId = s.linkId, fromMe = s.fromMe,
            kind = runCatching { Kind.valueOf(s.kind) }.getOrDefault(Kind.TEXT),
            mode = ReadMode.fromKey(s.mode), sentAt = s.sentAt,
            expiry = LocalExpiry(s.sentAt, s.receivedWall, s.receivedElapsed),
            opened = s.opened, openedByPeer = s.openedByPeer, retracted = s.retracted, media = media,
            serverId = s.serverId, retractSecret = s.retractSecret?.let { b64d.decode(it) },
            retractState = s.retractState, remote = s.remote, fileName = s.fileName, mime = s.mime, size = s.size, franking = s.franking, reponseA = s.reponseA, maReaction = s.maReaction, saReaction = s.saReaction,
            forme = runCatching { Forme.valueOf(s.forme) }.getOrDefault(Forme.TEXTE),
            revision = s.revision, modifieApresLecture = s.modifieApresLecture, revisionLue = s.revisionLue, partage = s.partage,
            versionsLues = s.versionsLues.map { v ->
                VersionLue(v.revision, SealedMedia(b64d.decode(v.ct), b64d.decode(v.key), b64d.decode(v.nonce), b64d.decode(v.aad)), v.franking)
            },
        )
    }

    private fun persist(m: ChatMessage) {
        store?.putString(K_MESSAGE + m.id, json.encodeToString(StoredMessage.serializer(), toStored(m)))
    }

    private fun persist(c: Contact) {
        store?.putString(K_CONTACT + c.uid, json.encodeToString(Contact.serializer(), c))
    }

    // ================================================================== Contacts (mode réel)

    fun contact(uid: String): Contact? = _contacts.value.firstOrNull { it.uid == uid }

    fun upsertContact(c: Contact) {
        synchronized(lock) {
            persist(c)
            _contacts.value = _contacts.value.filterNot { it.uid == c.uid } + c
        }
        refreshLinks()
    }

    fun updateContact(uid: String, transform: (Contact) -> Contact) {
        synchronized(lock) {
            val cur = contact(uid) ?: return
            val next = transform(cur)
            persist(next)
            _contacts.value = _contacts.value.map { if (it.uid == uid) next else it }
        }
        refreshLinks()
    }

    fun removeContact(uid: String) {
        synchronized(lock) {
            store?.remove(K_CONTACT + uid)
            _contacts.value = _contacts.value.filterNot { it.uid == uid }
        }
        refreshLinks()
    }

    /** Éléments serveur déjà traités (une enveloppe Signal ne se déchiffre qu'une fois). */
    fun isProcessed(serverId: String): Boolean = store?.contains(K_SEEN + serverId) == true

    fun markProcessed(serverId: String) {
        store?.putString(K_SEEN + serverId, now.toString())
    }

    /** Recalcule la liste « Tes liens » à partir des contacts et des messages. */
    fun refreshLinks() {
        if (store == null) return
        val msgs = _messages.value
        val fmt = SimpleDateFormat("HH:mm", Locale.FRANCE)
        _links.value = _contacts.value.filter { it.status != Contact.RECEIVED }.map { c ->
            val mine = msgs.filter { it.linkId == c.uid }
            val last = mine.maxByOrNull { it.sentAt }
            val unread = mine.count { !it.fromMe && !it.opened && !it.retracted }
            val state = when {
                c.keyChanged -> Tr.s(R.string.cle_securite_changee_confirmer)
                c.status == Contact.SENT -> Tr.s(R.string.demande_envoyee_attente)
                unread > 0 -> Tr.p(R.plurals.unread_sealed_hold, unread, unread)
                last == null -> if (c.verified) Tr.s(R.string.lien_verifie_aucun_message) else Tr.s(R.string.aucun_message)
                last.fromMe -> if (last.openedByPeer) Tr.s(R.string.read_status_read) else Tr.s(R.string.envoye_scelle)
                else -> Tr.s(R.string.lu_rebrouille)
            }
            Link(
                id = c.uid, name = c.handle, color = colorFor(c.uid), state = state,
                time = last?.let { fmt.format(Date(it.sentAt)) } ?: "",
                badge = unread, verified = c.verified, muted = c.muted, blocked = c.blocked,
                status = c.status, keyChanged = c.keyChanged,
            )
        }
    }

    private fun colorFor(uid: String): Long {
        val pal = longArrayOf(0xFF2ED3A0, 0xFF5FE3B8, 0xFF4C8BD6, 0xFFD8BE7A, 0xFF9C8CE0)
        return pal[(uid.hashCode() and 0x7fffffff) % pal.size]
    }

    // ================================================================== Messages

    /** Crée les messages de démo (photo et vocal chiffrés) au premier affichage — mode démo uniquement. */
    @Synchronized
    fun seedDemo() {
        if (seeded || store != null) return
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
        add(false, Kind.TEXT, ReadMode.MURMURE, 75 * 60_000L, Tr.s(R.string.on_se_retrouve_21_h).toByteArray(), opened = true)
        add(false, Kind.IMAGE, ReadMode.SOUFFLE, 62 * 60_000L, img)
        add(false, Kind.TEXT, ReadMode.MURMURE, 61 * 60_000L, Tr.s(R.string.regarde_maree_elle_monte_vite).toByteArray())
        add(false, Kind.VOICE, ReadMode.MURMURE, 40 * 60_000L, voice)
        add(true, Kind.TEXT, ReadMode.MURMURE, 78_000L, Tr.s(R.string.j_arrive_garde_moi_place).toByteArray())
        _messages.value = list
    }

    fun conversation(linkId: String): List<ChatMessage> = _messages.value.filter { it.linkId == linkId }

    fun message(id: String): ChatMessage? = _messages.value.firstOrNull { it.id == id }

    fun messageByServerId(serverId: String): ChatMessage? = _messages.value.firstOrNull { it.serverId == serverId }

    /** Ajoute un vrai message (reçu ou envoyé) ; horodatage local de réception pour l'effacement à 24 h. */
    fun addMessage(m: ChatMessage) {
        synchronized(lock) {
            if (_messages.value.any { it.id == m.id }) return
            persist(m)
            _messages.value = (_messages.value + m).sortedBy { it.sentAt }
            if (m.fromMe) _mosaicPlaced.value = (_mosaicPlaced.value + 1).coerceAtMost(120)
        }
        refreshLinks()
    }

    fun newExpiry(serverSentAt: Long): LocalExpiry = expiryFor(serverSentAt)

    fun updateMessage(id: String, transform: (ChatMessage) -> ChatMessage) {
        synchronized(lock) {
            val cur = message(id) ?: return
            val next = transform(cur)
            persist(next)
            _messages.value = _messages.value.map { if (it.id == id) next else it }
        }
        refreshLinks()
    }

    /**
     * Remplace le texte d'un message. L'ancien est effacé (magasin réécrit, clé détruite), sauf si je l'avais reçu ET lu :
     * il passe alors dans [ChatMessage.versionsLues], pour un signalement seulement. Un Éclair n'est jamais gardé (une
     * seule vue). Faux si le message a été retiré ou consommé, n'est pas un texte ordinaire, ou porte déjà cette version.
     */
    fun remplacerTexte(id: String, rev: Int, texte: String, franking: String? = null): Boolean {
        var ancien: SealedMedia? = null
        var remplace = false
        val octets = texte.toByteArray()
        val neuf = try { SealedMedia.seal(octets, id) } finally { octets.fill(0) }
        updateMessage(id) { m ->
            if (m.retracted || m.media == null || m.kind != Kind.TEXT || m.forme != Forme.TEXTE || m.partage != null || rev <= m.revision) return@updateMessage m
            remplace = true
            val garder = !m.fromMe && !m.mode.singleView && m.versionActuelleLue
            if (!garder) ancien = m.media
            m.copy(
                versionsLues = if (garder) m.versionsLues + VersionLue(m.revision, m.media, m.franking) else m.versionsLues,
                // Fige « lue jusqu'à cette version » avant que [revision] n'avance.
                revisionLue = m.revisionLue ?: m.revision.takeIf { m.opened },
                media = neuf, revision = rev, franking = franking,
                modifieApresLecture = m.modifieApresLecture || (if (m.fromMe) m.openedByPeer else m.opened),
            )
        }
        ancien?.destroy()
        return remplace
    }

    private fun cleModif(cible: String, lien: String, deMoi: Boolean) = "$K_MODIF$cible/${if (deMoi) "m" else "l"}/$lien"

    /** Garde la version la plus récente d'une modification arrivée avant son message ([MODIFS_MAX] messages au plus). */
    fun garderModif(e: ModifEnAttente) {
        val s = store ?: return
        synchronized(lock) {
            val k = cleModif(e.cible, e.lien, e.deMoi)
            val connue = lireModif(k)
            if (connue != null && connue.rev >= e.rev) return
            if (connue == null && s.keys(K_MODIF).size >= MODIFS_MAX) return
            s.putString(k, json.encodeToString(ModifEnAttente.serializer(), e))
        }
    }

    private fun lireModif(cle: String): ModifEnAttente? =
        store?.getString(cle)?.let { runCatching { json.decodeFromString(ModifEnAttente.serializer(), it) }.getOrNull() }

    /** Modification en attente pour ce message (rendue une seule fois). */
    fun prendreModif(cible: String, lien: String, deMoi: Boolean): ModifEnAttente? = synchronized(lock) {
        val k = cleModif(cible, lien, deMoi)
        lireModif(k)?.also { store?.remove(k) }
    }

    /** Message retiré : aucune modification en attente ne doit lui survivre. */
    fun oublierModifs(cible: String) {
        store?.let { s -> s.keys("$K_MODIF$cible/").forEach { s.remove(it) } }
    }

    /** Envoi local (mode démo uniquement : en mode réel, voir Messenger.sendText). */
    fun sendText(linkId: String, text: String, mode: ReadMode) {
        val id = Ids.random()
        val t = now
        _messages.value = _messages.value + ChatMessage(
            id, linkId, true, Kind.TEXT, mode, t, expiryFor(t), media = SealedMedia.seal(text.toByteArray(), id),
        )
        _mosaicPlaced.value = (_mosaicPlaced.value + 1).coerceAtMost(120)
    }

    fun markOpened(id: String) = updateMessage(id) { it.copy(opened = true, revisionLue = it.revision) }

    /** Éclair : après l'unique vue, la clé du contenu est détruite (plus rien à rouvrir). */
    fun consumeSingleView(id: String) = updateMessage(id) { it.media?.destroy(); it.copy(opened = true, media = null) }

    /** Retrait local après accord (signé) du téléphone destinataire : clé détruite, pièces effacées. */
    fun retract(id: String) = updateMessage(id) {
        it.media?.destroy()
        it.versionsLues.forEach { v -> v.media.destroy() }
        it.copy(retracted = true, media = null, versionsLues = emptyList(), retractState = if (it.fromMe) Retract.DONE else it.retractState, retractSecret = null)
    }

    fun answerRequest(id: String, accepted: Boolean) {
        val req = _requests.value.firstOrNull { it.id == id } ?: return
        _requests.value = _requests.value.filterNot { it.id == id }
        _logs.value = listOf(
            GrantLog(
                if (accepted) Tr.s(R.string.peut_transferer_fois_2, req.from, req.to) else Tr.s(R.string.voulait_partager, req.from, req.what),
                if (accepted) Tr.s(R.string.autorise_par_toi_instant_valable) else Tr.s(R.string.refuse_par_toi_instant),
                if (accepted) 0xFF5FE3B8 else 0xFF2ED3A0,
            ),
        ) + _logs.value
    }

    fun setMuted(linkId: String, muted: Boolean) {
        if (store != null) {
            updateContact(linkId) { it.copy(muted = muted) }
            return
        }
        _links.value = _links.value.map { if (it.id == linkId) it.copy(muted = muted) else it }
    }

    fun block(linkId: String) {
        if (store != null) {
            updateContact(linkId) { it.copy(blocked = true) }
            return
        }
        _links.value = _links.value.map { if (it.id == linkId) it.copy(blocked = true) else it }
    }

    /** Rebrouillage général (verrouillage de session) + purge 24 h. */
    fun relockAll() = purgeExpired()

    /** Efface du téléphone tout contenu de plus de 24 h (horloge monotone, voir LocalExpiry). */
    fun purgeExpired() {
        if (store != null && !loadedOk) return // coffre verrouillé : purge au déverrouillage (ensureLoaded)
        val nowElapsed = SystemClock.elapsedRealtime()
        val wall = System.currentTimeMillis()
        val gone: List<ChatMessage>
        synchronized(lock) {
            val (g, kept) = _messages.value.partition { it.expiry.isExpiredAfterReboot(nowElapsed, wall) }
            gone = g
            if (gone.isNotEmpty()) _messages.value = kept
        }
        gone.forEach { m ->
            m.media?.destroy()
            m.versionsLues.forEach { it.media.destroy() }
            store?.remove(K_MESSAGE + m.id)
        }
        // Marques « déjà traité » : inutiles après 25 h (le serveur refuse la lecture après 24 h).
        store?.let { s ->
            s.keys(K_SEEN).forEach { k ->
                val at = s.getString(k)?.toLongOrNull() ?: 0L
                if (wall - at > Expiry.LIFETIME_MS + 3_600_000L || at - wall > Expiry.LIFETIME_MS) s.remove(k)
            }
        }
        store?.let { s ->
            s.keys(K_MODIF).forEach { k -> if (lireModif(k)?.let { !Expiry.isExpired(it.at, wall) } != true) s.remove(k) }
        }
        if (gone.isNotEmpty()) refreshLinks()
    }

    /** Efface tout (déconnexion). */
    fun wipe() {
        synchronized(lock) {
            _messages.value.forEach { m -> m.media?.destroy(); m.versionsLues.forEach { it.media.destroy() } }
            _messages.value = emptyList()
            _contacts.value = emptyList()
            store?.wipe()
        }
        refreshLinks()
    }

    private companion object {
        const val K_CONTACT = "c."
        const val K_MESSAGE = "m."
        const val K_SEEN = "s."
        const val K_MODIF = "e."
        const val MODIFS_MAX = 50
    }
}
