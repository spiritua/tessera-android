package com.spiritua.tessera.messaging

import com.spiritua.tessera.transport.Schema
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * Contenu du QR de contact (code pur, testé en JVM), version 2 « à usage unique » :
 * `TESSERA2|uid|pseudo|clé d'identité (33 o, base64url)|emplacement (0-2)|jeton (16 o, base64url)`.
 *
 * Le jeton n'est valable qu'UNE fois et 5 minutes : le serveur n'en connaît que l'empreinte
 * (qrt/{uid}/t/{emplacement}.h = SHA-256 hexadécimal du jeton) et la demande qui le prouve le
 * consomme dans le même lot (docs/SECURITE.md § 16). Le QR ne porte PLUS la clé d'accès permanente
 * de la boîte : elle n'est remise qu'après acceptation, scellée.
 *
 * Les QR de la version 1 (`TESSERA1|…|clé d'accès`) sont reconnus pour être refusés proprement
 * (« QR périmé, demandez-en un nouveau ») : [read] rend [Reading.Outdated].
 */
object ContactQr {
    const val PREFIX = "TESSERA2"
    /** Préfixe des QR de la version 1 (clé d'accès permanente en clair) : refusés. */
    const val OUTDATED_PREFIX = "TESSERA1"
    /** Durée de validité d'un jeton, vérifiée par les règles (at + 5 min, heure serveur). */
    const val VALIDITY_MS = 5 * 60_000L
    /** Nombre d'emplacements de jetons actifs par compte (qrt/{uid}/t/0..2). */
    const val SLOTS = 3
    const val TOKEN_BYTES = 16

    private val enc = Base64.getUrlEncoder().withoutPadding()
    private val dec = Base64.getUrlDecoder()
    private val UID = Regex("^[A-Za-z0-9]{6,128}$")
    /** 16 octets en base64url sans remplissage : exactement 22 caractères (règle demandeQr). */
    private val TOKEN = Regex("^[A-Za-z0-9_-]{22}$")
    private val HASH = Regex("^[0-9a-f]{64}$")
    private val random = SecureRandom()

    class Parsed(val uid: String, val handle: String, val identityKey: ByteArray, val slot: Int, val token: String) {
        /** Empreinte du jeton = identifiant de la demande req/{uid}/items/{hash}. */
        val tokenHash: String get() = tokenHash(token)
    }

    sealed class Reading {
        class Valid(val qr: Parsed) : Reading()
        /** QR Luzelle de la version 1 : à refuser avec « QR périmé, demandez-en un nouveau ». */
        object Outdated : Reading()
        object Invalid : Reading()
    }

    fun format(uid: String, handle: String, identityKey: ByteArray, slot: Int, token: String): String {
        require(UID.matches(uid) && Schema.HANDLE_REGEX.matches(handle))
        require(identityKey.size == Schema.IDENTITY_KEY_SIZE)
        require(slot in 0 until SLOTS && TOKEN.matches(token))
        return listOf(PREFIX, uid, handle, enc.encodeToString(identityKey), slot.toString(), token).joinToString("|")
    }

    /** Lecture complète : valide, périmé (version 1) ou étranger/altéré. */
    fun read(payload: String): Reading {
        val p = payload.trim().split('|')
        if (p.firstOrNull() == OUTDATED_PREFIX) return Reading.Outdated
        return runCatching {
            require(p.size == 6 && p[0] == PREFIX)
            require(UID.matches(p[1]) && Schema.HANDLE_REGEX.matches(p[2]))
            val ik = dec.decode(p[3])
            require(ik.size == Schema.IDENTITY_KEY_SIZE)
            require(p[4].length == 1)
            val slot = p[4][0] - '0'
            require(slot in 0 until SLOTS)
            // Écriture canonique exigée (le décodeur Java tolère des bits de remplissage non nuls).
            require(TOKEN.matches(p[5]) && enc.encodeToString(dec.decode(p[5])) == p[5])
            Reading.Valid(Parsed(p[1], p[2], ik, slot, p[5])) as Reading
        }.getOrDefault(Reading.Invalid)
    }

    /** null si ce n'est pas un QR Luzelle version 2 valide (préfixe, uid, pseudo, clé, emplacement, jeton). */
    fun parse(payload: String): Parsed? = (read(payload) as? Reading.Valid)?.qr

    fun isOutdated(payload: String): Boolean = read(payload) is Reading.Outdated

    /** Nouveau jeton aléatoire de 128 bits (base64url, 22 caractères). */
    fun newToken(): String = ByteArray(TOKEN_BYTES).also { random.nextBytes(it) }.let { enc.encodeToString(it) }

    /** SHA-256 du jeton (UTF-8), en hexadécimal minuscule : `hashing.sha256(q).toHexString().lower()` des règles. */
    fun tokenHash(token: String): String =
        MessageDigest.getInstance("SHA-256").digest(token.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    fun isTokenHash(h: String): Boolean = HASH.matches(h)

    /** Le jeton [token] est-il bien celui dont [hash] est l'empreinte (comparaison à temps constant) ? */
    fun proves(token: String, hash: String): Boolean =
        TOKEN.matches(token) && isTokenHash(hash) &&
            MessageDigest.isEqual(tokenHash(token).toByteArray(), hash.toByteArray())

    /** Secondes restantes avant expiration (bornées à [0, 300]) : compte à rebours de l'écran. */
    fun secondsLeft(expiresAtMs: Long, nowMs: Long): Int =
        ((expiresAtMs - nowMs + 999) / 1000).coerceIn(0L, VALIDITY_MS / 1000).toInt()
}
