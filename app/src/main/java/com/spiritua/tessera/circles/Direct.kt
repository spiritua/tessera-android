package com.spiritua.tessera.circles

import com.spiritua.tessera.R
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.crypto.CryptoEngine
import com.spiritua.tessera.data.Contact
import com.spiritua.tessera.data.VaultRepository
import com.spiritua.tessera.messaging.IdentityMismatchException
import com.spiritua.tessera.messaging.MessageService
import com.spiritua.tessera.messaging.Messenger
import com.spiritua.tessera.messaging.SealedContent
import com.spiritua.tessera.security.AccountStore
import com.spiritua.tessera.transport.Ids
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.Base64

/** Types de contenus scellés propres aux Cercles, défis et partages (champ SealedContent.kind). */
object Kinds {
    // Boîte aux lettres (entre contacts)
    const val CHALLENGE = "chal"
    const val CHALLENGE_RESULT = "chal_res"
    const val CIRCLE_INVITE = "c_inv"
    const val SHARE_ASK = "share_ask"
    const val SHARE_OK = "share_ok"
    const val SHARE_NO = "share_no"
    const val FORWARD = "fwd"

    // Messages de Cercle (un exemplaire par membre)
    const val C_TEXT = "c_text"
    const val C_JOIN = "c_join"
    const val C_ROSTER = "c_roster"
    /** Pièce jointe (type réel dans Ext.media), sondage, vote, clôture. Types inconnus d'un ancien client : ignorés. */
    const val C_MEDIA = "c_media"
    const val C_POLL = "c_poll"
    const val C_VOTE = "c_vote"
    const val C_CLOSE = "c_close"
    /** Signal d'appel de groupe (Ext.appel, calls/GroupeSignal.kt) : éphémère, jamais affiché ni gardé. */
    const val C_APPEL = "c_appel"
    /** Modification d'un message texte par son auteur. */
    const val C_EDIT = "c_edit"
    const val V_SHARE = "v_share"
    const val V_ASK = "v_ask"

    // Part de coffre (scellée pour le seul demandeur)
    const val V_PART = "v_part"
}

@Serializable
data class RosterEntry(val uid: String, val handle: String)

/** Autorisation de partage telle qu'elle voyage (signée XEdDSA par l'auteur). */
@Serializable
data class GrantWire(
    val id: String, val a: String, val b: String, val c: String,
    val fp: String, val issuedAt: Long, val expiresAt: Long, val sig: String,
)

/** Charge utile JSON (SealedContent.ext) : un seul format, champs selon le type. */
@Serializable
data class Ext(
    // Cercles
    val cid: String? = null,
    val name: String? = null,
    val roster: List<RosterEntry>? = null,
    val text: String? = null,
    // Coffres
    val vid: String? = null,
    val oid: String? = null,
    val k: Int? = null,
    val x: Int? = null,
    val share: String? = null,
    val commits: List<String>? = null,
    val members: List<String>? = null,
    val title: String? = null,
    // Défis
    val pieces: Int? = null,
    val rotate: Boolean? = null,
    val ref: String? = null,
    val timeMs: Long? = null,
    // Partage
    val ask: String? = null,
    val mid: String? = null,
    val to: String? = null,
    val toHandle: String? = null,
    val grant: GrantWire? = null,
    val inner: String? = null,
    val author: String? = null,
    val authorHandle: String? = null,
    val kindName: String? = null,
    /** Image de profil de l'expéditeur (code « animal-tenue »), pour les membres qui ne sont pas ses contacts. */
    val animal: String? = null,
    // Composition signée du Cercle (AUD-03), jointe aux invitations et à chaque message de Cercle
    val sr: String? = null,
    val ss: String? = null,
    // Contenus de Cercle (CircleContents.kt) : type de pièce jointe, sondage (question = text), vote, mentions (uid)
    val media: String? = null,
    val options: List<String>? = null,
    val poll: String? = null,
    val choice: Int? = null,
    val mentions: List<String>? = null,
    /** Signal d'appel de groupe ; [cid] y est obligatoire et vérifié. */
    val appel: com.spiritua.tessera.calls.GroupeWire? = null,
    // Modification (mid = message visé) : version du texte ; autocollant : code répété en dernière ligne du texte
    val rev: Int? = null,
    val stk: String? = null,
)

/** Contenu du coffre (chiffré par la clé du coffre, jamais en clair sur le serveur). */
@Serializable
data class VaultPlain(val title: String, val text: String)

/** Envoi et lecture des contenus « circles » entre contacts (boîte aux lettres scellée). */
class Direct(
    val crypto: CryptoEngine,
    val messages: MessageService,
    private val messenger: () -> Messenger,
    val vault: VaultRepository,
    private val account: AccountStore,
) {
    val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    val b64: Base64.Encoder = Base64.getEncoder()
    val b64d: Base64.Decoder = Base64.getDecoder()

    /**
     * Raison du refus sur un appareil lié (null = autorisé). Défis, Cercles et partages ne sont
     * adressés qu'à l'appareil principal du compte (docs/SECURITE.md § 13.5) ; branché par AppContainer.
     */
    @Volatile var blocked: () -> String? = { null }

    /** Lève une erreur lisible si ce téléphone ne peut pas utiliser les Cercles, défis et partages. */
    fun guard() {
        blocked()?.let { throw IllegalStateException(it) }
    }

    fun me(): String = account.state.value.uid
    fun myHandle(): String = account.state.value.handle
    fun myAnimal(): String = account.state.value.animal

    fun ext(c: SealedContent): Ext? = c.ext?.let { runCatching { json.decodeFromString(Ext.serializer(), it) }.getOrNull() }

    fun content(kind: String, ext: Ext, base: SealedContent? = null): SealedContent =
        (base ?: SealedContent(Ids.random(), kind, sentAt = System.currentTimeMillis()))
            .copy(kind = kind, ext = json.encodeToString(Ext.serializer(), ext))

    /** Contact actif, non bloqué, clé épinglée identique à la clé publiée : sinon refus. */
    suspend fun ready(uid: String): Pair<Contact, ByteArray> {
        guard()
        val c = vault.contact(uid) ?: throw IllegalStateException(Tr.s(R.string.contact_inconnu))
        if (c.blocked) throw IllegalStateException(Tr.s(R.string.contact_bloque_2))
        if (c.status != Contact.ACTIVE) throw IllegalStateException(Tr.s(R.string.pas_encore_accepte, c.handle))
        val ak = c.ak?.let { b64d.decode(it) } ?: throw IllegalStateException(Tr.s(R.string.cle_acces_inconnue))
        if (!messenger().checkIdentity(uid)) throw IdentityMismatchException()
        return c to ak
    }

    /** Contact actif et non bloqué (pour accepter un contenu reçu). */
    fun isActiveContact(uid: String): Boolean = vault.contact(uid)?.let { it.status == Contact.ACTIVE && !it.blocked } == true

    suspend fun send(uid: String, content: SealedContent): Result<MessageService.Sent> = runCatching {
        val (c, ak) = ready(uid)
        messages.sendContent(uid, ak, content, b64d.decode(c.ik)).getOrThrow()
    }

    suspend fun send(uid: String, kind: String, ext: Ext): Result<MessageService.Sent> = send(uid, content(kind, ext))

    fun handleOf(uid: String): String = vault.contact(uid)?.handle?.let { "@$it" } ?: Tr.s(R.string.membre)
}
