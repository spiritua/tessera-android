package com.spiritua.tessera.moderation

import com.spiritua.tessera.R
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.data.ChatMessage
import com.spiritua.tessera.data.Kind
import com.spiritua.tessera.data.VaultRepository
import com.spiritua.tessera.data.VersionLue
import com.spiritua.tessera.messaging.Messenger
import com.spiritua.tessera.security.AccountStore
import com.spiritua.tessera.transport.Schema
import com.spiritua.tessera.transport.Transport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.Base64

/** Un message joint comme preuve (déchiffré sur le téléphone du signaleur, puis rescellé). */
@Serializable
data class EvidenceMessage(
    val id: String,
    val sentAt: Long,
    val kind: String,
    val mode: String,
    val text: String? = null,
    val name: String? = null,
    val mime: String? = null,
    val size: Long = 0,
    /** Pièce jointe en base64, si elle tient dans la taille maximale ; sinon [note] explique pourquoi. */
    val media: String? = null,
    val note: String? = null,
    /**
     * Engagement d'expéditeur (AUD-10, [Franking]) : JSON {cid, at, fk, sig}. Les modérateurs vérifient
     * la signature avec [Evidence.targetIdentity] : sans lui, le message n'est qu'une déclaration du signaleur.
     */
    val franking: String? = null,
    /** Vérifié sur le téléphone du signaleur (indicatif : les modérateurs revérifient). */
    val frankingChecked: Boolean = false,
)

/** Contenu rescellé pour la modération (lisible uniquement avec la clé privée hors ligne). */
@Serializable
data class Evidence(
    val v: Int = 1,
    val reporter: String,
    val reporterHandle: String,
    val target: String,
    val targetHandle: String,
    /** Clé d'identité épinglée de la personne signalée (base64) : relie les preuves à son compte. */
    val targetIdentity: String,
    val reason: String,
    val comment: String,
    val createdAt: Long,
    val messages: List<EvidenceMessage>,
    /** v2 : procédure de vérification des engagements d'expéditeur (docs/MODERATION.md). */
    val franking: String = "tessera/franking/v1",
)

/**
 * Signalement avec preuves (docs/MODERATION.md) :
 *  - l'utilisateur choisit 1 à 10 messages REÇUS de la personne signalée ;
 *  - ils sont déchiffrés sur son téléphone puis rescellés pour la clé publique de modération
 *    ([ModerationKey]) : le serveur ne voit que des octets de taille fixe ;
 *  - plafond anti-abus : 10 signalements par 24 h et par compte (règles rcap/{uid}) + quota général ;
 *  - option : bloquer en même temps (nouvelle clé d'accès de boîte, sur l'appareil principal).
 */
class ReportService(
    private val transport: Transport,
    private val vault: VaultRepository,
    private val messenger: Messenger,
    private val account: AccountStore,
    private val sealer: EvidenceSealer = EvidenceSealer(SignalAgreement),
) {
    private val json = Json { encodeDefaults = false }

    /** Messages pouvant servir de preuve : reçus de [uid], non retirés, contenu encore présent. */
    fun candidates(uid: String): List<ChatMessage> =
        vault.conversation(uid).filter { !it.fromMe && !it.retracted && it.media != null }.sortedByDescending { it.sentAt }

    /**
     * Preuve proposée : le message tel qu'il est affiché ([version] null), ou une version que j'avais lue avant que son
     * auteur la remplace. Ces versions ne sont ouvertes qu'ici, quand l'utilisateur les joint.
     */
    class Preuve(val message: ChatMessage, val version: VersionLue? = null) {
        val id: String get() = if (version == null) message.id else "${message.id}#${version.revision}"
    }

    fun preuves(uid: String): List<Preuve> =
        candidates(uid).flatMap { m -> listOf(Preuve(m)) + m.versionsLues.sortedByDescending { it.revision }.map { Preuve(m, it) } }

    /** Ancienne version jointe, avec son propre engagement d'expéditeur. */
    internal fun versionJointe(targetUid: String, m: ChatMessage, v: VersionLue): EvidenceMessage {
        val plain = runCatching { v.media.open() }.getOrNull()
            ?: return EvidenceMessage(m.id, m.sentAt, m.kind.name, m.mode.name, note = "contenu indisponible (expiré ou déjà détruit)")
        val em = try {
            EvidenceMessage(m.id, m.sentAt, m.kind.name, m.mode.name, text = plain.toString(Charsets.UTF_8).take(MAX_TEXT), note = "version lue avant sa modification par l'auteur", franking = v.franking)
        } finally {
            plain.fill(0)
        }
        return em.copy(frankingChecked = v.franking != null && checkFranking(targetUid, m, em, v.franking))
    }

    class Outcome(val withEvidence: Boolean, val blocked: Boolean, val skippedMedia: Int)

    suspend fun submit(
        targetUid: String,
        reason: String,
        comment: String,
        messageIds: List<String>,
        block: Boolean,
        canBlockHere: Boolean,
    ): Result<Outcome> = withContext(Dispatchers.Default) {
        runCatching {
            require(reason in Schema.REPORT_REASONS) { Tr.s(R.string.motif_inconnu) }
            require(messageIds.size <= MAX_MESSAGES) { Tr.s(R.string.n10_messages_au_plus) }
            val pub = ModerationKey.publicKey()
            var skipped = 0
            val evidence: ByteArray? = if (pub != null && messageIds.isNotEmpty()) {
                val chosen = preuves(targetUid).filter { it.id in messageIds }.sortedBy { it.message.sentAt }
                require(chosen.isNotEmpty()) { Tr.s(R.string.ces_messages_ne_sont_plus) }
                var budget = MEDIA_BUDGET
                val items = chosen.map { preuve ->
                    val m = preuve.message
                    if (preuve.version != null) return@map versionJointe(targetUid, m, preuve.version)
                    // Vidéo scellée : chiffrée par segments (lecture en flux) et jusqu'à 16 Mio, bien au-delà
                    // du budget des preuves : décrite, jamais téléchargée ici.
                    val plain = if (m.kind == Kind.VIDEO) null else messenger.openPayload(m).getOrNull()
                    when {
                        m.kind == Kind.VIDEO -> EvidenceMessage(
                            m.id, m.sentAt, m.kind.name, m.mode.name, mime = m.mime, size = m.size,
                            note = "vidéo : non jointe au signalement (trop volumineuse)",
                        )
                        plain == null -> EvidenceMessage(m.id, m.sentAt, m.kind.name, m.mode.name, note = "contenu indisponible (expiré ou déjà détruit)")
                        m.kind == Kind.TEXT -> try {
                            EvidenceMessage(m.id, m.sentAt, m.kind.name, m.mode.name, text = plain.toString(Charsets.UTF_8).take(MAX_TEXT), note = if (m.revision > 0) "message modifié par son auteur (version affichée)" else null)
                        } finally {
                            plain.fill(0)
                        }
                        plain.size * 4 / 3 + 4 <= budget -> try {
                            budget -= plain.size * 4 / 3 + 4
                            EvidenceMessage(
                                m.id, m.sentAt, m.kind.name, m.mode.name, name = m.fileName, mime = m.mime, size = plain.size.toLong(),
                                media = Base64.getEncoder().encodeToString(plain),
                            )
                        } finally {
                            plain.fill(0)
                        }
                        else -> {
                            skipped++
                            plain.fill(0)
                            EvidenceMessage(
                                m.id, m.sentAt, m.kind.name, m.mode.name, name = m.fileName, mime = m.mime, size = m.size,
                                note = "pièce jointe trop volumineuse pour le signalement : non jointe",
                            )
                        }
                    }
                }
                val franked = chosen.zip(items) { preuve, em ->
                    val m = preuve.message
                    if (preuve.version != null) em
                    else em.copy(franking = m.franking, frankingChecked = m.franking != null && checkFranking(targetUid, m, em, m.franking))
                }
                val contact = vault.contact(targetUid)
                val st = account.state.value
                val doc = Evidence(
                    reporter = st.uid, reporterHandle = st.handle, target = targetUid, targetHandle = contact?.handle.orEmpty(),
                    targetIdentity = contact?.ik.orEmpty(), reason = reason, comment = comment.take(MAX_COMMENT),
                    createdAt = System.currentTimeMillis(), messages = franked,
                )
                val plain = json.encodeToString(Evidence.serializer(), doc).toByteArray()
                try {
                    sealer.seal(pub, plain)
                } finally {
                    plain.fill(0)
                }
            } else {
                null
            }
            transport.report(targetUid, reason, evidence).getOrThrow()
            var blocked = false
            if (block && canBlockHere) {
                blocked = if (transport.isRemote) messenger.block(targetUid).isSuccess else {
                    vault.block(targetUid)
                    true
                }
            }
            Outcome(evidence != null, blocked, skipped)
        }
    }

    /** Revérifie l'engagement d'un message joint (texte, ou pièce jointe jointe en clair). */
    private fun checkFranking(targetUid: String, m: ChatMessage, em: EvidenceMessage, franking: String): Boolean = runCatching {
        val tag = Json { ignoreUnknownKeys = true }.decodeFromString(Franking.Tag.serializer(), franking)
        val ik = Base64.getDecoder().decode(vault.contact(targetUid)?.ik ?: return false)
        val kindName = when (m.kind) {
            Kind.TEXT -> "text"; Kind.IMAGE -> "image"; Kind.VOICE -> "voice"; Kind.FILE -> "file"; else -> return false
        }
        val digest = when {
            m.kind == Kind.TEXT -> Franking.digest(kindName, em.text ?: return false, null)
            em.media != null -> Franking.digest(kindName, null, Franking.sha256(Base64.getDecoder().decode(em.media)))
            else -> return false
        }
        Franking.verify(
            targetUid, account.state.value.uid, tag.cid, tag.at, digest,
            Base64.getDecoder().decode(tag.fk), Base64.getDecoder().decode(tag.sig), ik,
        ) { k, msg, sig -> messenger.verifySignature(k, msg, sig) }
    }.getOrDefault(false)

    companion object {
        const val MAX_MESSAGES = 10
        const val MAX_TEXT = 8_000
        const val MAX_COMMENT = 1_000
        /** Place laissée aux pièces jointes (base64) : 768 Kio au plus en tout, textes compris. */
        const val MEDIA_BUDGET = 500_000
    }
}
