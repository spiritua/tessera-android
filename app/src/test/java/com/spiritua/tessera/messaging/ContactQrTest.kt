package com.spiritua.tessera.messaging

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ContactQrTest {
    private val ik = ByteArray(33) { (it + 5).toByte() }
    private val ak = ByteArray(32) { (200 - it).toByte() }

    @Test
    fun allerRetour() {
        val s = ContactQr.format("alice000001", "alice_2", ik, ak)
        val p = ContactQr.parse(s)
        assertNotNull(p)
        assertEquals("alice000001", p!!.uid)
        assertEquals("alice_2", p.handle)
        assertArrayEquals(ik, p.identityKey)
        assertArrayEquals(ak, p.accessKey)
    }

    @Test
    fun refuseLesQrEtrangersOuAlteres() {
        val ok = ContactQr.format("alice000001", "alice", ik, ak)
        assertNull(ContactQr.parse("https://exemple.fr"))
        assertNull(ContactQr.parse(ok.replace("TESSERA1", "TESSERA2")))
        assertNull(ContactQr.parse(ok.replace("|alice|", "|Alice!|")))
        assertNull(ContactQr.parse("$ok|en-trop"))
        // clé tronquée
        val parts = ok.split('|').toMutableList()
        parts[3] = parts[3].dropLast(4)
        assertNull(ContactQr.parse(parts.joinToString("|")))
        // uid avec séparateur de chemin
        assertNull(ContactQr.parse(ok.replace("alice000001", "alice/../x")))
    }
}
