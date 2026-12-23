package com.spiritua.tessera.security

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/**
 * Petit magasin clé → octets, entièrement chiffré au repos par [KeystoreVault] (AES-256-GCM,
 * clé matérielle). Écriture atomique (fichier temporaire puis renommage).
 *
 * Utilisé pour le magasin de clés Signal, l'empreinte du code secret et l'état du compte.
 */
class EncryptedFileStore(
    private val file: File,
    private val purpose: String,
    /** Seconde couche (clé du coffre local, AUD-04) pour les magasins sensibles ; null = couche 1 seule. */
    private val layer: SecondLayer? = null,
) {
    private val lock = Any()
    private var cache: MutableMap<String, ByteArray>? = null

    private fun loaded(): MutableMap<String, ByteArray> {
        cache?.let { return it }
        val map = LinkedHashMap<String, ByteArray>()
        if (file.exists()) {
            val outer = KeystoreVault.decrypt(file.readBytes(), purpose.toByteArray())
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
        val blob = KeystoreVault.encrypt(inner, purpose.toByteArray())
        inner.fill(0)
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeBytes(blob)
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }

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
            file.delete()
        }
    }

    private companion object {
        const val VERSION = 1
        /** En-tête de la couche 2 (ne peut pas commencer un ancien fichier : 00 00 00 01). */
        val MAGIC = byteArrayOf(0x54, 0x53, 0x4C, 0x32) // « TSL2 »
    }
}
