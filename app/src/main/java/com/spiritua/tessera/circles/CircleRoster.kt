package com.spiritua.tessera.circles

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.util.Base64

/** Personne de la composition signée : uid, clé d'identité (base64, 33 octets), statut (m = membre, i = invité). */
@Serializable
data class RosterSlot(val u: String, val k: String, val s: String)

/** Corps signé : Cercle, responsable, version (≥ 1, croissante), date, personnes triées par uid. */
@Serializable
data class RosterBody(val c: String, val o: String, val v: Long, val t: Long, val p: List<RosterSlot>)

/**
 * Composition d'un Cercle SIGNÉE par son responsable (AUD-03). Code pur (tests JVM : CircleRosterTest).
 *
 * Le serveur ne fait plus autorité sur « qui reçoit les messages du Cercle » :
 *  - le responsable signe (XEdDSA, clé d'identité) la liste versionnée des membres ET des invités, avec
 *    la clé d'identité de chacun : les membres qui ne sont pas des contacts ne sont plus pris au serveur ;
 *  - chaque membre vérifie la signature avec la clé ÉPINGLÉE du responsable (contact, ou responsable
 *    de la dernière liste acceptée en cas de passation), refuse toute version inférieure à la plus haute
 *    déjà acceptée (plancher anti-rejeu) et toute liste différente pour une même version ;
 *  - un uid présent sur le serveur mais absent de la liste signée (membre fantôme) ne reçoit RIEN : son
 *    emplacement est rempli d'aléa et une alerte est affichée.
 */
object CircleRoster {
    const val MEMBER = "m"
    const val INVITED = "i"
    private const val DOMAIN = "tessera/cercle/composition/v1\n"
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = false }
    private val b64 = Base64.getEncoder()
    private val b64d = Base64.getDecoder()

    /** Octets canoniques signés et transmis. [members] et [invited] : uid → clé d'identité (33 octets). */
    fun encode(cid: String, owner: String, version: Long, timeMs: Long, members: Map<String, ByteArray>, invited: Map<String, ByteArray>): ByteArray {
        require(version >= 1) { "version invalide" }
        require(owner in members) { "le responsable doit être membre" }
        require(members.keys.none { it in invited }) { "membre et invité à la fois" }
        require(members.size + invited.size <= CircleRules.MAX) { "trop de personnes" }
        val slots = (members.map { (u, k) -> Triple(u, k, MEMBER) } + invited.map { (u, k) -> Triple(u, k, INVITED) })
            .sortedBy { it.first }
            .map { (u, k, s) ->
                require(k.size == 33) { "clé invalide" }
                RosterSlot(u, b64.encodeToString(k), s)
            }
        return json.encodeToString(RosterBody.serializer(), RosterBody(cid, owner, version, timeMs, slots)).toByteArray(Charsets.UTF_8)
    }

    fun signedMessage(roster: ByteArray): ByteArray = DOMAIN.toByteArray(Charsets.UTF_8) + roster

    fun parse(roster: ByteArray): RosterBody? = runCatching {
        json.decodeFromString(RosterBody.serializer(), roster.toString(Charsets.UTF_8))
    }.getOrNull()

    /** Composition vérifiée. */
    class Accepted(val body: RosterBody, val members: Map<String, ByteArray>, val invited: Map<String, ByteArray>) {
        val owner: String get() = body.o
        val version: Long get() = body.v
        /** Personnes autorisées par le responsable (membres et invités) et leur clé signée. */
        val authorized: Map<String, ByteArray> get() = members + invited
    }

    sealed interface Verdict {
        data class Valid(val roster: Accepted) : Verdict
        /** Signature absente ou fausse (liste écrite par le serveur ou par un autre que le responsable). */
        data object BadSignature : Verdict
        /** Autre Cercle, responsable hors liste, doublons, clés invalides, trop de personnes. */
        data object Malformed : Verdict
        /** Version inférieure au plancher, ou même version avec un contenu différent. */
        data class Rollback(val floor: Long, val got: Long) : Verdict
    }

    /**
     * @param signerKey clé ÉPINGLÉE de celui qui doit avoir signé : responsable de la liste acceptée
     *   précédente (passation comprise), sinon responsable connu comme contact (invitation).
     * @param floor plus haute version déjà acceptée (0 si aucune) ; [previous] = ses octets (même version ⇒ identiques).
     */
    fun verify(
        cid: String,
        roster: ByteArray,
        signature: ByteArray,
        signerKey: ByteArray,
        floor: Long,
        previous: ByteArray?,
        verify: (ByteArray, ByteArray, ByteArray) -> Boolean,
    ): Verdict {
        if (signature.size != 64 || signerKey.size != 33) return Verdict.BadSignature
        if (!runCatching { verify(signerKey, signedMessage(roster), signature) }.getOrDefault(false)) return Verdict.BadSignature
        val accepted = structure(cid, roster) ?: return Verdict.Malformed
        val v = accepted.version
        if (v < floor) return Verdict.Rollback(floor, v)
        if (v == floor && previous != null && !MessageDigest.isEqual(previous, roster)) return Verdict.Rollback(floor, v)
        return Verdict.Valid(accepted)
    }

    /**
     * Contrôles de forme seulement (sans signature) : sert à relire une liste DÉJÀ vérifiée et stockée
     * localement (magasin chiffré). Ne jamais l'appliquer à une liste reçue.
     */
    fun structure(cid: String, roster: ByteArray): Accepted? {
        val body = parse(roster) ?: return null
        if (body.c != cid || body.v < 1 || body.p.size > CircleRules.MAX) return null
        val members = LinkedHashMap<String, ByteArray>()
        val invited = LinkedHashMap<String, ByteArray>()
        for (slot in body.p) {
            if (slot.u.isBlank() || members.containsKey(slot.u) || invited.containsKey(slot.u)) return null
            val k = runCatching { b64d.decode(slot.k) }.getOrNull() ?: return null
            if (k.size != 33) return null
            when (slot.s) {
                MEMBER -> members[slot.u] = k
                INVITED -> invited[slot.u] = k
                else -> return null
            }
        }
        if (body.o !in members) return null
        return Accepted(body, members, invited)
    }

    /**
     * Clé qui doit signer la PROCHAINE liste : celle du responsable de la liste acceptée (une passation
     * est signée par l'ancien responsable ; la suivante, par le nouveau, dont la clé figure dans la liste).
     */
    fun signerFor(current: Accepted?): ByteArray? = current?.members?.get(current.owner)

    /** Répartition des destinataires d'un message : uid du serveur signés / non signés (fantômes). */
    data class Split(val recipients: List<String>, val unsigned: List<String>)

    fun split(serverMembers: List<String>, roster: Accepted, me: String): Split {
        val others = serverMembers.filter { it != me }.distinct()
        val (ok, ko) = others.partition { it in roster.authorized }
        return Split(ok, ko)
    }

    /** La composition signée diffère-t-elle de celle du serveur (le responsable doit signer une nouvelle version) ? */
    fun differs(roster: Accepted?, serverMembers: List<String>, serverInvited: List<String>): Boolean =
        roster == null || roster.members.keys != serverMembers.toSet() || roster.invited.keys != serverInvited.toSet()
}
