package com.spiritua.tessera.circles

import com.spiritua.tessera.R
import com.spiritua.tessera.data.Forme
import com.spiritua.tessera.data.ModifEnAttente
import com.spiritua.tessera.domain.ModificationRule
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.messaging.ContenuTexte
import com.spiritua.tessera.messaging.TexteForme
import com.spiritua.tessera.security.InputRules
import com.spiritua.tessera.transport.Ids
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Modification des messages texte d'un Cercle (docs/SECURITE.md § 22). L'auteur est celui que [CircleEngine] a
 * authentifié (session Signal et composition signée) ; le message visé porte le même identifiant chez tous.
 */
internal class CircleEdits(private val engine: CircleEngine, private val d: Direct, private val store: CircleStore) {

    private fun message(id: String): CircleMessage =
        store.messages.value.firstOrNull { it.id == id } ?: throw IllegalStateException(Tr.s(R.string.message_introuvable))

    private fun texteDe(m: CircleMessage): String {
        val plain = m.media?.open() ?: throw IllegalStateException(Tr.s(R.string.message_efface))
        return try { plain.toString(Charsets.UTF_8) } finally { plain.fill(0) }
    }

    /** Une modification à la fois : deux envois simultanés porteraient le même numéro de version. */
    private val mutex = Mutex()

    suspend fun modifier(messageId: String, texte: String, envoyer: suspend (String, Ext) -> String): Result<Unit> = runCatching {
        mutex.withLock { remplacer(messageId, texte, envoyer) }
    }

    private suspend fun remplacer(messageId: String, texte: String, envoyer: suspend (String, Ext) -> String) {
        val t = InputRules.cleanText(texte, InputRules.MESSAGE_MAX + 1)
        require(t.isNotEmpty() && t.length <= InputRules.MESSAGE_MAX) { Tr.s(R.string.message_vide_ou_trop_long) }
        val m = message(messageId)
        check(modifiable(m, d.me(), System.currentTimeMillis())) { Tr.s(R.string.modification_impossible) }
        if (texteDe(m) == t) return
        val mentions = MentionRules.find(t, engine.mentionable(m.circleId) - d.me())
        val rev = m.info.revision + 1
        envoyer(m.circleId, Ext(mid = m.id, text = t, rev = rev, mentions = mentions.ifEmpty { null }))
        check(System.currentTimeMillis() - m.sentAt <= ModificationRule.WINDOW_MS + ModificationRule.TRANSIT_MS) { Tr.s(R.string.modification_impossible) }
        store.remplacerTexte(m.id, d.me(), rev, t, mentions)
    }

    fun recevoir(cid: String, doc: ServerCircleMsg, from: String, e: Ext) {
        val cible = e.mid?.takeIf { Ids.isValid(it) } ?: return
        val texte = e.text?.takeIf { it.isNotBlank() && it.length <= InputRules.MESSAGE_MAX } ?: return
        val rev = e.rev?.takeIf { it in 1..ModificationRule.MAX } ?: return
        val m = store.messages.value.firstOrNull { it.id == cible }
        if (m == null) {
            // Déjà traité mais absent (effacé, ou pas un texte) : rien à attendre.
            if (!store.isSeen(cible)) store.garderModif(cid, ModifEnAttente(cible, from, deMoi = false, rev, texte, doc.at))
            return
        }
        if (m.circleId != cid || m.from != from || !ModificationRule.recipientAccepts(m.sentAt, doc.at, m.info.revision, rev)) return
        store.remplacerTexte(cible, from, rev, texte, MentionRules.accept(texte, e.mentions, engine.mentionable(cid)))
    }

    fun enAttente(cid: String, doc: ServerCircleMsg, from: String, ordinaire: Boolean): ModifEnAttente? =
        store.prendreModif(cid, doc.id, from)?.takeIf { ordinaire && ModificationRule.recipientAccepts(doc.at, it.at, 0, it.rev) }

    fun lire(messageId: String): Result<ContenuTexte> = runCatching {
        val m = message(messageId)
        require(m.info.kind == CircleMessageInfo.TEXT) { Tr.s(R.string.message_introuvable) }
        val t = try {
            texteDe(m)
        } catch (e: java.security.GeneralSecurityException) {
            texteDe(message(messageId)) // modifié pendant l'ouverture
        }
        TexteForme.lire(if (m.info.autocollant) Forme.AUTOCOLLANT else Forme.TEXTE, t)
    }

    companion object {
        fun modifiable(m: CircleMessage, moi: String, now: Long): Boolean =
            m.from == moi && !m.system && m.info.modifiable && m.media != null &&
                ModificationRule.senderCheck(m.sentAt, now, m.info.revision) == ModificationRule.Verdict.ALLOWED
    }
}
