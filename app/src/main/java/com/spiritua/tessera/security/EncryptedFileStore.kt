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
class EncryptedFileStore(private val file: File, private val purpose: String) {
    private val lock = Any()
    private var cache: MutableMap<String, ByteArray>? = null

    private fun loaded(): MutableMap<String, ByteArray> {
        cache?.let { return it }
        val map = LinkedHashMap<String, ByteArray>()
        if (file.exists()) {
            val plain = KeystoreVault.decrypt(file.readBytes(), purpose.toByteArray())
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
        val blob = KeystoreVault.encrypt(plain, purpose.toByteArray())
        plain.fill(0)
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeBytes(blob)
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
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
    }
}
