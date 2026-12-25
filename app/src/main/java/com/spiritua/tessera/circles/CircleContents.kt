package com.spiritua.tessera.circles

import com.spiritua.tessera.crypto.MediaCipher
import com.spiritua.tessera.crypto.SegmentedCipher
import com.spiritua.tessera.domain.ReadMode
import com.spiritua.tessera.messaging.Messenger
import com.spiritua.tessera.messaging.SealedContent
import com.spiritua.tessera.security.InputRules
import com.spiritua.tessera.transport.Ids
import kotlinx.serialization.Serializable
import java.util.Base64

/*
 * Contenus de Cercle autres que le texte : pièces jointes, sondages, mentions. Code pur (tests JVM :
 * CircleContentsTest). Tout voyage DANS l'exemplaire scellé de chaque membre : pour le serveur, un vote,
 * un sondage, un vocal ou un texte sont le même document msgs/{mid}. Voir docs/CERCLES.md § 1 bis.
 */

// ======================================================================== Pièces jointes

object CircleMedia {
    val TYPES = setOf(SealedContent.IMAGE, SealedContent.VOICE, SealedContent.FILE, SealedContent.VIDEO)

    /**
     * Description de la pièce jointe à garder (scellée localement) : seulement les champs utiles, bornés,
     * sans la composition signée ; [type] = vrai type (le champ kind transporté est [Kinds.C_MEDIA]).
     * null si le contenu reçu est mal formé.
     */
    fun descriptor(c: SealedContent, type: String?): SealedContent? {
        if (type == null || type !in TYPES || !Ids.isValid(c.id)) return null
        val blob = c.blobId?.takeIf { Ids.isValid(it) } ?: return null
        if (decodedSize(c.mediaKey) != MediaCipher.KEY_BYTES || decodedSize(c.mediaNonce) != MediaCipher.NONCE_BYTES) return null
        if (c.size !in 1L..Messenger.MAX_MEDIA_BYTES.toLong()) return null
        val video = type == SealedContent.VIDEO
        if (video && c.seg != SegmentedCipher.SEGMENT) return null
        return SealedContent(
            id = c.id, kind = type, blobId = blob, mediaKey = c.mediaKey, mediaNonce = c.mediaNonce,
            mime = c.mime?.take(80), mode = ReadMode.fromKey(c.mode).name, sentAt = c.sentAt,
            name = c.name?.let { InputRules.fileName(it) }, size = c.size,
            seg = if (video) c.seg else 0,
            durationMs = c.durationMs.coerceIn(0L, 24L * 3_600_000),
            width = c.width.coerceIn(0, 16_384), height = c.height.coerceIn(0, 16_384),
        )
    }

    private fun decodedSize(b64: String?): Int =
        b64?.let { runCatching { Base64.getDecoder().decode(it).size }.getOrNull() } ?: -1
}

// ======================================================================== Sondages

/** Question ([q]) et choix ([o]) d'un sondage, scellés localement comme le texte d'un message. */
@Serializable
data class PollBody(val q: String, val o: List<String>)

/**
 * Vote (choice ≥ 0), retrait du vote ([PollRules.WITHDRAW]) ou clôture ([PollRules.CLOSE]) reçu d'un membre authentifié. Les événements ne sont jamais
 * modifiés : le résultat se recalcule avec [PollRules.tally], quel que soit leur ordre d'arrivée.
 */
@Serializable
data class PollEvent(
    /** Identifiant serveur du message qui le portait. */
    val id: String,
    val circleId: String,
    /** Référence du sondage ([PollRules.ref]). */
    val poll: String,
    val from: String,
    val choice: Int,
    /** Heure du serveur (heure locale tant que [pending] : mon propre envoi, pas encore relu). */
    val at: Long,
    val pending: Boolean = false,
)

object PollRules {
    const val MIN_OPTIONS = 2
    const val MAX_OPTIONS = 6
    const val QUESTION_MAX = 200
    const val OPTION_MAX = 80
    const val CLOSE = -1
    /** Vote retiré : transporté comme un vote (Kinds.C_VOTE), il annule le précédent. */
    const val WITHDRAW = -2

    /** Choix acceptable dans un vote reçu ; jamais [CLOSE], qui a son propre type. */
    fun isVote(choice: Int): Boolean = choice == WITHDRAW || choice in 0 until MAX_OPTIONS
    private val REF = Regex("^[A-Za-z0-9]{6,128}/[A-Za-z0-9_-]{22,40}$")

    /**
     * Référence d'un sondage : auteur authentifié + identifiant SCELLÉ. Pas l'identifiant du document : le serveur
     * pourrait échanger ceux de deux sondages et détourner les votes.
     */
    fun ref(author: String, contentId: String): String = "$author/$contentId"
    fun isRef(s: String): Boolean = REF.matches(s)
    fun authorOf(ref: String): String = ref.substringBefore('/')

    /** Sondage nettoyé, ou null s'il est invalide (à l'envoi comme à la réception). */
    fun clean(question: String, options: List<String>): PollBody? {
        if (options.size !in MIN_OPTIONS..MAX_OPTIONS) return null
        val q = InputRules.singleLine(question, QUESTION_MAX)
        val o = options.map { InputRules.singleLine(it, OPTION_MAX) }
        if (q.isEmpty() || o.any { it.isEmpty() } || o.toSet().size != o.size) return null
        return PollBody(q, o)
    }

    /** [counts] par choix ; [votes] : uid → choix (les membres voient qui a voté quoi) ; [closedAt] : null si ouvert. */
    data class Tally(val counts: List<Int>, val votes: Map<String, Int>, val closedAt: Long?)

    /**
     * Un vote par membre : le dernier compte (un retrait l'annule), à condition de ne pas être postérieur à la clôture. Seule une
     * clôture signée par l'auteur du sondage est retenue (la première).
     */
    fun tally(ref: String, circleId: String, options: Int, events: Collection<PollEvent>): Tally {
        val mine = events.filter { it.poll == ref && it.circleId == circleId }
        val closedAt = mine.filter { it.choice == CLOSE && it.from == authorOf(ref) }.minOfOrNull { it.at }
        val votes = mine
            .filter { (it.choice in 0 until options || it.choice == WITHDRAW) && (closedAt == null || it.at <= closedAt) }
            .sortedWith(compareBy({ it.at }, { it.id }))
            .associate { it.from to it.choice }
            .filterValues { it != WITHDRAW }
        return Tally(List(options) { i -> votes.values.count { it == i } }, votes, closedAt)
    }
}

// ======================================================================== Mentions

object MentionRules {
    /** Mention dans un texte : positions [start] (le @) à [end] exclu. */
    data class Span(val uid: String, val start: Int, val end: Int)

    private val TOKEN = Regex("(?<![\\p{L}\\p{N}_@])@([A-Za-z0-9_]{3,20})(?![\\p{L}\\p{N}_])")

    /** Mentions de [text] parmi [handles] (uid → pseudo vérifié des membres signés). Pseudo porté par deux uid : ignoré. */
    fun spans(text: String, handles: Map<String, String>): List<Span> {
        val byHandle = handles.entries.groupBy({ it.value.lowercase() }, { it.key })
        return TOKEN.findAll(text).mapNotNull { m ->
            val uid = byHandle[m.groupValues[1].lowercase()]?.singleOrNull() ?: return@mapNotNull null
            Span(uid, m.range.first, m.range.last + 1)
        }.toList()
    }

    fun find(text: String, handles: Map<String, String>): List<String> = spans(text, handles).map { it.uid }.distinct()

    /** Mentions annoncées par l'expéditeur, gardées seulement si l'uid est un membre signé dont le pseudo figure dans le texte. */
    fun accept(text: String, announced: List<String>?, handles: Map<String, String>): List<String> {
        if (announced.isNullOrEmpty()) return emptyList()
        return find(text, handles).filter { it in announced }
    }
}
