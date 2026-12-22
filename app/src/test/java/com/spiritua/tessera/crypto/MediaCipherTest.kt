package com.spiritua.tessera.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import javax.crypto.AEADBadTagException

class MediaCipherTest {
    private val data = "pièce".repeat(500).toByteArray()

    @Test fun roundTrip() {
        val s = MediaCipher.encrypt(data, "m1".toByteArray())
        assertArrayEquals(data, MediaCipher.decrypt(s.ciphertext, s.key, s.nonce, "m1".toByteArray()))
    }

    @Test fun freshKeyEachMessage() {
        assertFalse(MediaCipher.encrypt(data).key.contentEquals(MediaCipher.encrypt(data).key))
    }

    @Test(expected = AEADBadTagException::class)
    fun blobMovedToAnotherMessageFails() {
        val s = MediaCipher.encrypt(data, "m1".toByteArray())
        MediaCipher.decrypt(s.ciphertext, s.key, s.nonce, "m2".toByteArray())
    }

    @Test(expected = AEADBadTagException::class)
    fun tamperedBlobFails() {
        val s = MediaCipher.encrypt(data)
        s.ciphertext[10] = (s.ciphertext[10].toInt() xor 1).toByte()
        MediaCipher.decrypt(s.ciphertext, s.key, s.nonce)
    }
}
