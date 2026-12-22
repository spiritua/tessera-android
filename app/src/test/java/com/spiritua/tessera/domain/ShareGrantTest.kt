package com.spiritua.tessera.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Faux signataire HMAC (le vrai signe en XEdDSA avec la clé d'identité Signal). */
private class HmacSigner(private val key: ByteArray) : Signer, SignatureVerifier {
    override val publicKey: ByteArray = key
    private fun mac(m: ByteArray) = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); doFinal(m) }
    override fun sign(message: ByteArray) = mac(message)
    override fun verify(publicKey: ByteArray, message: ByteArray, signature: ByteArray) =
        Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(publicKey, "HmacSHA256")); doFinal(message) }.contentEquals(signature)
}

class ShareGrantTest {
    private val author = HmacSigner("auteur".toByteArray())
    private val other = HmacSigner("intrus".toByteArray())
    private val content = "photo du 19 déc.".toByteArray()
    private val t0 = 1_800_000_000_000L
    private val grant = ShareGrant.create("g1", "boris", "marc", "sami", content, t0).signedWith(author)

    @Test fun validGrant() {
        assertEquals(ShareGrant.Check.VALID, grant.check(author.publicKey, author, t0 + 60_000, "sami", content, emptySet()))
    }

    @Test fun expiresAfter10Minutes() {
        assertEquals(ShareGrant.Check.EXPIRED, grant.check(author.publicKey, author, t0 + 10 * 60_000, "sami", content, emptySet()))
    }

    @Test fun singleUse() {
        assertEquals(ShareGrant.Check.ALREADY_USED, grant.check(author.publicKey, author, t0 + 1, "sami", content, setOf("g1")))
    }

    @Test fun onlyNamedRecipient() {
        assertEquals(ShareGrant.Check.WRONG_RECIPIENT, grant.check(author.publicKey, author, t0 + 1, "ines", content, emptySet()))
    }

    @Test fun boundToContentFingerprint() {
        assertEquals(ShareGrant.Check.WRONG_CONTENT, grant.check(author.publicKey, author, t0 + 1, "sami", "autre".toByteArray(), emptySet()))
    }

    @Test fun forgedOrAlteredGrantRejected() {
        val forged = ShareGrant.create("g1", "boris", "marc", "sami", content, t0).signedWith(other)
        assertEquals(ShareGrant.Check.BAD_SIGNATURE, forged.check(author.publicKey, author, t0 + 1, "sami", content, emptySet()))
        val altered = grant.copy(recipientUid = "ines")
        assertEquals(ShareGrant.Check.BAD_SIGNATURE, altered.check(author.publicKey, author, t0 + 1, "ines", content, emptySet()))
    }

    @Test fun retractionDecisionSigned() {
        val d = RetractionDecision("m1", "lea", true, t0).signedWith(author)
        assertTrue(d.verify(author.publicKey, author))
        assertFalse(d.copy(accepted = false).verify(author.publicKey, author))
    }
}
