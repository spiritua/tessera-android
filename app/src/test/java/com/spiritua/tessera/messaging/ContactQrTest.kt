package com.spiritua.tessera.messaging

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactQrTest {
    private val ik = ByteArray(33) { (it + 5).toByte() }
    private val ak = ByteArray(32) { (200 - it).toByte() }
    private val token = "AAECAwQFBgcICQoLDA0ODw" // 16 octets 0..15 en base64url

    private fun v2(uid: String = "alice000001", handle: String = "alice_2", slot: Int = 1, t: String = token) =
        ContactQr.format(uid, handle, ik, slot, t)

    @Test
    fun allerRetour() {
        val p = ContactQr.parse(v2())
        assertNotNull(p)
        assertEquals("alice000001", p!!.uid)
        assertEquals("alice_2", p.handle)
        assertArrayEquals(ik, p.identityKey)
        assertEquals(1, p.slot)
        assertEquals(token, p.token)
        assertTrue(v2().startsWith("TESSERA2|"))
    }

    @Test
    fun leQrNePortePlusLaCleDAcces() {
        val s = v2()
        assertEquals(6, s.split('|').size)
        val akB64 = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(ak)
        assertFalse(s.contains(akB64))
    }

    @Test
    fun ancienFormatPerime() {
        val enc = java.util.Base64.getUrlEncoder().withoutPadding()
        val v1 = listOf("TESSERA1", "alice000001", "alice", enc.encodeToString(ik), enc.encodeToString(ak)).joinToString("|")
        assertTrue(ContactQr.read(v1) is ContactQr.Reading.Outdated)
        assertTrue(ContactQr.isOutdated(v1))
        assertTrue(ContactQr.isOutdated("  $v1\n"))
        assertNull(ContactQr.parse(v1))
        // Un QR v2 n'est pas « périmé », un QR étranger non plus.
        assertFalse(ContactQr.isOutdated(v2()))
        assertFalse(ContactQr.isOutdated("https://exemple.fr"))
        assertTrue(ContactQr.read("https://exemple.fr") is ContactQr.Reading.Invalid)
        assertTrue(ContactQr.read(v2()) is ContactQr.Reading.Valid)
    }

    @Test
    fun refuseLesQrEtrangersOuAlteres() {
        val ok = v2(handle = "alice")
        assertNull(ContactQr.parse("https://exemple.fr"))
        assertNull(ContactQr.parse(ok.replace("TESSERA2", "TESSERA3")))
        assertNull(ContactQr.parse(ok.replace("|alice|", "|Alice!|")))
        assertNull(ContactQr.parse("$ok|en-trop"))
        assertNull(ContactQr.parse(ok.substringBeforeLast('|')))
        val parts = ok.split('|')
        fun with(i: Int, v: String) = parts.toMutableList().also { it[i] = v }.joinToString("|")
        assertNull(ContactQr.parse(with(3, parts[3].dropLast(4))))      // clé tronquée
        assertNull(ContactQr.parse(with(1, "alice/../x")))              // uid avec séparateur de chemin
        assertNull(ContactQr.parse(with(4, "3")))                       // emplacement hors bornes
        assertNull(ContactQr.parse(with(4, "-1")))
        assertNull(ContactQr.parse(with(4, "01")))
        assertNull(ContactQr.parse(with(4, "a")))
        assertNull(ContactQr.parse(with(5, token.dropLast(1))))          // jeton trop court
        assertNull(ContactQr.parse(with(5, token + "A")))               // jeton trop long
        assertNull(ContactQr.parse(with(5, token.dropLast(1) + "/")))    // hors base64url
        assertNull(ContactQr.parse(with(5, token.dropLast(1) + "x")))    // bits de remplissage non nuls (écriture non canonique)
    }

    @Test
    fun formatRefuseLesValeursInvalides() {
        val bad = listOf<() -> Unit>(
            { ContactQr.format("alice000001", "alice", ik, 3, token) },
            { ContactQr.format("alice000001", "alice", ik, -1, token) },
            { ContactQr.format("alice000001", "alice", ik, 0, "court") },
            { ContactQr.format("alice000001", "alice", ByteArray(32), 0, token) },
            { ContactQr.format("al/ce", "alice", ik, 0, token) },
            { ContactQr.format("alice000001", "A!", ik, 0, token) },
        )
        bad.forEachIndexed { i, f -> assertTrue("cas $i", runCatching { f() }.isFailure) }
        for (s in 0 until ContactQr.SLOTS) assertEquals(s, ContactQr.parse(v2(slot = s))!!.slot)
    }

    @Test
    fun jetonsAleatoiresDe128Bits() {
        val seen = HashSet<String>()
        repeat(200) {
            val t = ContactQr.newToken()
            assertEquals(22, t.length)
            assertEquals(16, java.util.Base64.getUrlDecoder().decode(t).size)
            assertTrue(seen.add(t))
            assertNotNull(ContactQr.parse(v2(t = t)))
        }
    }

    @Test
    fun empreinteCommeLesRegles() {
        // SHA-256("abc") connu ; minuscules hexadécimales (règles : toHexString().lower()).
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", ContactQr.tokenHash("abc"))
        val h = ContactQr.tokenHash(token)
        assertTrue(ContactQr.isTokenHash(h))
        assertEquals(h, ContactQr.parse(v2())!!.tokenHash)
        assertTrue(ContactQr.proves(token, h))
        assertFalse(ContactQr.proves(token, h.uppercase()))
        assertFalse(ContactQr.proves(ContactQr.newToken(), h))
        assertFalse(ContactQr.proves("abc", ContactQr.tokenHash("abc")))  // pas un jeton de 22 caractères
        assertNotEquals(ContactQr.tokenHash(token), ContactQr.tokenHash(token.reversed()))
        assertFalse(ContactQr.isTokenHash(h.dropLast(1)))
        assertFalse(ContactQr.isTokenHash(h.uppercase()))
    }

    @Test
    fun compteARebours() {
        val now = 1_000_000L
        assertEquals(300, ContactQr.secondsLeft(now + ContactQr.VALIDITY_MS, now))
        assertEquals(261, ContactQr.secondsLeft(now + 260_001, now))
        assertEquals(1, ContactQr.secondsLeft(now + 1, now))
        assertEquals(0, ContactQr.secondsLeft(now, now))
        assertEquals(0, ContactQr.secondsLeft(now - 5_000, now))
        assertEquals(300, ContactQr.secondsLeft(now + 3_600_000, now))
    }
}
