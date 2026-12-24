package com.spiritua.tessera.circles

import com.spiritua.tessera.R
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.crypto.Shamir
import com.spiritua.tessera.transport.Schema
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/*
 * Règles « côté téléphone » des Cercles, défis et partages : code pur Kotlin, testé en JVM
 * (app/src/test/.../circles). Le serveur vérifie la composition, les délais et l'usage unique ;
 * ici on vérifie tout ce qu'il ne peut pas voir (contenus scellés, signatures, parts Shamir).
 */

private fun sha256(b: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(b)

/** Messages de Cercle : un exemplaire scellé par membre, tous de la même taille, concaténés. */
object GroupEnvelope {
    val SLOT_SIZES = intArrayOf(256, 1024, 4096, 16384, 65536)
    private val random = SecureRandom()

    /**
     * Concatène les exemplaires dans l'ordre de [order] ; [mine] et [fillers] (uid absents de la
     * composition signée, AUD-03) reçoivent des octets aléatoires.
     */
    fun pack(order: List<String>, slots: Map<String, ByteArray>, mine: String, s: Int, fillers: Set<String> = emptySet()): ByteArray {
        require(s in SLOT_SIZES) { "palier inconnu : $s" }
        val out = ByteArray(order.size * s)
        order.forEachIndexed { i, uid ->
            val slot = if (uid == mine || uid in fillers) ByteArray(s).also { random.nextBytes(it) } else slots[uid]
                ?: throw IllegalArgumentException("exemplaire manquant")
            require(slot.size == s) { "exemplaire de taille ${slot.size} au lieu de $s" }
            slot.copyInto(out, i * s)
        }
        return out
    }

    /** Mon exemplaire, ou null si je ne figure pas parmi les destinataires ou si la forme est fausse. */
    fun slotFor(env: ByteArray, order: List<String>, s: Int, me: String): ByteArray? {
        if (s !in SLOT_SIZES || env.size != order.size * s) return null
        val i = order.indexOf(me)
        if (i < 0 || order.lastIndexOf(me) != i) return null
        return env.copyOfRange(i * s, (i + 1) * s)
    }
}

/**
 * Composition d'un Cercle (identique aux règles : 3 à 13 personnes). Limite : une pièce jointe a au plus
 * [Schema.MAX_BLOB_READERS] lecteurs déclarés, plus l'expéditeur. Un message au plus grand palier tient alors dans un
 * document Firestore (13 × 64 Kio = 832 Kio sur 1 Mio). Calcul complet : docs/CERCLES.md § 1.
 */
object CircleRules {
    const val MIN = 3
    const val MAX = Schema.MAX_BLOB_READERS + 1
    fun canCreate(invited: Collection<String>, me: String): Boolean =
        invited.size + 1 in MIN..MAX && me !in invited && invited.toSet().size == invited.size
    /** Taille maximale acceptée par les anciennes versions de l'appli (docs/CERCLES.md § 1 bis). */
    const val OLD_MAX = 8

    /** Vrai si passer de [before] à [after] personnes laisse de côté les membres restés sur une ancienne version. */
    fun needsUpdateWarning(before: Int, after: Int): Boolean = before <= OLD_MAX && after > OLD_MAX
    fun canInvite(members: Int, invited: Int, adding: Int): Boolean = members + invited + adding <= MAX
}

// ======================================================================== Défi puzzle

object ChallengeRules {
    /** Difficultés : nombre de pièces → (colonnes, lignes, rotation). */
    val LEVELS: Map<Int, Triple<Int, Int, Boolean>> = mapOf(
        12 to Triple(3, 4, false),
        20 to Triple(4, 5, false),
        30 to Triple(5, 6, true),
    )
    const val LIFETIME_MS = 24L * 60 * 60 * 1000

    /** Temps humainement impossible en dessous de 0,4 s par pièce : réponse rejetée. */
    fun minSolveMs(pieces: Int): Long = pieces * 400L

    enum class Verdict { OK, UNKNOWN, NOT_MINE, WRONG_SENDER, ALREADY, IMPOSSIBLE_TIME, EXPIRED }

    /** Ce que l'expéditeur sait de son défi. */
    data class Sent(val id: String, val to: String, val pieces: Int, val sentAt: Long, val fromMe: Boolean, val solvedMs: Long?)

    /**
     * Réponse reçue (scellée, donc authentifiée par la session Signal de [from]) :
     * acceptée seulement pour un défi que j'ai envoyé à [from], une seule fois, dans les 24 h,
     * avec un temps plausible.
     */
    fun checkResult(sent: Sent?, from: String, timeMs: Long, pieces: Int, now: Long): Verdict = when {
        sent == null -> Verdict.UNKNOWN
        !sent.fromMe -> Verdict.NOT_MINE
        sent.to != from -> Verdict.WRONG_SENDER
        sent.solvedMs != null -> Verdict.ALREADY
        now - sent.sentAt >= LIFETIME_MS || now < sent.sentAt - 5 * 60_000L -> Verdict.EXPIRED
        pieces != sent.pieces || timeMs < minSolveMs(sent.pieces) || timeMs > now - sent.sentAt + 60_000L -> Verdict.IMPOSSIBLE_TIME
        else -> Verdict.OK
    }

    fun format(ms: Long): String {
        val t = (ms + 500) / 1000
        return "%d:%02d".format(t / 60, t % 60)
    }
}

// ======================================================================== Coffre de Cercle

object VaultCrypto {
    private const val NONCE = 12
    private const val TAG_BITS = 128
    private val random = SecureRandom()
    private val SIZES = intArrayOf(256, 1024, 4096, 16384, 65536)

    /** nonce ‖ AES-256-GCM(clé, remplissage(clair)) : taille totale = un palier autorisé (règle enveloppe()). */
    fun seal(key: ByteArray, plain: ByteArray, aad: ByteArray): ByteArray {
        val size = SIZES.firstOrNull { it - NONCE - 16 >= plain.size + 1 } ?: throw IllegalArgumentException(Tr.s(R.string.contenu_trop_long))
        val padded = ByteArray(size - NONCE - 16)
        plain.copyInto(padded)
        padded[plain.size] = 0x80.toByte()
        val nonce = ByteArray(NONCE).also { random.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
        c.updateAAD(aad)
        val ct = c.doFinal(padded)
        padded.fill(0)
        return nonce + ct
    }

    /** @throws javax.crypto.AEADBadTagException si la clé reconstituée est fausse. */
    fun open(key: ByteArray, env: ByteArray, aad: ByteArray): ByteArray {
        require(env.size > NONCE + 16)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, env.copyOfRange(0, NONCE)))
        c.updateAAD(aad)
        val padded = c.doFinal(env, NONCE, env.size - NONCE)
        var i = padded.size - 1
        while (i >= 0 && padded[i] == 0.toByte()) i--
        require(i >= 0 && padded[i] == 0x80.toByte()) { "remplissage invalide" }
        val out = padded.copyOfRange(0, i)
        padded.fill(0)
        return out
    }

    fun aad(vid: String, version: Int): ByteArray = "tessera/coffre/v1|$vid|$version".toByteArray()

    /** Engagement sur chaque part (SHA-256 de x ‖ y), distribué à tous : une part falsifiée se voit. */
    fun commitment(share: Shamir.Share): ByteArray = sha256(share.encode())
}

object VaultRules {
    /** Membres d'un coffre (règle vaults : m de 3 à 12) : limite propre, inférieure à celle des Cercles. */
    const val MAX_MEMBERS = 12

    enum class Verdict { OK, WRONG_OPENING, NOT_MEMBER, WRONG_INDEX, DUPLICATE, BAD_COMMITMENT }

    /** Part reçue pour une ouverture. */
    data class Part(val vid: String, val oid: String, val x: Int, val share: ByteArray)

    /**
     * Une part n'est retenue que si elle porte sur CETTE ouverture (pas de rejeu d'une ouverture
     * précédente), vient du membre auquel l'abscisse x a été attribuée (x = rang dans [members] + 1),
     * n'a pas déjà été reçue, et correspond à l'engagement publié à la création du coffre.
     */
    fun checkPart(
        part: Part,
        sender: String,
        vid: String,
        oid: String,
        members: List<String>,
        commitments: List<ByteArray>,
        received: Set<Int>,
    ): Verdict {
        if (part.vid != vid || part.oid != oid) return Verdict.WRONG_OPENING
        val idx = members.indexOf(sender)
        if (idx < 0) return Verdict.NOT_MEMBER
        if (part.x != idx + 1) return Verdict.WRONG_INDEX
        if (part.x in received) return Verdict.DUPLICATE
        val share = runCatching { Shamir.Share.decode(part.share) }.getOrNull() ?: return Verdict.BAD_COMMITMENT
        if (share.x != part.x) return Verdict.WRONG_INDEX
        val expected = commitments.getOrNull(idx) ?: return Verdict.BAD_COMMITMENT
        if (!MessageDigest.isEqual(VaultCrypto.commitment(share), expected)) return Verdict.BAD_COMMITMENT
        return Verdict.OK
    }
}

// ======================================================================== Partage avec consentement

object ShareFingerprint {
    /**
     * Empreinte d'un contenu partagé, calculable à l'identique chez l'auteur, le demandeur et le
     * destinataire final : identifiant serveur du message d'origine, type, et contenu (texte, ou
     * référence complète de la pièce jointe : blob, clé, nonce).
     */
    fun of(serverMid: String, kind: String, vararg parts: String?): ByteArray {
        val bos = ByteArrayOutputStream()
        DataOutputStream(bos).use { out ->
            out.writeUTF("tessera/partage/v1")
            out.writeUTF(serverMid)
            out.writeUTF(kind)
            for (p in parts) {
                val b = (p ?: "").toByteArray(Charsets.UTF_8)
                out.writeInt(b.size)
                out.write(b)
            }
        }
        return sha256(bos.toByteArray())
    }
}
