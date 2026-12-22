package com.spiritua.tessera.calls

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

    data class SasEmoji(val glyph: String, val name: String)

    /** 64 emojis faciles à nommer à voix haute (même principe que la vérification par emojis de Matrix). */
    val SAS_EMOJIS: List<SasEmoji> = listOf(
        "🐶" to "chien", "🐱" to "chat", "🦁" to "lion", "🐎" to "cheval", "🦄" to "licorne", "🐷" to "cochon",
        "🐘" to "éléphant", "🐰" to "lapin", "🐼" to "panda", "🐓" to "coq", "🐧" to "manchot", "🐢" to "tortue",
        "🐟" to "poisson", "🐙" to "pieuvre", "🦋" to "papillon", "🌷" to "tulipe", "🌳" to "arbre", "🌵" to "cactus",
        "🍄" to "champignon", "🌏" to "globe", "🌙" to "lune", "☁️" to "nuage", "🔥" to "feu", "🍌" to "banane",
        "🍎" to "pomme", "🍓" to "fraise", "🌽" to "maïs", "🍕" to "pizza", "🎂" to "gâteau", "❤️" to "cœur",
        "😀" to "sourire", "🤖" to "robot", "🎩" to "chapeau", "👓" to "lunettes", "🔧" to "clé à molette", "🎅" to "père Noël",
        "👍" to "pouce", "☂️" to "parapluie", "⌛" to "sablier", "⏰" to "réveil", "🎁" to "cadeau", "💡" to "ampoule",
        "📕" to "livre", "✏️" to "crayon", "📎" to "trombone", "✂️" to "ciseaux", "🔒" to "cadenas", "🔑" to "clé",
        "🔨" to "marteau", "☎️" to "téléphone", "🏁" to "drapeau", "🚂" to "train", "🚲" to "vélo", "✈️" to "avion",
        "🚀" to "fusée", "🏆" to "trophée", "⚽" to "ballon", "🎸" to "guitare", "🎺" to "trompette", "🔔" to "cloche",
        "⚓" to "ancre", "🎧" to "casque", "📁" to "dossier", "📌" to "punaise",
    ).map { (g, n) -> SasEmoji(g, n) }
}
