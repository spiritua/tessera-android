package com.spiritua.tessera.domain

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.security.MessageDigest

/**
 * Signature des autorisations (partage interne, retrait). L'implémentation réelle signe avec la clé
 * d'identité Signal (XEdDSA, voir crypto.signal.IdentitySigner) ; les tests utilisent un faux signataire.
 */
interface Signer {
    /** Clé publique sérialisée du signataire (pour vérification par les autres). */
    val publicKey: ByteArray
    fun sign(message: ByteArray): ByteArray
}

interface SignatureVerifier {
    fun verify(publicKey: ByteArray, message: ByteArray, signature: ByteArray): Boolean
}

/** Encodage canonique (champs dans un ordre fixe, longueurs préfixées) des données à signer. */
internal fun canonical(tag: String, vararg fields: Any): ByteArray {
    val bos = ByteArrayOutputStream()
    DataOutputStream(bos).use { out ->
        out.writeUTF(tag)
        for (f in fields) {
            when (f) {
                is String -> { out.writeByte(1); out.writeUTF(f) }
                is Long -> { out.writeByte(2); out.writeLong(f) }
                is Int -> { out.writeByte(3); out.writeInt(f) }
                is Boolean -> { out.writeByte(4); out.writeBoolean(f) }
                is ByteArray -> { out.writeByte(5); out.writeInt(f.size); out.write(f) }
                else -> throw IllegalArgumentException("type non pris en charge : ${f::class.simpleName}")
            }
        }
    }
    return bos.toByteArray()
}

fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)

/**
 * Autorisation de partage signée par l'AUTEUR du contenu : destinataire précis, usage unique,
 * expire 10 min, liée à l'empreinte (SHA-256) du contenu. Rien ne sort de Luzelle.
 */
data class ShareGrant(
    val grantId: String,
    val authorUid: String,
    val requesterUid: String,
    val recipientUid: String,
    val contentHash: ByteArray,
    val issuedAt: Long,
    val expiresAt: Long,
    val signature: ByteArray = ByteArray(0),
) {
    fun signedBytes(): ByteArray =
        canonical("tessera/share/v1", grantId, authorUid, requesterUid, recipientUid, contentHash, issuedAt, expiresAt)

    fun signedWith(signer: Signer): ShareGrant = copy(signature = signer.sign(signedBytes()))

    enum class Check { VALID, BAD_SIGNATURE, EXPIRED, WRONG_RECIPIENT, WRONG_CONTENT, ALREADY_USED }

    /**
     * Vérifie l'autorisation au moment du transfert.
     * @param usedGrantIds identifiants déjà consommés (usage unique).
     */
    fun check(
        authorPublicKey: ByteArray,
        verifier: SignatureVerifier,
        now: Long,
        recipientUid: String,
        content: ByteArray,
        usedGrantIds: Set<String>,
    ): Check = when {
        !verifier.verify(authorPublicKey, signedBytes(), signature) -> Check.BAD_SIGNATURE
        grantId in usedGrantIds -> Check.ALREADY_USED
        now >= expiresAt || now < issuedAt -> Check.EXPIRED
        recipientUid != this.recipientUid -> Check.WRONG_RECIPIENT
        !MessageDigest.isEqual(sha256(content), contentHash) -> Check.WRONG_CONTENT
        else -> Check.VALID
    }

    override fun equals(other: Any?): Boolean =
        other is ShareGrant && grantId == other.grantId && signature.contentEquals(other.signature)

    override fun hashCode(): Int = grantId.hashCode()

    companion object {
        const val VALIDITY_MS: Long = 10L * 60 * 1000

        fun create(
            grantId: String,
            authorUid: String,
            requesterUid: String,
            recipientUid: String,
            content: ByteArray,
            now: Long,
        ) = ShareGrant(grantId, authorUid, requesterUid, recipientUid, sha256(content), now, now + VALIDITY_MS)
    }
}

/**
 * Décision signée du destinataire sur une demande de retrait (voir [RetractionRule]).
 * Le téléphone du destinataire signe ; l'expéditeur et le serveur vérifient.
 */
data class RetractionDecision(
    val messageId: String,
    val recipientUid: String,
    val accepted: Boolean,
    val decidedAt: Long,
    val signature: ByteArray = ByteArray(0),
) {
    fun signedBytes(): ByteArray = canonical("tessera/retract/v1", messageId, recipientUid, accepted, decidedAt)

    fun signedWith(signer: Signer): RetractionDecision = copy(signature = signer.sign(signedBytes()))

    fun verify(recipientPublicKey: ByteArray, verifier: SignatureVerifier): Boolean =
        verifier.verify(recipientPublicKey, signedBytes(), signature)

    override fun equals(other: Any?): Boolean =
        other is RetractionDecision && messageId == other.messageId && signature.contentEquals(other.signature)

    override fun hashCode(): Int = messageId.hashCode()
}
