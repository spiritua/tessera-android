package com.spiritua.tessera.calls

import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.R
import androidx.annotation.StringRes
import java.security.MessageDigest

/**
 * Protocole de signalisation des appels (pur Kotlin, testé sans Android).
 *
 * Tout passe dans des messages scellés Signal (SealedContent kind = "call") déposés dans la boîte du
 * contact : le serveur ne voit qu'une enveloppe opaque de taille fixe. ICE « non ruisselant » : chaque
 * SDP part une fois la collecte des candidats terminée, donc un appel coûte 2 messages (offre, réponse),
 * plus un message de fin seulement si le canal de données chiffré n'est pas (encore) ouvert.
 *
 * Authenticité : l'offre et la réponse sont authentifiées par la session Signal du contact (clé épinglée).
 * L'empreinte DTLS (a=fingerprint) qu'elles portent est imposée par WebRTC pendant la poignée de main
 * DTLS-SRTP : un relais qui injecterait son propre certificat serait rejeté. Les 4 emojis de
 * vérification, dérivés des deux empreintes, permettent en plus de le confirmer de vive voix.
 */
object CallSignal {
    const val OFFER = "offer"
    const val ANSWER = "answer"
    const val END = "end"

    // Raisons de fin
    const val HANGUP = "hangup"
    const val REJECT = "reject"
    const val BUSY = "busy"
    const val TIMEOUT = "timeout"

    /** Une offre plus vieille ne sonne plus : elle devient « appel manqué ». */
    const val RING_MAX_AGE_MS = 50_000L
    /** Durée de sonnerie (appelant comme appelé). */
    const val RING_TIMEOUT_MS = 45_000L
    /** Tolérance d'horloge (téléphone en avance sur le serveur). */
    const val CLOCK_SKEW_MS = 30_000L

    /** Identifiant d'appel : 16 à 64 caractères base64url (aléatoire, 128 bits minimum). */
    private val CALL_ID = Regex("^[A-Za-z0-9_-]{16,64}$")

    /** Taille maximale acceptée pour un SDP reçu (l'enveloppe scellée la plus grande fait 64 Kio). */
    const val MAX_SDP_CHARS = 48_000

    fun validCallId(id: String?): Boolean = id != null && CALL_ID.matches(id)

    /** L'offre déposée à [sentAt] (heure serveur) peut-elle encore sonner à [now] ? */
    fun canRing(sentAt: Long, now: Long): Boolean = now - sentAt in -CLOCK_SKEW_MS..RING_MAX_AGE_MS

    /**
     * Empreinte DTLS (sha-256) d'un SDP, normalisée en hexadécimal minuscule sans séparateurs.
     * Toutes les lignes a=fingerprint doivent être identiques (un seul certificat par connexion) ;
     * sinon, ou si aucune n'est en sha-256, null (appel refusé).
     */
    fun dtlsFingerprint(sdp: String): String? {
        val prints = sdp.lineSequence()
            .map { it.trim() }
            .filter { it.startsWith("a=fingerprint:", ignoreCase = true) }
            .map { it.substringAfter(':').trim() }
            .toList()
        if (prints.isEmpty()) return null
        val normalized = prints.map { line ->
            val parts = line.split(' ', limit = 2)
            if (parts.size != 2 || !parts[0].equals("sha-256", ignoreCase = true)) return null
            val hex = parts[1].trim().replace(":", "").lowercase()
            if (!Regex("^[0-9a-f]{64}$").matches(hex)) return null
            hex
        }.distinct()
        return normalized.singleOrNull()
    }

    /** Le SDP exige-t-il bien DTLS-SRTP (profil UDP/TLS/RTP/SAVPF sur chaque ligne m= audio/vidéo) ? */
    fun requiresDtlsSrtp(sdp: String): Boolean {
        val media = sdp.lineSequence().map { it.trim() }.filter { it.startsWith("m=audio") || it.startsWith("m=video") }.toList()
        return media.isNotEmpty() && media.all { it.contains("UDP/TLS/RTP/SAVPF") }
    }

    /**
     * 4 emojis de vérification, identiques des deux côtés : SHA-256 de (version, appel, empreinte de
     * l'offre, empreinte de la réponse) ; 6 bits par emoji parmi 64. Une attaque de l'homme du milieu
     * donnerait des empreintes différentes de chaque côté, donc (sauf 1 chance sur 16 millions) des emojis différents.
     */
    fun verificationEmojis(callId: String, offerFingerprint: String, answerFingerprint: String): List<SasEmoji> {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("tessera/appel/sas/v1|$callId|$offerFingerprint|$answerFingerprint".toByteArray())
        val bits = ((digest[0].toInt() and 0xFF) shl 16) or ((digest[1].toInt() and 0xFF) shl 8) or (digest[2].toInt() and 0xFF)
        return (0 until 4).map { i -> SAS_EMOJIS[(bits shr (18 - 6 * i)) and 0x3F] }
    }

    data class SasEmoji(val glyph: String, @StringRes val nameRes: Int) {
        /** Nom à prononcer, dans la langue de l'appli. */
        val name: String get() = Tr.s(nameRes)
    }

    /** 64 emojis faciles à nommer à voix haute (même principe que la vérification par emojis de Matrix). */
    val SAS_EMOJIS: List<SasEmoji> = listOf(
        "🐶" to R.string.sas_chien, "🐱" to R.string.sas_chat, "🦁" to R.string.sas_lion, "🐎" to R.string.sas_cheval, "🦄" to R.string.sas_licorne, "🐷" to R.string.sas_cochon,
        "🐘" to R.string.sas_elephant, "🐰" to R.string.sas_lapin, "🐼" to R.string.sas_panda, "🐓" to R.string.sas_coq, "🐧" to R.string.sas_manchot, "🐢" to R.string.sas_tortue,
        "🐟" to R.string.sas_poisson, "🐙" to R.string.sas_pieuvre, "🦋" to R.string.sas_papillon, "🌷" to R.string.sas_tulipe, "🌳" to R.string.sas_arbre, "🌵" to R.string.sas_cactus,
        "🍄" to R.string.sas_champignon, "🌏" to R.string.sas_globe, "🌙" to R.string.sas_lune, "☁️" to R.string.sas_nuage, "🔥" to R.string.sas_feu, "🍌" to R.string.sas_banane,
        "🍎" to R.string.sas_pomme, "🍓" to R.string.sas_fraise, "🌽" to R.string.sas_mais, "🍕" to R.string.sas_pizza, "🎂" to R.string.sas_gateau, "❤️" to R.string.sas_coeur,
        "😀" to R.string.sas_sourire, "🤖" to R.string.sas_robot, "🎩" to R.string.sas_chapeau, "👓" to R.string.sas_lunettes, "🔧" to R.string.sas_cle_a_molette, "🎅" to R.string.sas_pere_noel,
        "👍" to R.string.sas_pouce, "☂️" to R.string.sas_parapluie, "⌛" to R.string.sas_sablier, "⏰" to R.string.sas_reveil, "🎁" to R.string.sas_cadeau, "💡" to R.string.sas_ampoule,
        "📕" to R.string.sas_livre, "✏️" to R.string.sas_crayon, "📎" to R.string.sas_trombone, "✂️" to R.string.sas_ciseaux, "🔒" to R.string.sas_cadenas, "🔑" to R.string.sas_cle,
        "🔨" to R.string.sas_marteau, "☎️" to R.string.sas_telephone, "🏁" to R.string.sas_drapeau, "🚂" to R.string.sas_train, "🚲" to R.string.sas_velo, "✈️" to R.string.sas_avion,
        "🚀" to R.string.sas_fusee, "🏆" to R.string.sas_trophee, "⚽" to R.string.sas_ballon, "🎸" to R.string.sas_guitare, "🎺" to R.string.sas_trompette, "🔔" to R.string.sas_cloche,
        "⚓" to R.string.sas_ancre, "🎧" to R.string.sas_casque, "📁" to R.string.sas_dossier, "📌" to R.string.sas_punaise,
    ).map { (g, n) -> SasEmoji(g, n) }
}
