package com.spiritua.tessera.moderation

import org.signal.libsignal.protocol.ecc.ECKeyPair
import org.signal.libsignal.protocol.ecc.ECPrivateKey
import org.signal.libsignal.protocol.ecc.ECPublicKey
import java.util.Base64

/**
 * Clé PUBLIQUE de modération embarquée dans l'appli (X25519 brute, 32 octets, base64).
 *
 * La clé PRIVÉE n'existe pas dans ce dépôt ni sur aucun serveur : Boris la génère HORS LIGNE et la
 * garde hors ligne (docs/MODERATION.md ; page tools/moderation/generer-cle.html ou script generer_cle.py). Tant que [PUBLIC_KEY_B64]
 * est vide, les signalements partent SANS preuves (l'écran le dit) : on n'envoie jamais de contenu
 * pour une clé que personne ne détient.
 *
 * Rotation : changer la valeur ici (nouvelle version de l'appli) ; chaque signalement porte k = les
 * 8 premiers octets de SHA-256(clé), pour savoir quelle clé privée l'ouvre.
 */
object ModerationKey {
    /** À remplir par Boris : « Clé publique » affichée par tools/moderation/generer-cle.html (ou generer_cle.py). */
    const val PUBLIC_KEY_B64 = "FvuogReY6Kh/bFRZiw0bG+7Cyr9OP+OCyNdzh3RC/0A="

    fun publicKey(): ByteArray? =
        runCatching { Base64.getDecoder().decode(PUBLIC_KEY_B64) }.getOrNull()?.takeIf { it.size == 32 }

    val isConfigured: Boolean get() = publicKey() != null

    fun keyId(): ByteArray? = publicKey()?.let { EvidenceSealer.keyId(it) }
}

/** Accord X25519 avec libsignal (Curve25519 : clé publique sérialisée = 0x05 ‖ 32 octets). */
object SignalAgreement : EvidenceSealer.Agreement {
    override fun generate(): Pair<Any, ByteArray> {
        val pair = ECKeyPair.generate()
        val pub = pair.publicKey.serialize()
        return pair.privateKey to pub.copyOfRange(pub.size - 32, pub.size)
    }

    override fun agree(privateKey: Any, peerPublic: ByteArray): ByteArray {
        require(peerPublic.size == 32)
        val peer = ECPublicKey(byteArrayOf(0x05) + peerPublic)
        return (privateKey as ECPrivateKey).calculateAgreement(peer)
    }
}
