package com.spiritua.tessera.devices

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Liaison d'un nouvel appareil par QR (code pur, tests JVM : LinkProtocolTest).
 *
 *  1. L'appareil PRINCIPAL tire une paire X25519 éphémère E et un secret s (32 octets). Il dépose E
 *     (public) dans links/{uid} et affiche le QR « TESSERA-LIEN1|uid|E|s ». Le secret s ne passe
 *     JAMAIS par le serveur : seul celui qui voit l'écran le connaît.
 *  2. Le NOUVEL appareil (connecté au même compte) scanne, génère SA propre identité libsignal,
 *     vérifie que E du serveur = E du QR, puis répond (r) avec {s, sa clé d'identité, son nom},
 *     scellé pour E (HPKE) : le serveur ne lit rien, et sans s la réponse est refusée.
 *  3. Le nouvel appareil affiche un CODE SECRET de 6 chiffres = HMAC(s, clé du nouvel appareil).
 *     L'utilisateur le tape sur l'appareil principal, qui le recalcule : il confirme ainsi que la
 *     clé reçue est bien celle de l'appareil qu'il a dans la main (pas d'un tiers ayant photographié
 *     le QR et répondu plus vite).
 *  4. L'appareil principal ajoute l'appareil à la liste signée (version + 1) et répond (a), scellé
 *     pour la clé du nouvel appareil : identifiant attribué, pseudo, clé d'accès de la boîte,
 *     contacts. Aucun message n'est transféré (choix de sécurité, docs/SECURITE.md § 13).
 */
object LinkProtocol {
    const val PREFIX = "TESSERA-LIEN1"
    const val HPKE_INFO = "tessera/liaison/v1"
    /** Durée de validité d'une liaison (règle links/{uid} : 10 min). */
    const val VALIDITY_MS = 10 * 60_000L

    private val enc = Base64.getUrlEncoder().withoutPadding()
    private val dec = Base64.getUrlDecoder()
    val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    data class Qr(val uid: String, val ephemeral: ByteArray, val secret: ByteArray)

    fun formatQr(uid: String, ephemeral: ByteArray, secret: ByteArray): String {
        require(ephemeral.size == 33 && secret.size == 32)
        return listOf(PREFIX, uid, enc.encodeToString(ephemeral), enc.encodeToString(secret)).joinToString("|")
    }

    fun parseQr(text: String): Qr? {
        val p = text.trim().split('|')
        if (p.size != 4 || p[0] != PREFIX) return null
        if (!Regex("^[A-Za-z0-9]{6,128}$").matches(p[1])) return null
        val e = runCatching { dec.decode(p[2]) }.getOrNull() ?: return null
        val s = runCatching { dec.decode(p[3]) }.getOrNull() ?: return null
        if (e.size != 33 || s.size != 32) return null
        return Qr(p[1], e, s)
    }

    /** Code secret de 6 chiffres affiché par le nouvel appareil, tapé sur l'appareil principal. */
    fun code(secret: ByteArray, newDeviceIdentity: ByteArray): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret, "HmacSHA256"))
        mac.update("tessera/liaison/code\n".toByteArray(Charsets.UTF_8))
        val d = mac.doFinal(newDeviceIdentity)
        val v = ((d[0].toLong() and 0xFF) shl 24) or ((d[1].toLong() and 0xFF) shl 16) or
            ((d[2].toLong() and 0xFF) shl 8) or (d[3].toLong() and 0xFF)
        return "%06d".format(v % 1_000_000)
    }

    /** Comparaison à temps constant du code tapé (espaces ignorés). */
    fun codeMatches(expected: String, typed: String): Boolean {
        val t = typed.filter { it.isDigit() }
        return t.length == 6 && MessageDigest.isEqual(expected.toByteArray(), t.toByteArray())
    }

    /** Réponse du nouvel appareil (scellée pour la clé éphémère E). */
    @Serializable
    data class Response(val s: String, val ik: String, val n: String)

    /** Réponse de l'appareil principal (scellée pour la clé d'identité du nouvel appareil). */
    @Serializable
    data class Answer(
        val s: String,
        /** Identifiant attribué (2 à 5). */
        val d: Int,
        val u: String,
        /** Clé d'identité du compte (= de l'appareil principal), base64. */
        val aik: String,
        val sync: SyncPayload,
    )

    fun b64(bytes: ByteArray): String = enc.encodeToString(bytes)
    fun unb64(s: String): ByteArray? = runCatching { dec.decode(s) }.getOrNull()
}

/** Contact tel que l'appareil principal le transmet à ses appareils liés (jamais de messages). */
@Serializable
data class SyncContact(
    val uid: String,
    val handle: String,
    val ik: String,
    val ak: String? = null,
    val verified: Boolean = false,
    val blocked: Boolean = false,
    val muted: Boolean = false,
)

/** Synchronisation du compte vers les appareils liés : pseudo, clé d'accès de ma boîte, contacts, noms d'appareils. */
@Serializable
data class SyncPayload(
    val h: String,
    val ak: String,
    val c: List<SyncContact>,
    val names: Map<String, String> = emptyMap(),
    val rv: Boolean = false,
)
