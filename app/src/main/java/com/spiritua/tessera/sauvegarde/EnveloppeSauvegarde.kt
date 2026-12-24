package com.spiritua.tessera.sauvegarde

import com.spiritua.tessera.crypto.Padding
import com.spiritua.tessera.moderation.EvidenceSealer
import com.spiritua.tessera.sauvegarde.SauvegardeException.Raison
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Sauvegarde scellée (docs/SECURITE.md § 21) :
 *
 *   en-tête (48) = "LZB1" ‖ compte (8) ‖ version (8) ‖ témoin (16) ‖ nonce (12)
 *   sortie       = en-tête ‖ AES-256-GCM(clé de contenu, nonce, JSON ‖ 0x80 ‖ 0x00…, aad)
 *   aad          = "luzelle/sauvegarde/v1\n" ‖ en-tête ‖ uid
 *
 * La sortie tombe exactement sur un palier de [TAILLES]. Clé de contenu et témoin sont dérivés séparément
 * (HKDF-SHA256, usage et uid dans « info »). Le témoin ne sert qu'à dire « mauvaise clé » plutôt
 * qu'« altérée » ; l'authenticité vient de GCM seul, qui lie format, uid et version.
 */
object EnveloppeSauvegarde {
    private val MAGIE = "LZB1".toByteArray()
    private val DOMAINE = "luzelle/sauvegarde/v1\n".toByteArray()
    private val SEL = "luzelle/sauvegarde/sel/v1".toByteArray()
    private const val EN_TETE = 48
    private const val NONCE = 36
    const val SURCOUT = EN_TETE + 16
    /** Paliers acceptés par les règles (sauvegardes.env) : 16, 64 et 256 Kio. */
    val TAILLES = intArrayOf(16_384, 65_536, 262_144)
    private val hasard = SecureRandom()

    /** Clés dérivées gardées par le téléphone (coffre local) pour les mises à jour. */
    class Cles(val contenu: ByteArray, val temoin: ByteArray)

    fun deriver(cle: CleRecuperation, uid: String): Cles {
        val ikm = cle.octets()
        try {
            fun usage(nom: String, n: Int) = EvidenceSealer.hkdf(ikm, SEL, "luzelle/sauvegarde/$nom/v1|$uid".toByteArray(), n)
            return Cles(usage("contenu", 32), usage("temoin", 16))
        } finally {
            ikm.fill(0)
        }
    }

    private fun sha256(vararg parts: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").run { parts.forEach { update(it) }; digest() }

    private fun compte(uid: String) = sha256("luzelle/sauvegarde/compte/v1|$uid".toByteArray()).copyOf(8)

    private fun chiffre(mode: Int, cles: Cles, enTete: ByteArray, uid: String): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(cles.contenu, "AES"), GCMParameterSpec(128, enTete, NONCE, 12))
            updateAAD(DOMAINE); updateAAD(enTete); updateAAD(uid.toByteArray())
        }

    fun sceller(cles: Cles, uid: String, version: Long, clair: ByteArray): ByteArray {
        require(version >= 1 && uid.isNotEmpty())
        val taille = TAILLES.firstOrNull { it - SURCOUT > clair.size } ?: throw SauvegardeException(Raison.TROP_GROSSE)
        val rempli = clair.copyOf(taille - SURCOUT)
        rempli[clair.size] = 0x80.toByte()
        val nonce = ByteArray(12).also { hasard.nextBytes(it) }
        val enTete = MAGIE + compte(uid) + ByteBuffer.allocate(8).putLong(version).array() + cles.temoin + nonce
        try {
            return enTete + chiffre(Cipher.ENCRYPT_MODE, cles, enTete, uid).doFinal(rempli)
        } finally {
            rempli.fill(0)
        }
    }

    /**
     * Ouvre une sauvegarde lue sur le serveur à la version annoncée [version] ; refus net, jamais de
     * résultat partiel. [connue] : dernière version vue par CE téléphone (0 = aucune).
     */
    fun ouvrir(cles: Cles, uid: String, version: Long, connue: Long, enveloppe: ByteArray): ByteArray {
        fun refus(r: Raison, e: Throwable? = null): Nothing = throw SauvegardeException(r, e)
        if (enveloppe.size !in TAILLES) refus(Raison.ALTEREE)
        if (!enveloppe.copyOf(3).contentEquals(MAGIE.copyOf(3))) refus(Raison.ALTEREE)
        if (enveloppe[3] != MAGIE[3]) refus(Raison.FORMAT)
        if (!enveloppe.copyOfRange(4, 12).contentEquals(compte(uid))) refus(Raison.AUTRE_COMPTE)
        if (!MessageDigest.isEqual(enveloppe.copyOfRange(20, NONCE), cles.temoin)) refus(Raison.CLE_FAUSSE)
        val scellee = ByteBuffer.wrap(enveloppe, 12, 8).getLong()
        val rempli = try {
            chiffre(Cipher.DECRYPT_MODE, cles, enveloppe.copyOf(EN_TETE), uid).doFinal(enveloppe, EN_TETE, enveloppe.size - EN_TETE)
        } catch (e: java.security.GeneralSecurityException) {
            refus(Raison.ALTEREE, e)
        }
        try {
            // Numéro authentifié différent de celui du serveur : ancien contenu représenté sous un numéro neuf.
            if (scellee < connue || scellee < version) refus(Raison.ANCIENNE)
            if (scellee != version) refus(Raison.ALTEREE)
            return try { Padding.unpad(rempli) } catch (e: IllegalArgumentException) { refus(Raison.ALTEREE, e) }
        } finally {
            rempli.fill(0)
        }
    }

    fun empreinte(octets: ByteArray): String = sha256(octets).joinToString("") { "%02x".format(it) }
}
