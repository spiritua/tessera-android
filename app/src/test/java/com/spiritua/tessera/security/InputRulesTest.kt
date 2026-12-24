package com.spiritua.tessera.security

import com.spiritua.tessera.security.InputRules.EmailProblem
import com.spiritua.tessera.security.InputRules.HandleProblem
import com.spiritua.tessera.security.InputRules.PasswordProblem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class InputRulesTest {

    private fun emailProblem(s: String, signup: Boolean = false) = InputRules.checkEmail(s, signup).problem

    // ================================================================== E-mail

    @Test fun emailValides() {
        for (e in listOf(
            "boris@gmail.com", "a.b@orange.fr", "prenom.nom+luciole@hotmail.fr", "x_y-z%1@sous.domaine.co.uk",
            "o'brien@example.ie", "A@B.CD", "tag+alias+2@proton.me", "user@xn--caf-dma.fr",
        )) assertNull(e, emailProblem(e, signup = true))
    }

    @Test fun emailDomaineEnMinusculesEtPunycode() {
        assertEquals("Boris@gmail.com", InputRules.checkEmail("  Boris@GMAIL.com ").address)
        assertEquals("moi@xn--caf-dma.fr", InputRules.checkEmail("moi@café.fr").address)
    }

    @Test fun emailArobase() {
        assertEquals(EmailProblem.EMPTY, emailProblem(""))
        assertEquals(EmailProblem.AT_COUNT, emailProblem("boris.gmail.com"))
        assertEquals(EmailProblem.AT_COUNT, emailProblem("a@b@gmail.com"))
        assertEquals(EmailProblem.LOCAL_EMPTY, emailProblem("@gmail.com"))
        assertEquals(EmailProblem.DOMAIN_EMPTY, emailProblem("boris@"))
    }

    @Test fun emailEspacesEtCaracteresInterdits() {
        assertEquals(EmailProblem.SPACES, emailProblem("bo ris@gmail.com"))
        assertEquals(EmailProblem.SPACES, emailProblem("boris@gmail .com"))
        assertEquals(EmailProblem.INVISIBLE, emailProblem("bo\u200Bris@gmail.com"))
        assertEquals(EmailProblem.INVISIBLE, emailProblem("boris@gmail.com\u202E"))
        assertEquals(EmailProblem.LOCAL_CHARS, emailProblem("bo<ris>@gmail.com"))
        assertEquals(EmailProblem.LOCAL_CHARS, emailProblem("borís@gmail.com"))
        assertEquals(EmailProblem.LOCAL_CHARS, emailProblem("a,b@gmail.com"))
        assertEquals(EmailProblem.DOMAIN_CHARS, emailProblem("boris@gm_ail.com"))
    }

    @Test fun emailPoints() {
        assertEquals(EmailProblem.LOCAL_DOT_EDGE, emailProblem(".boris@gmail.com"))
        assertEquals(EmailProblem.LOCAL_DOT_EDGE, emailProblem("boris.@gmail.com"))
        assertEquals(EmailProblem.DOUBLE_DOT, emailProblem("bo..ris@gmail.com"))
        assertEquals(EmailProblem.DOUBLE_DOT, emailProblem("boris@gmail..com"))
        assertEquals(EmailProblem.DOMAIN_DOT_EDGE, emailProblem("boris@.gmail.com"))
        assertEquals(EmailProblem.DOMAIN_DOT_EDGE, emailProblem("boris@gmail.com."))
    }

    @Test fun emailDomaine() {
        assertEquals(EmailProblem.DOMAIN_NO_DOT, emailProblem("boris@localhost"))
        assertEquals(EmailProblem.TLD_INVALID, emailProblem("boris@gmail.c"))
        assertEquals(EmailProblem.TLD_INVALID, emailProblem("boris@gmail.c0m"))
        assertEquals(EmailProblem.LABEL_HYPHEN, emailProblem("boris@-gmail.com"))
        assertEquals(EmailProblem.LABEL_HYPHEN, emailProblem("boris@gmail-.com"))
        assertEquals(EmailProblem.LABEL_TOO_LONG, emailProblem("boris@" + "a".repeat(64) + ".com"))
        assertNull(emailProblem("boris@" + "a".repeat(63) + ".com"))
    }

    @Test fun emailLongueurs() {
        assertEquals(EmailProblem.LOCAL_TOO_LONG, emailProblem("a".repeat(65) + "@gmail.com"))
        assertNull(emailProblem("a".repeat(64) + "@gmail.com"))
        val longDomain = (1..4).joinToString(".") { "d".repeat(60) } + ".com" // 247 caractères
        assertEquals(EmailProblem.TOO_LONG, emailProblem("a".repeat(10) + "@" + longDomain))
    }

    @Test fun emailIpGuillemetsCommentaires() {
        assertEquals(EmailProblem.IP_LITERAL, emailProblem("boris@[1.2.3.4]"))
        assertEquals(EmailProblem.IP_LITERAL, emailProblem("boris@[IPv6:::1]"))
        assertEquals(EmailProblem.IP_LITERAL, emailProblem("boris@1.2.3.4"))
        assertEquals(EmailProblem.QUOTED, emailProblem("\"boris\"@gmail.com"))
        assertEquals(EmailProblem.QUOTED, emailProblem("boris(commentaire)@gmail.com"))
        assertEquals(EmailProblem.QUOTED, emailProblem("boris@gmail.com(x)"))
    }

    @Test fun emailJetables() {
        for (d in listOf("yopmail.com", "mailinator.com", "10minutemail.com", "guerrillamail.com", "temp-mail.org", "x.mailinator.com")) {
            assertEquals(d, EmailProblem.DISPOSABLE, emailProblem("boris@$d", signup = true))
            assertNull("connexion jamais bloquée : $d", emailProblem("boris@$d", signup = false))
        }
        assertFalse(InputRules.isDisposable("gmail.com"))
        assertFalse(InputRules.isDisposable("notyopmail.com"))
    }

    @Test fun emailFautesDeFrappe() {
        assertEquals("boris@gmail.com", InputRules.checkEmail("boris@gmial.com").suggestion)
        assertEquals("boris@gmail.com", InputRules.checkEmail("boris@gmail.con").suggestion)
        assertEquals("boris@gmail.com", InputRules.checkEmail("boris@gmail.cmo").suggestion)
        assertEquals("boris@hotmail.fr", InputRules.checkEmail("boris@hotmial.fr").suggestion)
        assertEquals("boris@yahoo.fr", InputRules.checkEmail("boris@yahou.fr").suggestion)
        assertNull(InputRules.checkEmail("boris@hotmail.fr").suggestion)
        assertNull(InputRules.checkEmail("boris@gmail.com").suggestion)
        assertNull(InputRules.checkEmail("boris@mon-entreprise.fr").suggestion)
        assertTrue("une suggestion ne bloque pas", InputRules.checkEmail("boris@gmial.com").ok)
    }

    // ================================================================== Mot de passe

    @Test fun motDePasseValide() {
        assertNull(InputRules.checkPassword("Tr3s-L0ngue&Phrase", "boris", "boris@gmail.com"))
        assertNull(InputRules.checkPassword("correct horse battery staple"))
    }

    @Test fun motDePasseLongueurs() {
        assertEquals(PasswordProblem.TOO_SHORT, InputRules.checkPassword("Ab1!xyz"))
        assertEquals(PasswordProblem.TOO_LONG, InputRules.checkPassword("Ab1!" + "x".repeat(125)))
        assertEquals(PasswordProblem.CONTROL, InputRules.checkPassword("Abcdef1234\u0000!"))
        assertEquals(PasswordProblem.CONTROL, InputRules.checkPassword("Abcdef1234\u202E!"))
    }

    @Test fun motDePasseCourants() {
        for (pw in listOf("password123", "1234567890", "qwertyuiop", "azertyuiop", "Motdepasse2024!", "iloveyou12", "Password1!", "aaaaaaaaaaaa", "1212121212")) {
            assertEquals(pw, PasswordProblem.COMMON, InputRules.checkPassword(pw))
        }
        assertTrue(CommonPasswords.SET.size >= 1500)
    }

    @Test fun motDePasseEgalAuPseudoOuEmail() {
        assertEquals(PasswordProblem.LIKE_HANDLE, InputRules.checkPassword("boris_essome", "boris_essome", "x@y.fr"))
        assertEquals(PasswordProblem.LIKE_HANDLE, InputRules.checkPassword("Boris_Essome2026!", "boris_essome", "x@y.fr"))
        assertEquals(PasswordProblem.LIKE_EMAIL, InputRules.checkPassword("tabwe.boris@gmail.com", "zz9", "tabwe.boris@gmail.com"))
        assertEquals(PasswordProblem.LIKE_EMAIL, InputRules.checkPassword("tabwe.boris", "zz9", "tabwe.boris@gmail.com"))
    }

    @Test fun motDePasseFaible() {
        assertEquals(PasswordProblem.WEAK, InputRules.checkPassword("kzqvwmxplr"))
    }

    // ================================================================== Pseudo

    private fun handle(raw: String) = InputRules.checkHandle(InputRules.normalizeHandleTyping(raw))

    @Test fun pseudosValides() {
        for (h in listOf("boris", "b0r1s_93", "abc", "a_b", "x".repeat(20), "badminton", "admiral", "bestaffed")) assertNull(h, handle(h))
    }

    @Test fun pseudoNormalise() {
        assertEquals("boris", InputRules.normalizeHandleTyping("@Boris"))
        assertEquals("boris", InputRules.normalizeHandleTyping("ＢＯＲＩＳ")) // pleine chasse → NFKC
        assertEquals("admin", InputRules.normalizeHandleTyping("ａｄｍｉｎ"))
    }

    @Test fun pseudoCharte() {
        assertEquals(HandleProblem.TOO_SHORT, handle("ab"))
        assertEquals(HandleProblem.TOO_LONG, handle("x".repeat(21)))
        assertEquals(HandleProblem.EDGE_UNDERSCORE, handle("_boris"))
        assertEquals(HandleProblem.EDGE_UNDERSCORE, handle("boris_"))
        assertEquals(HandleProblem.BAD_CHARS, handle("bo-ris"))
        assertEquals(HandleProblem.BAD_CHARS, handle("borís"))
        assertEquals(HandleProblem.BAD_CHARS, handle("bo.ris"))
        assertEquals(HandleProblem.BAD_CHARS, handle("привет"))
        assertEquals(HandleProblem.BAD_CHARS, handle("bo\$ris"))
    }

    @Test fun pseudoInvisiblesEtControles() {
        assertEquals(HandleProblem.INVISIBLE, handle("bo ris"))
        assertEquals(HandleProblem.INVISIBLE, handle("bo\u200Bris"))
        assertEquals(HandleProblem.INVISIBLE, handle("bo\u200Dris"))
        assertEquals(HandleProblem.INVISIBLE, handle("boris\u202E"))
        assertEquals(HandleProblem.INVISIBLE, handle("bo\u0000ris"))
        assertEquals(HandleProblem.INVISIBLE, handle("bo\u3164ris"))
        assertEquals(HandleProblem.INVISIBLE, handle("bo\uFE0Fris"))
    }

    @Test fun pseudoHomoglyphesEtAlphabets() {
        assertEquals(HandleProblem.LOOKALIKE, handle("аdmin"))      // а cyrillique
        assertEquals(HandleProblem.LOOKALIKE, handle("bοris"))      // ο grec
        assertEquals(HandleProblem.LOOKALIKE, handle("рор"))        // tout en cyrillique « latin »
        assertEquals(HandleProblem.LOOKALIKE, handle("bo\u0336ris")) // marque combinante
        assertEquals(HandleProblem.MIXED_SCRIPTS, handle("boris日本"))
    }

    @Test fun pseudosReserves() {
        for (h in listOf(
            "admin", "administrateur", "admin_luciole", "le_admin", "4dm1n", "support", "luciole", "luc1ole", "l_u_c_i_o_l_e",
            "lucioleofficiel", "luzelle", "lu2elle", "l_u_z_e_l_l_e", "luzelle_officiel", "officiel_fr", "tessera", "t3ssera", "moderateur", "moderation", "s3curite", "security_team",
            "staff", "staff_fr", "helpdesk", "root", "system", "noreply", "no_reply", "police", "contact",
        )) assertEquals(h, HandleProblem.RESERVED, handle(h))
    }

    /** Même charte et mêmes pseudos réservés que les règles Firestore (handles/{h}). */
    @Test fun pariteAvecLesRegles() {
        val rules = listOf(File("../firebase/firestore.rules"), File("firebase/firestore.rules")).first { it.isFile }.readText()
        assertTrue("charte du pseudo", rules.contains("h.matches('${InputRules.HANDLE_RULES_REGEX}')"))
        assertTrue("motif réservé", rules.contains("'.*${InputRules.RESERVED_RULES_REGEX}.*'"))
        val list = InputRules.RESERVED_EXACT.joinToString(", ") { "'$it'" }
        assertTrue("liste réservée", rules.contains("[$list]"))
    }

    // ================================================================== Textes libres

    @Test fun texteTrojanSourceEtControles() {
        val s = "abc\u202Edef\u2066ghi\u2069\u0007\u0000jkl\u200D👍"
        assertEquals("abcdefghijkl\u200D👍", InputRules.cleanTyping(s, 100, multiline = true))
        assertEquals("a b", InputRules.cleanTyping("a\tb", 100, multiline = false))
        assertEquals("a b", InputRules.cleanTyping("a\nb", 100, multiline = false))
    }

    @Test fun texteSautsDeLigne() {
        assertEquals("a\n\n\nb", InputRules.cleanTyping("a\n\n\n\n\n\n\nb", 100, multiline = true))
        assertEquals("a\nb", InputRules.cleanTyping("a\r\nb", 100, multiline = true))
        val many = (1..500).joinToString("\n") { "x" }
        assertEquals(InputRules.MAX_LINES, InputRules.cleanTyping(many, 10_000, multiline = true).split('\n').size)
    }

    @Test fun texteLongueurSansCasserLesEmojis() {
        assertEquals(10, InputRules.cleanTyping("x".repeat(50), 10, true).length)
        val e = "abc👍" // 👍 = 2 unités UTF-16
        assertEquals("abc", InputRules.capChars(e, 4))
        assertEquals("abc👍", InputRules.capChars(e, 5))
        assertEquals("Nom de cercle", InputRules.singleLine("  Nom   de\ncercle \u202E ", 40))
    }

    @Test fun nomsDeFichiers() {
        assertEquals("photogpj.exe", InputRules.fileName("photo\u202Egpj.exe"))
        assertEquals("passwd", InputRules.fileName("../../etc/passwd"))
        assertEquals("a_b_.pdf", InputRules.fileName("a<b>.pdf"))
        assertEquals("fichier", InputRules.fileName("..."))
        assertEquals("fichier", InputRules.fileName(null))
        assertEquals("rapport.pdf", InputRules.fileName("C:\\Users\\x\\rapport.pdf"))
        val long = InputRules.fileName("x".repeat(300) + ".pdf")
        assertEquals(InputRules.FILE_NAME_MAX, long.length)
        assertTrue(long.endsWith(".pdf"))
    }

    @Test fun messagesTechniquesDetectes() {
        assertTrue(InputRules.looksTechnical("PERMISSION_DENIED: Missing or insufficient permissions."))
        assertTrue(InputRules.looksTechnical("com.google.firebase.FirebaseException: An internal error"))
        assertTrue(InputRules.looksTechnical(null))
        assertFalse(InputRules.looksTechnical("Ce pseudo est déjà pris."))
        assertFalse(InputRules.looksTechnical("Message vide ou trop long."))
    }

    // ================================================================== Délai progressif

    @Test fun delaiProgressif() {
        var now = 1_000_000L
        val t = LoginThrottle { now }
        repeat(2) { t.onFailure() }
        assertEquals(0L, t.waitMs())
        t.onFailure()
        assertEquals(2_000L, t.waitMs())
        t.onFailure()
        assertEquals(4_000L, t.waitMs())
        now += 4_000
        assertEquals(0L, t.waitMs())
        repeat(30) { t.onFailure() }
        assertEquals(LoginThrottle.MAX_DELAY_MS, t.waitMs())
        t.onSuccess()
        assertEquals(0L, t.waitMs())
    }
}
