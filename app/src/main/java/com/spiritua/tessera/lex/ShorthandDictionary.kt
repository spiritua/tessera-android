package com.spiritua.tessera.lex

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.zip.GZIPInputStream

/** Charge (une seule fois, hors du fil principal) le dictionnaire embarqué assets/lex/dict.dat (JSON compressé gzip). */
class ShorthandDictionary(private val context: Context) {
    private val mutex = Mutex()
    @Volatile private var engine: ShorthandEngine? = null

    suspend fun get(): ShorthandEngine = engine ?: mutex.withLock {
        engine ?: withContext(Dispatchers.IO) { load() }.also { engine = it }
    }

    private fun load(): ShorthandEngine {
        val text = context.assets.open(ASSET).use { raw ->
            GZIPInputStream(raw).bufferedReader(Charsets.UTF_8).use { it.readText() }
        }
        val root = Json.parseToJsonElement(text).jsonObject
        return ShorthandEngine(root.section("std"), root.section("gen"))
    }

    private fun JsonObject.section(name: String): Map<String, String> {
        val obj = this[name]?.jsonObject ?: return emptyMap()
        val out = LinkedHashMap<String, String>(obj.size * 2)
        for ((k, v) in obj) {
            val s = v.jsonPrimitive.contentOrNull ?: continue
            out[k] = s
        }
        return out
    }

    companion object {
        /** Jamais « .gz » : l'outil Android décompresse et RENOMME ces fichiers dans l'APK (introuvables ensuite). */
        const val ASSET = "lex/dict.dat"
    }
}
