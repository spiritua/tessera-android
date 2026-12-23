package com.spiritua.tessera.security

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.file.Files
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Bogue « attente infinie » (23/12/2026) : chaque écriture du magasin chiffré faisait passer le fichier
 * ENTIER par la clé matérielle (StrongBox : quelques dizaines de Kio/s). La génération de 100 prékeys
 * X25519 + 100 prékeys Kyber (~4,8 Kio chacune) réécrivait le magasin Signal 200 fois : environ
 * 2 × 4,8 Kio × (1 + 2 + … + 100) ≈ 48 Mio chiffrés par la puce. La mise en service ne finissait pas.
 *
 * Ici la « puce » est simulée (AES-GCM logiciel) et comptée : le nombre d'octets qui la traversent doit
 * rester constant (une DEK de 32 octets), quelle que soit la taille du magasin.
 */
class EncryptedFileStoreTest {

    /** Clé matérielle simulée : compte les appels et les octets traités. */
    private class CountingHardware : HardwareCipher {
        private val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
        var encryptCalls = 0; var decryptCalls = 0; var bytesIn = 0L
        override fun encrypt(plain: ByteArray, aad: ByteArray): ByteArray {
            encryptCalls++; bytesIn += plain.size
            val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            c.updateAAD(aad)
            return iv + c.doFinal(plain)
        }
        override fun decrypt(blob: ByteArray, aad: ByteArray): ByteArray {
            decryptCalls++; bytesIn += blob.size
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, blob, 0, 12))
            c.updateAAD(aad)
            return c.doFinal(blob, 12, blob.size - 12)
        }
    }

    /** Seconde couche absente (avant la création du code) ; compte les réécritures (un appel par flush). */
    private class CountingLayer : SecondLayer {
        var flushes = 0
        override fun key(): ByteArray? { flushes++; return null }
        override fun legacyAllowed() = true
    }

    private fun tmp(): File = Files.createTempDirectory("efs").toFile().resolve("signal.bin")
    private val kyberRecord = ByteArray(4_800) { it.toByte() }

    @Test fun twoHundredPrekeysCostOneHardwareOperation() {
        val hw = CountingHardware()
        val store = EncryptedFileStore(tmp(), "tessera/signal", null, hw)
        repeat(100) { i ->
            store.put("pk$i", ByteArray(70) { 1 })
            store.put("kyber$i", kyberRecord)
        }
        // Avant le correctif : 200 chiffrements, ~48 Mio par la puce. Après : 1 chiffrement de 32 octets.
        assertEquals(1, hw.encryptCalls)
        assertEquals(32L, hw.bytesIn)
    }

    @Test fun putAllWritesOnce() {
        val layer = CountingLayer()
        val store = EncryptedFileStore(tmp(), "tessera/signal", layer, CountingHardware())
        store.putAll((0 until 100).associate { "kyber$it" to kyberRecord })
        assertEquals(1, layer.flushes)
        store.putAll(emptyMap())
        assertEquals(1, layer.flushes)
    }

    @Test fun reloadReadsBackWithOneSmallHardwareCall() {
        val f = tmp(); val hw = CountingHardware()
        EncryptedFileStore(f, "tessera/signal", null, hw).apply {
            putAll(mapOf("a" to byteArrayOf(1, 2, 3), "k" to kyberRecord))
            put("b", byteArrayOf(9))
        }
        val hw2Before = hw.decryptCalls
        val again = EncryptedFileStore(f, "tessera/signal", null, hw)
        assertArrayEquals(byteArrayOf(1, 2, 3), again.get("a"))
        assertArrayEquals(kyberRecord, again.get("k"))
        assertArrayEquals(byteArrayOf(9), again.get("b"))
        assertEquals(hw2Before + 1, hw.decryptCalls)
        // Réécriture après relecture : la DEK du fichier est réutilisée, rien ne repasse par la puce.
        val enc = hw.encryptCalls
        again.put("c", byteArrayOf(4))
        assertEquals(enc, hw.encryptCalls)
        assertTrue(f.readBytes().copyOfRange(0, 4).contentEquals(byteArrayOf(0x54, 0x53, 0x45, 0x31)))
    }

    @Test fun legacyFileIsReadThenMigrated() {
        val f = tmp(); val hw = CountingHardware()
        // Ancien format : fichier entier chiffré par la clé matérielle, AAD = usage.
        val bos = ByteArrayOutputStream()
        DataOutputStream(bos).use { o -> o.writeInt(1); o.writeInt(1); o.writeUTF("old"); o.writeInt(2); o.write(byteArrayOf(5, 6)) }
        f.parentFile?.mkdirs()
        f.writeBytes(hw.encrypt(bos.toByteArray(), "tessera/signal".toByteArray()))
        val store = EncryptedFileStore(f, "tessera/signal", null, hw)
        assertArrayEquals(byteArrayOf(5, 6), store.get("old"))
        store.put("new", byteArrayOf(7))
        assertTrue(f.readBytes().copyOfRange(0, 4).contentEquals(byteArrayOf(0x54, 0x53, 0x45, 0x31)))
        val again = EncryptedFileStore(f, "tessera/signal", null, hw)
        assertArrayEquals(byteArrayOf(5, 6), again.get("old"))
        assertArrayEquals(byteArrayOf(7), again.get("new"))
    }

    @Test fun tamperedOrForeignFileIsRejected() {
        val f = tmp(); val hw = CountingHardware()
        EncryptedFileStore(f, "tessera/signal", null, hw).put("a", byteArrayOf(1))
        // Autre usage (AAD différente) : refusé.
        try { EncryptedFileStore(f, "tessera/account", null, hw).get("a"); fail("usage croisé accepté") } catch (e: Exception) { assertTrue(e.toString().isNotEmpty()) }
        // Octet du contenu modifié : refusé.
        val raw = f.readBytes(); raw[raw.size - 5] = (raw[raw.size - 5].toInt() xor 1).toByte(); f.writeBytes(raw)
        try { EncryptedFileStore(f, "tessera/signal", null, hw).get("a"); fail("contenu modifié accepté") } catch (e: Exception) { assertTrue(e.toString().isNotEmpty()) }
    }

    @Test fun wipeForgetsEverything() {
        val f = tmp(); val hw = CountingHardware()
        val store = EncryptedFileStore(f, "tessera/signal", null, hw)
        store.put("a", byteArrayOf(1))
        store.wipe()
        assertNull(store.get("a"))
        assertTrue(!f.exists())
        store.put("b", byteArrayOf(2)) // nouvelle DEK
        assertEquals(2, hw.encryptCalls)
    }
}
