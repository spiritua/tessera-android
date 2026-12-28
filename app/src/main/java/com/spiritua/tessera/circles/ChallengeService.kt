package com.spiritua.tessera.circles

import com.spiritua.tessera.R
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.data.SealedMedia
import com.spiritua.tessera.domain.ReadMode
import com.spiritua.tessera.messaging.SealedContent
import com.spiritua.tessera.transport.InboxItem

/**
 * Défi puzzle : une photo envoyée scellée (blob AES-256-GCM, clé dans le message Signal) ;
 * le destinataire la reconstitue au doigt ; le temps réalisé revient scellé à l'expéditeur.
 * Réservé aux 18 ans et plus (déclaration, des deux côtés). Tout expire en 24 h.
 */
class ChallengeService(private val d: Direct, private val store: CircleStore) {

    fun requireAdult() {
        if (!store.adult.value) throw AdultRequiredException()
    }

    /** Envoie [jpeg] en défi à [uid] avec [pieces] pièces (12, 20 ou 30 ; rotation à 30). */
    suspend fun send(uid: String, jpeg: ByteArray, pieces: Int, onProgress: (Int, Int) -> Unit = { _, _ -> }): Result<Unit> = runCatching {
        requireAdult()
        val level = ChallengeRules.LEVELS[pieces] ?: throw IllegalArgumentException(Tr.s(R.string.difficulte_inconnue))
        val (contact, ak) = d.ready(uid)
        val base = SealedContent(
            com.spiritua.tessera.transport.Ids.random(), Kinds.CHALLENGE,
            mime = "image/jpeg", mode = ReadMode.SOUFFLE.name, sentAt = System.currentTimeMillis(),
        )
        var content = d.content(Kinds.CHALLENGE, Ext(pieces = pieces, rotate = level.third), base)
        content = d.messages.attachMedia(content, jpeg, listOf(uid), onProgress)
        d.messages.sendContent(uid, ak, content, d.b64d.decode(contact.ik)).getOrThrow()
        store.upsertChallenge(ChallengeRecord(content.id, uid, fromMe = true, pieces = pieces, sentAt = content.sentAt, ref = content.id))
        store.log(Tr.s(R.string.defi_envoye, contact.handle), Tr.s(R.string.pieces_photo_scellee_expire_dans, pieces), 0xFFD8BE7A)
    }

    /** Défi reçu d'un contact actif : la description du blob est rescellée localement. */
    fun receive(item: InboxItem, from: String, c: SealedContent) {
        if (!d.isActiveContact(from)) return
        val e = d.ext(c) ?: return
        val pieces = e.pieces ?: return
        if (pieces !in ChallengeRules.LEVELS || c.blobId == null || c.mediaKey == null || c.mediaNonce == null) return
        if (store.challenge(item.id) != null) return
        val descriptor = d.messages.encodeContent(d.messages.pieceJointe(c) ?: return)
        val media = try {
            SealedMedia.seal(descriptor, item.id)
        } finally {
            descriptor.fill(0)
        }
        val rec = ChallengeRecord(item.id, from, fromMe = false, pieces = pieces, sentAt = item.sentAt, ref = c.id)
        store.upsertChallenge(store.withMedia(rec, media))
        store.log(Tr.s(R.string.defi_recu, d.handleOf(from)), if (e.rotate == true) Tr.s(R.string.challenge_log_rotate, pieces) else Tr.s(R.string.challenge_log, pieces), 0xFFD8BE7A)
    }

    /** Photo du défi (JPEG), téléchargée et déchiffrée en mémoire seulement. */
    suspend fun loadImage(id: String): Result<ByteArray> = runCatching {
        requireAdult()
        val rec = store.challenge(id) ?: throw IllegalStateException(Tr.s(R.string.defi_expire))
        require(!rec.fromMe)
        val media = store.challengeMedia(rec) ?: throw IllegalStateException(Tr.s(R.string.defi_deja_termine))
        val plain = media.open()
        val content = try {
            d.messages.decodeContent(plain)
        } finally {
            plain.fill(0)
        }
        d.messages.fetchMedia(content).getOrThrow()
    }

    /** Défi réussi : temps renvoyé scellé à l'expéditeur ; la description du blob est détruite. */
    suspend fun solved(id: String, timeMs: Long): Result<Unit> = runCatching {
        val rec = store.challenge(id) ?: throw IllegalStateException(Tr.s(R.string.defi_expire))
        if (rec.solvedMs != null) return@runCatching
        store.challengeMedia(rec)?.destroy()
        store.upsertChallenge(store.withMedia(rec.copy(solvedMs = timeMs, played = true), null))
        d.send(rec.peer, Kinds.CHALLENGE_RESULT, Ext(ref = rec.ref, timeMs = timeMs, pieces = rec.pieces)).getOrThrow()
    }

    /** Réponse reçue : vérifiée (expéditeur, défi, unicité, délai, temps plausible) avant d'être retenue. */
    fun result(from: String, c: SealedContent) {
        val e = d.ext(c) ?: return
        val ref = e.ref ?: return
        val rec = store.challenge(ref)
        val verdict = ChallengeRules.checkResult(
            rec?.let { ChallengeRules.Sent(it.id, it.peer, it.pieces, it.sentAt, it.fromMe, it.solvedMs) },
            from, e.timeMs ?: -1L, e.pieces ?: -1, System.currentTimeMillis(),
        )
        if (verdict == ChallengeRules.Verdict.OK && rec != null) {
            store.upsertChallenge(rec.copy(solvedMs = e.timeMs))
            store.log(Tr.s(R.string.releve_defi, d.handleOf(from)), Tr.s(R.string.reponse_scellee_verifiee, ChallengeRules.format(e.timeMs ?: 0L)), 0xFF5FE3B8)
        } else {
            store.log(Tr.s(R.string.reponse_defi_rejetee), "De ${d.handleOf(from)} : ${verdictLabel(verdict)}", 0xFFA4ABA7)
        }
    }

    private fun verdictLabel(v: ChallengeRules.Verdict) = when (v) {
        ChallengeRules.Verdict.UNKNOWN -> Tr.s(R.string.defi_inconnu)
        ChallengeRules.Verdict.NOT_MINE -> Tr.s(R.string.ce_defi_est_pas_tien)
        ChallengeRules.Verdict.WRONG_SENDER -> Tr.s(R.string.ce_defi_etait_pas_pour)
        ChallengeRules.Verdict.ALREADY -> Tr.s(R.string.reponse_deja_recue)
        ChallengeRules.Verdict.IMPOSSIBLE_TIME -> Tr.s(R.string.temps_impossible)
        ChallengeRules.Verdict.EXPIRED -> Tr.s(R.string.defi_expire_2)
        ChallengeRules.Verdict.OK -> "ok"
    }
}

class AdultRequiredException : IllegalStateException(Tr.s(R.string.defi_photo_reserve_aux_18_2))
