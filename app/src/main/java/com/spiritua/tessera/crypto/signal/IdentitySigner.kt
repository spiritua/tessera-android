package com.spiritua.tessera.crypto.signal

import com.spiritua.tessera.crypto.CryptoEngine
import com.spiritua.tessera.domain.SignatureVerifier
import com.spiritua.tessera.domain.Signer

/** Adaptateurs : signature des autorisations avec la clé d'identité Signal (XEdDSA). */
class IdentitySigner(private val engine: CryptoEngine) : Signer {
    override val publicKey: ByteArray get() = engine.publicBundle().identityKey
    override fun sign(message: ByteArray): ByteArray = engine.sign(message)
}

class IdentityVerifier(private val engine: CryptoEngine) : SignatureVerifier {
    override fun verify(publicKey: ByteArray, message: ByteArray, signature: ByteArray): Boolean =
        engine.verify(publicKey, message, signature)
}
