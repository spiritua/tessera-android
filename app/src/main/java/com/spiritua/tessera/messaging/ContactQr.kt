package com.spiritua.tessera.messaging

import com.spiritua.tessera.transport.Schema
import java.util.Base64

/**
 * Contenu du QR de contact (code pur, testé en JVM) :
 * `TESSERA1|uid|pseudo|clé d'identité (33 o, base64url)|clé d'accès de boîte (32 o, base64url)`.
 */
object ContactQr {
    const val PREFIX = "TESSERA1"
    private val enc = Base64.getUrlEncoder().withoutPadding()
    private val dec = Base64.getUrlDecoder()
    private val UID = Regex("^[A-Za-z0-9]{6,128}$")

    class Parsed(val uid: String, val handle: String, val identityKey: ByteArray, val accessKey: ByteArray)

    fun format(uid: String, handle: String, identityKey: ByteArray, accessKey: ByteArray): String {
        require(UID.matches(uid) && Schema.HANDLE_REGEX.matches(handle))
        require(identityKey.size == Schema.IDENTITY_KEY_SIZE && accessKey.size == 32)
        return listOf(PREFIX, uid, handle, enc.encodeToString(identityKey), enc.encodeToString(accessKey)).joinToString("|")
    }

    /** null si ce n'est pas un QR Luciole valide (préfixe, uid, pseudo, tailles de clés). */
    fun parse(payload: String): Parsed? = runCatching {
        val p = payload.trim().split('|')
        require(p.size == 5 && p[0] == PREFIX)
        require(UID.matches(p[1]) && Schema.HANDLE_REGEX.matches(p[2]))
        val ik = dec.decode(p[3])
        val ak = dec.decode(p[4])
        require(ik.size == Schema.IDENTITY_KEY_SIZE && ak.size == 32)
        Parsed(p[1], p[2], ik, ak)
    }.getOrNull()
}
