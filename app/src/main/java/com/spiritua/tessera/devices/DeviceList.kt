package com.spiritua.tessera.devices

import com.spiritua.tessera.R
import com.spiritua.tessera.i18n.Tr
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.Base64

/** Appareil lié publié dans la liste signée : identifiant (2 à 5), clé d'identité propre, date d'ajout. */
@Serializable
data class DeviceEntry(val i: Int, val k: String, val a: Long)

/**
 * Corps de la liste d'appareils d'un compte (devs/{uid}.l) : uid, version, date, appareils liés.
 * L'appareil principal (identifiant 1) n'y figure pas : c'est la clé publiée dans keys/{uid}, celle
 * des numéros de sécurité. Aucun nom d'appareil ici (le serveur lit ce document) : les noms ne
 * voyagent que chiffrés, vers les appareils du même compte.
 */
@Serializable
data class DeviceListBody(val u: String, val v: Long, val t: Long, val d: List<DeviceEntry>)

/**
 * Liste des appareils liés, SIGNÉE par la clé d'identité de l'appareil principal (XEdDSA).
 * Code pur (tests JVM : DeviceListTest). La vérification est faite par chaque client :
 *  - signature valide pour la clé d'identité épinglée du compte (contact) ou du compte lui-même ;
 *  - uid et version signés = ceux du document (pas de liste d'un autre compte, pas de version maquillée) ;
 *  - version ≥ plus haute version déjà vue (anti-retour arrière : un appareil révoqué ne revient pas) ;
 *  - au plus 4 appareils, identifiants 2 à 5 distincts, clés de 33 octets.
 */
object DeviceList {
    const val PRIMARY_ID = 1
    val LINKED_IDS = 2..5
    const val MAX_LINKED = 4
    private const val DOMAIN = "tessera/appareils/v1\n"

    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = false }
    private val b64 = Base64.getEncoder()
    private val b64d = Base64.getDecoder()

    /** Octets canoniques (appareils triés par identifiant) : ce sont eux qui sont signés et stockés. */
    fun encode(uid: String, version: Long, timeMs: Long, devices: Map<Int, ByteArray>, addedAt: Map<Int, Long> = emptyMap()): ByteArray {
        require(devices.size <= MAX_LINKED) { Tr.s(R.string.n4_appareils_lies_au_plus) }
        val entries = devices.toSortedMap().map { (id, ik) ->
            require(id in LINKED_IDS && ik.size == 33) { "appareil invalide" }
            DeviceEntry(id, b64.encodeToString(ik), addedAt[id] ?: timeMs)
        }
        return json.encodeToString(DeviceListBody.serializer(), DeviceListBody(uid, version, timeMs, entries)).toByteArray(Charsets.UTF_8)
    }

    /** Message réellement signé : séparation de domaine + octets de la liste. */
    fun signedMessage(list: ByteArray): ByteArray = DOMAIN.toByteArray(Charsets.UTF_8) + list

    fun parse(list: ByteArray): DeviceListBody? = runCatching {
        json.decodeFromString(DeviceListBody.serializer(), list.toString(Charsets.UTF_8))
    }.getOrNull()

    sealed interface Verdict {
        /** Liste authentique : appareils liés (identifiant → clé d'identité). */
        data class Valid(val body: DeviceListBody, val devices: Map<Int, ByteArray>) : Verdict
        /** Signature absente ou fausse : liste écrite par le serveur ou par un voleur de compte. */
        data object BadSignature : Verdict
        /** Liste d'un autre compte, version maquillée, appareils invalides. */
        data object Malformed : Verdict
        /** Ancienne liste rejouée (un appareil révoqué reviendrait). */
        data class Rollback(val seen: Long, val got: Long) : Verdict
    }

    /**
     * @param docVersion champ v du document (doit égaler la version signée).
     * @param minVersion plus haute version déjà acceptée pour ce compte (0 si aucune).
     * @param verify vérification XEdDSA (clé d'identité, message, signature).
     */
    fun verify(
        uid: String,
        list: ByteArray,
        signature: ByteArray,
        docVersion: Long,
        accountIdentityKey: ByteArray,
        minVersion: Long,
        verify: (ByteArray, ByteArray, ByteArray) -> Boolean,
    ): Verdict {
        if (signature.size != 64 || accountIdentityKey.size != 33) return Verdict.BadSignature
        if (!runCatching { verify(accountIdentityKey, signedMessage(list), signature) }.getOrDefault(false)) return Verdict.BadSignature
        val body = parse(list) ?: return Verdict.Malformed
        if (body.u != uid || body.v != docVersion || body.v < 1) return Verdict.Malformed
        if (body.d.size > MAX_LINKED) return Verdict.Malformed
        val devices = LinkedHashMap<Int, ByteArray>()
        for (e in body.d) {
            if (e.i !in LINKED_IDS || devices.containsKey(e.i)) return Verdict.Malformed
            val ik = runCatching { b64d.decode(e.k) }.getOrNull() ?: return Verdict.Malformed
            if (ik.size != 33) return Verdict.Malformed
            devices[e.i] = ik
        }
        if (body.v < minVersion) return Verdict.Rollback(minVersion, body.v)
        return Verdict.Valid(body, devices)
    }

    /** Plus petit identifiant libre (2 à 5), ou null si 4 appareils sont déjà liés. */
    fun freeId(current: Set<Int>): Int? = LINKED_IDS.firstOrNull { it !in current }
}
