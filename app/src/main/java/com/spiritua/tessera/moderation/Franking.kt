package com.spiritua.tessera.moderation

import kotlinx.serialization.Serializable
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Engagement d'expéditeur (« franking » sans serveur), AUD-10. Code pur (tests JVM : FrankingTest).
 *
 * Le serveur de Luzelle est aveugle (expéditeur scellé) : il ne peut pas attester qui a envoyé quoi,
 * comme le fait le franking de Facebook. À la place, l'EXPÉDITEUR s'engage lui-même :
 *   fk  = 32 octets aléatoires (clé d'engagement, propre au message)
 *   c   = HMAC-SHA256(fk, empreinte du contenu)               empreinte = SHA-256(type ‖ 0 ‖ texte | SHA-256(pièce jointe))
 *   sig = XEdDSA(clé d'identité de l'expéditeur, DOMAINE ‖ expéditeur ‖ destinataire ‖ id ‖ date ‖ c)
 * fk et sig voyagent DANS le message chiffré. Le destinataire les vérifie à la réception et les garde ;
 * s'il signale le message, il révèle (fk, sig, contenu) aux modérateurs, qui vérifient la signature avec
 * la clé d'identité publiée de la personne signalée. Un signaleur ne peut donc plus fabriquer un
 * message « reçu » de quelqu'un : il lui faudrait la clé privée de cette personne.
 *
 * Contrepartie assumée : un message ainsi engagé n'est plus « niable » vis-à-vis de son destinataire
 * (il peut prouver à un tiers que l'expéditeur l'a écrit). Limites : docs/MODERATION.md.
 */
object Franking {
    private const val DOMAIN = "tessera/franking/v1\n"
    private val random = SecureRandom()

    /** Étiquette conservée avec le message reçu (base64 pour fk et sig). */
    @Serializable
    data class Tag(val cid: String, val at: Long, val fk: String, val sig: String)

    fun digest(kind: String, text: String?, mediaSha256: ByteArray?): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(kind.toByteArray(Charsets.UTF_8))
        md.update(0)
        if (text != null) md.update(text.toByteArray(Charsets.UTF_8))
        if (mediaSha256 != null) md.update(mediaSha256)
        return md.digest()
    }

    fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)

    fun commitment(fk: ByteArray, digest: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(fk, "HmacSHA256"))
        return mac.doFinal(digest)
    }

    fun statement(from: String, to: String, contentId: String, sentAt: Long, commitment: ByteArray): ByteArray =
        (DOMAIN + from + "\n" + to + "\n" + contentId + "\n" + sentAt + "\n").toByteArray(Charsets.UTF_8) + commitment

    /** Expéditeur : (fk, signature). */
    fun create(from: String, to: String, contentId: String, sentAt: Long, digest: ByteArray, sign: (ByteArray) -> ByteArray): Pair<ByteArray, ByteArray> {
        val fk = ByteArray(32).also { random.nextBytes(it) }
        return fk to sign(statement(from, to, contentId, sentAt, commitment(fk, digest)))
    }

    /** Destinataire ou modérateur : la personne [from] (clé [identityKey]) a-t-elle bien engagé ce contenu ? */
    fun verify(
        from: String, to: String, contentId: String, sentAt: Long, digest: ByteArray,
        fk: ByteArray, sig: ByteArray, identityKey: ByteArray,
        verify: (ByteArray, ByteArray, ByteArray) -> Boolean,
    ): Boolean {
        if (fk.size != 32 || sig.size != 64 || identityKey.size != 33) return false
        return runCatching { verify(identityKey, statement(from, to, contentId, sentAt, commitment(fk, digest)), sig) }.getOrDefault(false)
    }
}
