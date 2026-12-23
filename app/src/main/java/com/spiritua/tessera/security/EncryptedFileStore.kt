package com.spiritua.tessera.security

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.security.SecureRandom

/**
 * Petit magasin clé → octets, entièrement chiffré au repos (AES-256-GCM). Écriture atomique
 * (fichier temporaire puis renommage).
 *
 * Couche 1 par enveloppe (format « TSE1 ») : une clé de données de 32 octets (DEK), tirée au hasard
 * pour ce fichier, est chiffrée par la clé matérielle [KeystoreVault] (StrongBox si disponible) ; le
 * contenu est chiffré en logiciel par cette DEK. Ainsi chaque écriture ne fait passer que 32 octets
 * par la puce, au lieu du fichier entier : avec StrongBox (quelques dizaines de Kio/s), réécrire un
 * magasin Signal de plusieurs centaines de Kio à chaque prékey rendait l'inscription interminable
 * (bogue « attente infinie » du 23/12/2026). L'ancien format (fichier entier chiffré par la clé
 * matérielle) reste lisible et est réécrit au nouveau format à la première écriture.
 *
 * Utilisé pour le magasin de clés Signal, l'empreinte du code secret et l'état du compte.
 */
class EncryptedFileStore(
    private val file: File,
    private val purpose: String,
    /** Seconde couche (clé du coffre local, AUD-04) pour les magasins sensibles ; null = couche 1 seule. */
    private val layer: SecondLayer? = null,
    /** Clé matérielle (injectable pour les tests JVM). */
    private val hw: HardwareCipher = KeystoreHardwareCipher,
) {
    private val lock = Any()
    private var cache: MutableMap<String, ByteArray>? = null
    /** DEK du fichier (en clair, en mémoire tant que le contenu l'est aussi) et sa forme chiffrée par la puce. */
    private var dek: ByteArray? = null
    private var wrappedDek: ByteArray? = null

    private fun loaded(): MutableMap<String, ByteArray> {
        cache?.let { return it }
        val map = LinkedHashMap<String, ByteArray>()
        if (file.exists()) {
            val outer = openOuter(file.readBytes())
            val plain = unwrapInner(outer)
            DataInputStream(ByteArrayInputStream(plain)).use { input ->
                val version = input.readInt()
                require(version == VERSION) { "version de magasin inconnue : $version" }
                val count = input.readInt()
                repeat(count) {
                    val key = input.readUTF()
                    val len = input.readInt()
                    val value = ByteArray(len)
                    input.readFully(value)
                    map[key] = value
                }
            }
            plain.fill(0)
        }
        cache = map
        return map
    }

    private fun flush(map: Map<String, ByteArray>) {
        val bos = ByteArrayOutputStream()
        DataOutputStream(bos).use { out ->
            out.writeInt(VERSION)
            out.writeInt(map.size)
            for ((k, v) in map) {
                out.writeUTF(k)
                out.writeInt(v.size)
                out.write(v)
            }
        }
        val plain = bos.toByteArray()
        val inner = wrapInner(plain)
        plain.fill(0)
        val blob = sealOuter(inner)
        inner.fill(0)
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeBytes(blob)
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }

    /** Couche 1, lecture : enveloppe « TSE1 » (DEK chiffrée par la puce) ou ancien format (fichier entier). */
    private fun openOuter(raw: ByteArray): ByteArray {
        if (raw.size > OUTER_MAGIC.size + 4 && raw.copyOfRange(0, OUTER_MAGIC.size).contentEquals(OUTER_MAGIC)) {
            val parsed = runCatching {
                val len = ((raw[4].toInt() and 0xFF) shl 8) or (raw[5].toInt() and 0xFF)
                require(len in 29..512 && raw.size > 6 + len)
                val wrapped = raw.copyOfRange(6, 6 + len)
                val key = hw.decrypt(wrapped, aadDek())
                require(key.size == 32)
                val body = VaultKeys.open(key, raw.copyOfRange(6 + len, raw.size), aadBody())
                Triple(key, wrapped, body)
            }.getOrNull()
            if (parsed != null) {
                dek = parsed.first; wrappedDek = parsed.second
                return parsed.third
            }
            // Ancien fichier dont l'IV aléatoire commencerait par « TSE1 » (1 chance sur 2^32) : on retente ci-dessous.
        }
        return hw.decrypt(raw, purpose.toByteArray())
    }

    /** Couche 1, écriture : toujours au format « TSE1 » ; la DEK n'est chiffrée par la puce qu'une fois. */
    private fun sealOuter(inner: ByteArray): ByteArray {
        val k0 = dek
        val w0 = wrappedDek
        val key: ByteArray
        val wrapped: ByteArray
        if (k0 != null && w0 != null) {
            key = k0; wrapped = w0
        } else {
            key = ByteArray(32).also { SecureRandom().nextBytes(it) }
            wrapped = hw.encrypt(key, aadDek())
            require(wrapped.size in 29..512)
            dek = key; wrappedDek = wrapped
        }
        val body = VaultKeys.seal(key, inner, aadBody())
        val out = ByteArray(OUTER_MAGIC.size + 2 + wrapped.size + body.size)
        OUTER_MAGIC.copyInto(out, 0)
        out[4] = (wrapped.size shr 8).toByte(); out[5] = wrapped.size.toByte()
        wrapped.copyInto(out, 6)
        body.copyInto(out, 6 + wrapped.size)
        return out
    }

    private fun aadDek(): ByteArray = ("tessera/couche1/dek/" + purpose).toByteArray()
    private fun aadBody(): ByteArray = ("tessera/couche1/contenu/" + purpose).toByteArray()

    /**
     * Couche 2 : MAGIC ‖ AES-256-GCM(DK, contenu, AAD = usage). Sans couche 2 (ou ancien fichier
     * pendant la migration) : contenu tel quel.
     */
    private fun unwrapInner(outer: ByteArray): ByteArray {
        val l = layer ?: return outer
        if (outer.size >= MAGIC.size && outer.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) {
            val dk = l.key() ?: throw VaultLockedException()
            val plain = VaultKeys.open(dk, outer.copyOfRange(MAGIC.size, outer.size), aad2())
            outer.fill(0)
            return plain
        }
        // Ancien format (avant la couche 2) : accepté seulement tant que la migration n'est pas faite.
        if (!l.legacyAllowed()) throw SecurityException("ancien format refusé (retour arrière)")
        return outer
    }

    private fun wrapInner(plain: ByteArray): ByteArray {
        val l = layer ?: return plain.copyOf()
        val dk = l.key()
        if (dk == null) {
            if (l.legacyAllowed()) return plain.copyOf() // avant la création du code (inscription)
            throw VaultLockedException()
        }
        return MAGIC + VaultKeys.seal(dk, plain, aad2())
    }

    private fun aad2(): ByteArray = ("tessera/couche2/" + purpose).toByteArray()

    /** Migration : réécrit le fichier au format actuel (couche 2 si la clé du coffre est ouverte). */
    fun rewrite() {
        synchronized(lock) {
            if (!file.exists()) return
            flush(loaded())
        }
    }

    /** Oublie le contenu en mémoire (relu depuis le disque au prochain accès). */
    fun dropCache() {
        synchronized(lock) {
            cache?.values?.forEach { it.fill(0) }
            cache = null
            dek?.fill(0); dek = null; wrappedDek = null
        }
    }

    fun get(key: String): ByteArray? = synchronized(lock) { loaded()[key]?.copyOf() }

    fun contains(key: String): Boolean = synchronized(lock) { loaded().containsKey(key) }

    fun keys(prefix: String = ""): List<String> = synchronized(lock) { loaded().keys.filter { it.startsWith(prefix) } }

    fun put(key: String, value: ByteArray) {
        synchronized(lock) {
            val map = loaded()
            map[key] = value.copyOf()
            flush(map)
        }
    }

    /** Plusieurs entrées en UNE seule réécriture du fichier (ex. 200 prékeys à usage unique). */
    fun putAll(entries: Map<String, ByteArray>) {
        if (entries.isEmpty()) return
        synchronized(lock) {
            val map = loaded()
            for ((k, v) in entries) map[k] = v.copyOf()
            flush(map)
        }
    }

    fun remove(key: String) {
        synchronized(lock) {
            val map = loaded()
            if (map.remove(key) != null) {
                flush(map)
            }
        }
    }

    fun removePrefix(prefix: String) {
        synchronized(lock) {
            val map = loaded()
            val gone = map.keys.filter { it.startsWith(prefix) }
            if (gone.isNotEmpty()) {
                gone.forEach { map.remove(it) }
                flush(map)
            }
        }
    }

    fun getString(key: String): String? = get(key)?.toString(Charsets.UTF_8)
    fun putString(key: String, value: String) { put(key, value.toByteArray(Charsets.UTF_8)) }
    fun getInt(key: String): Int? = getString(key)?.toIntOrNull()
    fun putInt(key: String, value: Int) { putString(key, value.toString()) }

    /** Efface tout (fichier compris). */
    fun wipe() {
        synchronized(lock) {
            cache?.values?.forEach { it.fill(0) }
            cache = LinkedHashMap()
            dek?.fill(0); dek = null; wrappedDek = null
            file.delete()
        }
    }

    private companion object {
        const val VERSION = 1
        /** En-tête de la couche 2 (ne peut pas commencer un ancien fichier : 00 00 00 01). */
        val MAGIC = byteArrayOf(0x54, 0x53, 0x4C, 0x32) // « TSL2 »
        /** En-tête de la couche 1 par enveloppe. */
        val OUTER_MAGIC = byteArrayOf(0x54, 0x53, 0x45, 0x31) // « TSE1 »
    }
}

/** Chiffrement par une clé matérielle non extractible : sortie = IV ‖ chiffré+étiquette. */
interface HardwareCipher {
    fun encrypt(plain: ByteArray, aad: ByteArray): ByteArray
    fun decrypt(blob: ByteArray, aad: ByteArray): ByteArray
}

/** Clé maîtresse de l'Android Keystore. */
object KeystoreHardwareCipher : HardwareCipher {
    override fun encrypt(plain: ByteArray, aad: ByteArray): ByteArray = KeystoreVault.encrypt(plain, aad)
    override fun decrypt(blob: ByteArray, aad: ByteArray): ByteArray = KeystoreVault.decrypt(blob, aad)
}
