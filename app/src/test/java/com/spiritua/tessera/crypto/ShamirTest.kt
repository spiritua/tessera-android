package com.spiritua.tessera.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.security.SecureRandom

class ShamirTest {
    private val secret = ByteArray(32).also { SecureRandom().nextBytes(it) }

    @Test fun gf256_multiplicationInverse() {
        for (a in 1..255) assertEquals(1, Shamir.mul(a, Shamir.div(1, a)))
    }

    @Test fun anyThreeOfFiveRebuildTheSecret() {
        val shares = Shamir.split(secret, 5, 3)
        assertEquals(5, shares.size)
        for (i in 0 until 5) for (j in i + 1 until 5) for (k in j + 1 until 5) {
            assertArrayEquals(secret, Shamir.combine(listOf(shares[i], shares[j], shares[k])))
        }
    }

    @Test fun fourOrFiveSharesAlsoWork() {
        val shares = Shamir.split(secret, 5, 3)
        assertArrayEquals(secret, Shamir.combine(shares))
        assertArrayEquals(secret, Shamir.combine(shares.take(4)))
    }

    @Test fun twoSharesGiveAWrongKey() {
        val shares = Shamir.split(secret, 5, 3)
        assertFalse(secret.contentEquals(Shamir.combine(listOf(shares[0], shares[1]))))
    }

    @Test fun shareEncodingRoundTrip() {
        val s = Shamir.split(secret, 5, 3)[2]
        val back = Shamir.Share.decode(s.encode())
        assertEquals(s.x, back.x)
        assertArrayEquals(s.y, back.y)
    }

    @Test(expected = IllegalArgumentException::class)
    fun duplicateSharesRejected() {
        val s = Shamir.split(secret, 5, 3)
        Shamir.combine(listOf(s[0], s[0], s[1]))
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidThresholdRejected() {
        Shamir.split(secret, 3, 4)
    }
}
