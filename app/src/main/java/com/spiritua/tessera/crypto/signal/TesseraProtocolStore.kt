package com.spiritua.tessera.crypto.signal

import com.spiritua.tessera.security.EncryptedFileStore
import org.signal.libsignal.protocol.IdentityKey
import org.signal.libsignal.protocol.IdentityKeyPair
import org.signal.libsignal.protocol.InvalidKeyIdException
import org.signal.libsignal.protocol.NoSessionException
import org.signal.libsignal.protocol.ReusedBaseKeyException
import org.signal.libsignal.protocol.SignalProtocolAddress
import org.signal.libsignal.protocol.ecc.ECPublicKey
import org.signal.libsignal.protocol.state.IdentityKeyStore
import org.signal.libsignal.protocol.state.KyberPreKeyRecord
import org.signal.libsignal.protocol.state.KyberPreKeyStore
import org.signal.libsignal.protocol.state.PreKeyRecord
import org.signal.libsignal.protocol.state.PreKeyStore
import org.signal.libsignal.protocol.state.SessionRecord
import org.signal.libsignal.protocol.state.SessionStore
import org.signal.libsignal.protocol.state.SignedPreKeyRecord
import org.signal.libsignal.protocol.state.SignedPreKeyStore
import java.security.MessageDigest
import java.util.Base64

/** Stockage brut clé → octets utilisé par le magasin Signal (fichier chiffré, ou mémoire pour l'auto-test). */
interface KeyValueBackend {
    fun get(key: String): ByteArray?
    fun put(key: String, value: ByteArray)
    fun remove(key: String)
    fun contains(key: String): Boolean
    fun keys(prefix: String): List<String>
    fun wipe()
    /** Plusieurs entrées d'un coup (une seule réécriture chiffrée du fichier). */
    fun putAll(entries: Map<String, ByteArray>) { entries.forEach { (k, v) -> put(k, v) } }
}

class FileBackend(private val store: EncryptedFileStore) : KeyValueBackend {
    override fun get(key: String) = store.get(key)
    override fun put(key: String, value: ByteArray) = store.put(key, value)
    override fun remove(key: String) = store.remove(key)
    override fun contains(key: String) = store.contains(key)
    override fun keys(prefix: String) = store.keys(prefix)
    override fun wipe() = store.wipe()
    override fun putAll(entries: Map<String, ByteArray>) = store.putAll(entries)
}

class MemoryBackend : KeyValueBackend {
    private val map = LinkedHashMap<String, ByteArray>()
    @Synchronized override fun get(key: String) = map[key]?.copyOf()
    @Synchronized override fun put(key: String, value: ByteArray) { map[key] = value.copyOf() }
    @Synchronized override fun remove(key: String) { map.remove(key) }
    @Synchronized override fun contains(key: String) = map.containsKey(key)
    @Synchronized override fun keys(prefix: String) = map.keys.filter { it.startsWith(prefix) }
    @Synchronized override fun wipe() { map.clear() }
}

/**
 * Magasin de l'état du protocole Signal (identité, pré-clés, pré-clés signées, pré-clés Kyber, sessions),
 * persistant et chiffré au repos. Implémente les interfaces libsignal une à une (pas SignalProtocolStore,
 * qui imposerait aussi les clés d'expéditeur de groupe, inutiles ici).
 *
 * Politique de confiance : « confiance à la première utilisation » ; un changement de clé d'identité
 * d'un contact est refusé à l'ENVOI tant que l'utilisateur ne l'a pas revérifié (affiché dans l'appli).
 */
class TesseraProtocolStore(private val kv: KeyValueBackend) :
    IdentityKeyStore, PreKeyStore, SignedPreKeyStore, KyberPreKeyStore, SessionStore {

    // ---------- Identité locale ----------

    fun hasLocalIdentity(): Boolean = kv.contains(K_IDENTITY) && kv.contains(K_REG_ID)

    fun saveLocalIdentity(pair: IdentityKeyPair, registrationId: Int) {
        kv.put(K_IDENTITY, pair.serialize())
        kv.put(K_REG_ID, registrationId.toString().toByteArray())
    }

    override fun getIdentityKeyPair(): IdentityKeyPair {
        val bytes = kv.get(K_IDENTITY) ?: throw IllegalStateException("identité locale absente")
        return IdentityKeyPair(bytes)
    }

    override fun getLocalRegistrationId(): Int =
        kv.get(K_REG_ID)?.toString(Charsets.UTF_8)?.toIntOrNull()
            ?: throw IllegalStateException("identifiant d'enregistrement absent")

    // ---------- Identités des contacts ----------

    override fun saveIdentity(address: SignalProtocolAddress, identityKey: IdentityKey): IdentityKeyStore.IdentityChange {
        val key = K_PEER_IDENTITY + addrKey(address)
        val previous = kv.get(key)
        val serialized = identityKey.serialize()
        return if (previous == null || MessageDigest.isEqual(previous, serialized)) {
            if (previous == null) kv.put(key, serialized)
            IdentityKeyStore.IdentityChange.NEW_OR_UNCHANGED
        } else {
            kv.put(key, serialized)
            kv.put(K_PEER_CHANGED + addrKey(address), byteArrayOf(1))
            IdentityKeyStore.IdentityChange.REPLACED_EXISTING
        }
    }

    override fun isTrustedIdentity(
        address: SignalProtocolAddress,
        identityKey: IdentityKey,
        direction: IdentityKeyStore.Direction,
    ): Boolean {
        val saved = kv.get(K_PEER_IDENTITY + addrKey(address)) ?: return true
        if (MessageDigest.isEqual(saved, identityKey.serialize())) return true
        // Clé différente : acceptée en réception (le message sera signalé), refusée à l'envoi.
        return direction == IdentityKeyStore.Direction.RECEIVING
    }

    override fun getIdentity(address: SignalProtocolAddress): IdentityKey? =
        kv.get(K_PEER_IDENTITY + addrKey(address))?.let { IdentityKey(it) }

    /** Remplace la clé épinglée d'un contact (confirmation explicite de l'utilisateur). */
    fun replaceIdentity(address: SignalProtocolAddress, identityKey: IdentityKey) =
        kv.put(K_PEER_IDENTITY + addrKey(address), identityKey.serialize())

    /** Oublie la clé d'un appareil lié (révoqué ou identifiant réattribué). */
    fun forgetIdentity(address: SignalProtocolAddress) {
        kv.remove(K_PEER_IDENTITY + addrKey(address))
        kv.remove(K_PEER_CHANGED + addrKey(address))
    }

    /** Vrai si la clé d'identité de ce contact a changé depuis la dernière vérification. */
    fun identityChanged(address: SignalProtocolAddress): Boolean = kv.contains(K_PEER_CHANGED + addrKey(address))

    fun markIdentityVerified(address: SignalProtocolAddress) = kv.remove(K_PEER_CHANGED + addrKey(address))

    // ---------- Pré-clés à usage unique ----------

    override fun loadPreKey(preKeyId: Int): PreKeyRecord {
        val bytes = kv.get(K_PREKEY + preKeyId) ?: throw InvalidKeyIdException("pré-clé inconnue : $preKeyId")
        return PreKeyRecord(bytes)
    }

    override fun storePreKey(preKeyId: Int, record: PreKeyRecord) = kv.put(K_PREKEY + preKeyId, record.serialize())

    override fun containsPreKey(preKeyId: Int): Boolean = kv.contains(K_PREKEY + preKeyId)

    override fun removePreKey(preKeyId: Int) = kv.remove(K_PREKEY + preKeyId)

    // ---------- Pré-clés signées ----------

    override fun loadSignedPreKey(signedPreKeyId: Int): SignedPreKeyRecord {
        val bytes = kv.get(K_SIGNED + signedPreKeyId)
            ?: throw InvalidKeyIdException("pré-clé signée inconnue : $signedPreKeyId")
        return SignedPreKeyRecord(bytes)
    }

    override fun loadSignedPreKeys(): List<SignedPreKeyRecord> =
        kv.keys(K_SIGNED).mapNotNull { k -> kv.get(k)?.let { SignedPreKeyRecord(it) } }

    override fun storeSignedPreKey(signedPreKeyId: Int, record: SignedPreKeyRecord) =
        kv.put(K_SIGNED + signedPreKeyId, record.serialize())

    override fun containsSignedPreKey(signedPreKeyId: Int): Boolean = kv.contains(K_SIGNED + signedPreKeyId)

    override fun removeSignedPreKey(signedPreKeyId: Int) = kv.remove(K_SIGNED + signedPreKeyId)

    // ---------- Pré-clés Kyber (post-quantiques) ----------

    override fun loadKyberPreKey(kyberPreKeyId: Int): KyberPreKeyRecord {
        val bytes = kv.get(K_KYBER + kyberPreKeyId)
            ?: throw InvalidKeyIdException("pré-clé Kyber inconnue : $kyberPreKeyId")
        return KyberPreKeyRecord(bytes)
    }

    override fun loadKyberPreKeys(): List<KyberPreKeyRecord> =
        kv.keys(K_KYBER).mapNotNull { k -> kv.get(k)?.let { KyberPreKeyRecord(it) } }

    override fun storeKyberPreKey(kyberPreKeyId: Int, record: KyberPreKeyRecord) =
        kv.put(K_KYBER + kyberPreKeyId, record.serialize())

    override fun containsKyberPreKey(kyberPreKeyId: Int): Boolean = kv.contains(K_KYBER + kyberPreKeyId)

    /**
     * Pré-clé Kyber « de dernier recours » (réutilisable) : on refuse qu'un même triplet
     * (Kyber, pré-clé signée, clé de base) serve deux fois (rejeu).
     */
    override fun markKyberPreKeyUsed(kyberPreKeyId: Int, signedPreKeyId: Int, baseKey: ECPublicKey) {
        if (kyberPreKeyId in 0..ONE_TIME_MAX_ID) {
            // Prékey Kyber à usage unique : détruite après usage.
            kv.remove(K_KYBER + kyberPreKeyId)
            return
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(baseKey.serialize())
        val tag = K_KYBER_USED + kyberPreKeyId + ":" + signedPreKeyId + ":" +
            Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
        if (kv.contains(tag)) throw ReusedBaseKeyException("clé de base déjà utilisée")
        kv.put(tag, byteArrayOf(1))
    }

    // ---------- Sessions ----------

    override fun loadSession(address: SignalProtocolAddress): SessionRecord =
        kv.get(K_SESSION + addrKey(address))?.let { SessionRecord(it) } ?: SessionRecord()

    override fun loadExistingSessions(addresses: List<SignalProtocolAddress>): List<SessionRecord> =
        addresses.map { a ->
            val bytes = kv.get(K_SESSION + addrKey(a)) ?: throw NoSessionException(a, "pas de session pour $a")
            SessionRecord(bytes)
        }

    override fun getSubDeviceSessions(name: String): List<Int> {
        val prefix = K_SESSION + name + "."
        return kv.keys(prefix).mapNotNull { it.removePrefix(prefix).toIntOrNull() }.filter { it != 1 }
    }

    override fun storeSession(address: SignalProtocolAddress, record: SessionRecord) =
        kv.put(K_SESSION + addrKey(address), record.serialize())

    override fun containsSession(address: SignalProtocolAddress): Boolean {
        val bytes = kv.get(K_SESSION + addrKey(address)) ?: return false
        return runCatching { SessionRecord(bytes).hasSenderChain() }.getOrDefault(false)
    }

    override fun deleteSession(address: SignalProtocolAddress) = kv.remove(K_SESSION + addrKey(address))

    override fun deleteAllSessions(name: String) {
        kv.keys(K_SESSION + name + ".").forEach { kv.remove(it) }
    }

    fun nextOneTimeId(): Int = kv.get(K_NEXT_OTK)?.toString(Charsets.UTF_8)?.toIntOrNull() ?: 0
    fun setNextOneTimeId(id: Int) = kv.put(K_NEXT_OTK, id.toString().toByteArray())

    /**
     * Enregistre d'un coup un lot de prékeys à usage unique (X25519 + Kyber) et le prochain identifiant :
     * une seule réécriture du magasin chiffré au lieu de deux par prékey (bogue « attente infinie »).
     */
    fun storeOneTimeBatch(ec: List<PreKeyRecord>, kyber: List<KyberPreKeyRecord>, nextId: Int) {
        val entries = LinkedHashMap<String, ByteArray>()
        ec.forEach { entries[K_PREKEY + it.id] = it.serialize() }
        kyber.forEach { entries[K_KYBER + it.id] = it.serialize() }
        entries[K_NEXT_OTK] = nextId.toString().toByteArray()
        kv.putAll(entries)
    }

    fun wipe() = kv.wipe()

    private fun addrKey(a: SignalProtocolAddress): String = a.name + "." + a.deviceId

    private companion object {
        const val K_IDENTITY = "id.pair"
        const val K_REG_ID = "id.reg"
        const val K_PEER_IDENTITY = "peer.id."
        const val K_PEER_CHANGED = "peer.changed."
        const val K_PREKEY = "pk."
        const val K_SIGNED = "spk."
        const val K_KYBER = "kpk."
        const val K_KYBER_USED = "kused."
        const val K_SESSION = "sess."
        const val K_NEXT_OTK = "otk.next"
        const val ONE_TIME_MAX_ID = 999
    }
}
