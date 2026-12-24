package com.spiritua.tessera.security

import java.net.IDN
import java.text.Normalizer
import java.util.Locale

/**
 * Règles de saisie de Luzelle, en un seul endroit (agent « formulaires »).
 *
 * Kotlin pur (aucune dépendance Android) : testé sur la JVM (InputRulesTest). Les écrans n'affichent
 * jamais un message technique : ils traduisent le « problème » renvoyé ici (voir ui/components/InputErrors.kt).
 *
 * Côté serveur, les règles Firestore appliquent la MÊME charte du pseudo (handles/{h}) :
 * [HANDLE_RULES_REGEX], [RESERVED_RULES_REGEX] et [RESERVED_EXACT] doivent rester identiques à
 * firebase/firestore.rules (vérifié par InputRulesTest et par firebase/tests/attaques-entrees.test.js).
 */
object InputRules {

    // ================================================================== Limites

    const val EMAIL_MAX = 254
    const val EMAIL_LOCAL_MAX = 64
    const val DOMAIN_MAX = 253
    const val DOMAIN_LABEL_MAX = 63
    const val PASSWORD_MIN = 10
    const val PASSWORD_MAX = 128
    const val HANDLE_MIN = 3
    const val HANDLE_MAX = 20
    /** Saisie du pseudo : un peu plus que le maximum, pour pouvoir expliquer ce qui ne va pas. */
    const val HANDLE_FIELD_MAX = 32
    const val MESSAGE_MAX = 4000
    const val CIRCLE_NAME_MAX = 40
    const val VAULT_TITLE_MAX = 60
    const val VAULT_SECRET_MAX = 3000
    const val REPORT_COMMENT_MAX = 1000
    const val SEARCH_MAX = 64
    const val FILE_NAME_MAX = 120
    /** Champ d'une ligne sans limite plus précise. */
    const val SINGLE_LINE_MAX = 256
    /** Lignes vides consécutives tolérées dans un texte libre. */
    const val MAX_BLANK_LINES = 2
    const val MAX_LINES = 200

    // ================================================================== Caractères piégés

    /** Contrôles bidirectionnels de type « Trojan Source » (CVE-2021-42574). */
    fun isBidiControl(cp: Int): Boolean = cp in 0x202A..0x202E || cp in 0x2066..0x2069

    /** Caractères invisibles ou de remplissage (hors saut de ligne). */
    fun isInvisible(cp: Int): Boolean {
        if (cp == '\n'.code) return false
        val t = Character.getType(cp)
        return t == Character.FORMAT.toInt() || t == Character.CONTROL.toInt() ||
            t == Character.SPACE_SEPARATOR.toInt() || t == Character.LINE_SEPARATOR.toInt() ||
            t == Character.PARAGRAPH_SEPARATOR.toInt() || t == Character.UNASSIGNED.toInt() ||
            t == Character.PRIVATE_USE.toInt() || t == Character.SURROGATE.toInt() ||
            Character.isWhitespace(cp) || cp == 0x034F || cp in 0xFE00..0xFE0F || cp in 0xE0100..0xE01EF ||
            cp == 0x115F || cp == 0x1160 || cp == 0x3164 || cp == 0xFFA0 || cp == 0x2800 || cp == 0x180E
    }

    /** Coupe à [max] caractères sans casser une paire de substitution (emoji). */
    fun capChars(s: String, max: Int): String {
        if (s.length <= max) return s
        var end = max
        if (end > 0 && Character.isHighSurrogate(s[end - 1])) end--
        return s.substring(0, end)
    }

    /**
     * Nettoyage d'un texte libre pendant la saisie : retire les caractères de contrôle (sauf le saut de
     * ligne en multiligne ; tabulation → espace), les contrôles bidirectionnels, l'indicateur d'ordre
     * des octets ; normalise les fins de ligne ; limite les lignes vides consécutives ; coupe à [max].
     * Laisse intacts les liants d'emoji (U+200D) et les sélecteurs de variante.
     */
    fun cleanTyping(raw: String, max: Int, multiline: Boolean): String {
        val sb = StringBuilder(minOf(raw.length, max + 8))
        var blank = 0          // sauts de ligne consécutifs déjà écrits
        var i = 0
        val s = raw.replace("\r\n", "\n").replace('\r', '\n')
        while (i < s.length) {
            val cp = s.codePointAt(i)
            i += Character.charCount(cp)
            val c = when {
                cp == 0x2028 || cp == 0x2029 -> '\n'.code
                cp == '\t'.code -> ' '.code
                else -> cp
            }
            if (c == '\n'.code) {
                if (!multiline) { sb.append(' '); continue }
                blank++
                if (blank > MAX_BLANK_LINES + 1) continue
                sb.append('\n')
                continue
            }
            if (Character.isISOControl(c) || isBidiControl(c) || c == 0xFEFF || c == 0xFFFE || c == 0xFFFF) continue
            blank = 0
            sb.appendCodePoint(c)
        }
        var out = sb.toString()
        if (multiline) {
            val lines = out.split('\n')
            if (lines.size > MAX_LINES) out = lines.take(MAX_LINES).joinToString("\n")
        }
        return capChars(out, max)
    }

    /** Texte libre prêt à l'envoi : nettoyé et sans blancs aux extrémités. */
    fun cleanText(raw: String, max: Int, multiline: Boolean = true): String = cleanTyping(raw, max, multiline).trim()

    /** Texte d'une ligne (nom de Cercle, titre de coffre…) reçu ou saisi. */
    fun singleLine(raw: String, max: Int): String = cleanTyping(raw, max, multiline = false).replace(Regex(" {2,}"), " ").trim()

    /** Texte reçu d'un tiers, avant affichage : mêmes règles, longueur large. */
    fun displayText(raw: String): String = cleanTyping(raw, MESSAGE_MAX * 4, multiline = true)

    /** Nom de fichier de pièce jointe (choisi localement ou reçu d'un tiers), sûr à afficher. */
    fun fileName(raw: String?, fallback: String = "fichier"): String {
        var n = (raw ?: "").substringAfterLast('/').substringAfterLast('\\')
        val sb = StringBuilder()
        var i = 0
        while (i < n.length) {
            val cp = n.codePointAt(i)
            i += Character.charCount(cp)
            when {
                cp == ' '.code -> sb.append(' ')
                isBidiControl(cp) || isInvisible(cp) || Character.isISOControl(cp) -> Unit
                cp < 128 && "<>:\"|?*".indexOf(cp.toChar()) >= 0 -> sb.append('_')
                else -> sb.appendCodePoint(cp)
            }
        }
        n = sb.toString().replace(Regex(" {2,}"), " ").trim().trimStart('.').trimEnd('.', ' ').trim()
        if (n.isEmpty()) return fallback
        if (n.length > FILE_NAME_MAX) {
            val dot = n.lastIndexOf('.')
            val ext = if (dot > 0 && n.length - dot <= 10) n.substring(dot) else ""
            n = capChars(n.substring(0, n.length - ext.length), FILE_NAME_MAX - ext.length).trimEnd() + ext
        }
        return n
    }

    // ================================================================== E-mail

    enum class EmailProblem {
        EMPTY, SPACES, INVISIBLE, QUOTED, IP_LITERAL, AT_COUNT, LOCAL_EMPTY, DOMAIN_EMPTY, LOCAL_TOO_LONG,
        LOCAL_CHARS, LOCAL_DOT_EDGE, DOUBLE_DOT, DOMAIN_DOT_EDGE, DOMAIN_CHARS, DOMAIN_NO_DOT, LABEL_TOO_LONG,
        LABEL_HYPHEN, TLD_INVALID, TOO_LONG, DISPOSABLE,
    }

    /** [address] : adresse normalisée (domaine en minuscules et en punycode) si [problem] est nul. */
    data class EmailCheck(val address: String?, val problem: EmailProblem?, val suggestion: String? = null) {
        val ok: Boolean get() = problem == null
    }

    private fun bad(p: EmailProblem) = EmailCheck(null, p)
    private val LOCAL_OK = Regex("^[A-Za-z0-9._%+'-]+$")
    private val LABEL_OK = Regex("^[a-z0-9-]+$")
    private val IPV4ISH = Regex("^[0-9.]+$")

    /**
     * Vérifie une adresse e-mail. [forSignup] : refuse en plus les adresses jetables (à la création de
     * compte seulement ; la connexion d'un compte existant n'est jamais bloquée pour ça).
     */
    fun checkEmail(raw: String, forSignup: Boolean = false): EmailCheck {
        val s = raw.trim()
        if (s.isEmpty()) return bad(EmailProblem.EMPTY)
        if (s.any { it == ' ' || it == '\u00A0' || it == '\t' || it == '\n' || it == '\r' }) return bad(EmailProblem.SPACES)
        if (s.codePoints().anyMatch { isInvisible(it) || isBidiControl(it) }) return bad(EmailProblem.INVISIBLE)
        if (s.any { it == '"' || it == '(' || it == ')' }) return bad(EmailProblem.QUOTED)
        if (s.any { it == '[' || it == ']' }) return bad(EmailProblem.IP_LITERAL)
        if (s.count { it == '@' } != 1) return bad(EmailProblem.AT_COUNT)
        val local = s.substringBefore('@')
        val domainIn = s.substringAfter('@')
        if (local.isEmpty()) return bad(EmailProblem.LOCAL_EMPTY)
        if (domainIn.isEmpty()) return bad(EmailProblem.DOMAIN_EMPTY)
        if (local.length > EMAIL_LOCAL_MAX) return bad(EmailProblem.LOCAL_TOO_LONG)
        if (!LOCAL_OK.matches(local)) return bad(EmailProblem.LOCAL_CHARS)
        if (local.startsWith('.') || local.endsWith('.')) return bad(EmailProblem.LOCAL_DOT_EDGE)
        if (local.contains("..")) return bad(EmailProblem.DOUBLE_DOT)
        if (IPV4ISH.matches(domainIn)) return bad(EmailProblem.IP_LITERAL)
        if (domainIn.contains("..") || domainIn.contains("。")) return bad(EmailProblem.DOUBLE_DOT)
        if (domainIn.startsWith('.') || domainIn.endsWith('.')) return bad(EmailProblem.DOMAIN_DOT_EDGE)
        // Domaine international : converti en punycode (xn--…), règles STD3 (lettres, chiffres, tirets).
        val lower = domainIn.lowercase(Locale.ROOT)
        val domain = if (lower.all { it.code < 128 }) lower
        else runCatching { IDN.toASCII(lower, IDN.USE_STD3_ASCII_RULES).lowercase(Locale.ROOT) }.getOrNull()
            ?: return bad(EmailProblem.DOMAIN_CHARS)
        if (!domain.contains('.')) return bad(EmailProblem.DOMAIN_NO_DOT)
        val labels = domain.split('.')
        for (l in labels) {
            if (l.isEmpty()) return bad(EmailProblem.DOUBLE_DOT)
            if (l.length > DOMAIN_LABEL_MAX) return bad(EmailProblem.LABEL_TOO_LONG)
            if (!LABEL_OK.matches(l)) return bad(EmailProblem.DOMAIN_CHARS)
            if (l.startsWith('-') || l.endsWith('-')) return bad(EmailProblem.LABEL_HYPHEN)
        }
        val tld = labels.last()
        val tldOk = (tld.length >= 2 && tld.all { it in 'a'..'z' }) || (tld.startsWith("xn--") && tld.length > 4)
        if (!tldOk) return bad(EmailProblem.TLD_INVALID)
        if (domain.length > DOMAIN_MAX) return bad(EmailProblem.TOO_LONG)
        val address = "$local@$domain"
        if (address.length > EMAIL_MAX) return bad(EmailProblem.TOO_LONG)
        if (forSignup && isDisposable(domain)) return bad(EmailProblem.DISPOSABLE)
        return EmailCheck(address, null, suggestDomain(domain)?.let { "$local@$it" })
    }

    /** Domaine jetable connu (ou un de ses sous-domaines). */
    fun isDisposable(domain: String): Boolean {
        var d = domain.lowercase(Locale.ROOT).trimEnd('.')
        while (true) {
            if (d in DISPOSABLE) return true
            val dot = d.indexOf('.')
            if (dot < 0) return false
            d = d.substring(dot + 1)
        }
    }

    /** Domaine probablement mal tapé → domaine courant le plus proche (sinon nul). */
    fun suggestDomain(domain: String): String? {
        val d = domain.lowercase(Locale.ROOT)
        if (d in KNOWN_DOMAINS) return null
        TYPOS[d]?.let { return it }
        val limit = if (d.length <= 8) 1 else 2
        var best: String? = null
        var bestDist = Int.MAX_VALUE
        var tie = false
        for (k in KNOWN_DOMAINS) {
            if (kotlin.math.abs(k.length - d.length) > limit) continue
            val dist = osa(d, k)
            if (dist < bestDist) { best = k; bestDist = dist; tie = false } else if (dist == bestDist) tie = true
        }
        return if (bestDist in 1..limit && !tie) best else null
    }

    /** Distance d'édition avec transpositions adjacentes (« gmial » → « gmail » = 1). */
    internal fun osa(a: String, b: String): Int {
        val d = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) d[i][0] = i
        for (j in 0..b.length) d[0][j] = j
        for (i in 1..a.length) for (j in 1..b.length) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + cost)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) d[i][j] = minOf(d[i][j], d[i - 2][j - 2] + 1)
        }
        return d[a.length][b.length]
    }

    val KNOWN_DOMAINS: Set<String> = setOf(
        "gmail.com", "googlemail.com", "hotmail.com", "hotmail.fr", "hotmail.be", "hotmail.co.uk", "hotmail.it", "hotmail.es",
        "outlook.com", "outlook.fr", "outlook.be", "live.com", "live.fr", "live.be", "msn.com", "yahoo.com", "yahoo.fr",
        "yahoo.co.uk", "yahoo.ca", "yahoo.es", "ymail.com", "icloud.com", "me.com", "mac.com", "aol.com", "aol.fr",
        "orange.fr", "wanadoo.fr", "free.fr", "sfr.fr", "neuf.fr", "laposte.net", "bbox.fr", "numericable.fr", "club-internet.fr",
        "protonmail.com", "protonmail.ch", "proton.me", "pm.me", "gmx.fr", "gmx.com", "gmx.de", "gmx.net", "web.de",
        "tutanota.com", "tuta.io", "skynet.be", "telenet.be", "bluewin.ch", "videotron.ca", "sympatico.ca", "mail.com",
        "zoho.com", "yandex.com", "yandex.ru", "mail.ru", "qq.com", "outlook.es", "libero.it", "free.fr",
    )

    private val TYPOS: Map<String, String> = mapOf(
        "gmail.fr" to "gmail.com", "gmail.co" to "gmail.com", "gmail.cm" to "gmail.com", "gmail.om" to "gmail.com",
        "gmial.com" to "gmail.com", "gmal.com" to "gmail.com", "gamil.com" to "gmail.com", "gnail.com" to "gmail.com",
        "gmaill.com" to "gmail.com", "gmail.con" to "gmail.com", "gmail.cmo" to "gmail.com", "g.mail.com" to "gmail.com",
        "hotmail.con" to "hotmail.com", "hotmial.com" to "hotmail.com", "hotmal.com" to "hotmail.com", "hotmai.fr" to "hotmail.fr",
        "hotmial.fr" to "hotmail.fr", "hotmal.fr" to "hotmail.fr", "hotamil.fr" to "hotmail.fr", "homail.fr" to "hotmail.fr",
        "yahou.fr" to "yahoo.fr", "yaho.fr" to "yahoo.fr", "yahooo.fr" to "yahoo.fr", "yahoo.con" to "yahoo.com",
        "outlok.fr" to "outlook.fr", "outlok.com" to "outlook.com", "outllok.fr" to "outlook.fr", "iclod.com" to "icloud.com",
        "icoud.com" to "icloud.com", "icloud.fr" to "icloud.com", "orange.com" to "orange.fr", "wanado.fr" to "wanadoo.fr",
        "lapost.net" to "laposte.net", "laposte.fr" to "laposte.net", "free.com" to "free.fr", "protonmail.fr" to "protonmail.com",
    )

    /** Adresses jetables courantes (liste compacte ; les sous-domaines sont refusés aussi). */
    val DISPOSABLE: Set<String> = setOf(
        "yopmail.com", "yopmail.fr", "yopmail.net", "cool.fr.nf", "jetable.fr.nf", "courriel.fr.nf", "moncourrier.fr.nf",
        "monemail.fr.nf", "monmail.fr.nf", "speed.1s.fr", "mailinator.com", "mailinator.net", "mailinator2.com",
        "10minutemail.com", "10minutemail.net", "10minutemail.co.uk", "10minemail.com", "20minutemail.com", "10mail.org",
        "guerrillamail.com", "guerrillamail.net", "guerrillamail.org", "guerrillamail.biz", "guerrillamail.de",
        "guerrillamailblock.com", "sharklasers.com", "grr.la", "pokemail.net", "spam4.me", "temp-mail.org", "temp-mail.io",
        "temp-mail.ru", "tempmail.com", "tempmail.net", "tempmailo.com", "tempail.com", "tempr.email", "tempinbox.com",
        "tempmailaddress.com", "tmpmail.org", "tmpmail.net", "tmpbox.net", "tmail.ws", "mail.tm", "throwawaymail.com",
        "trashmail.com", "trashmail.net", "trashmail.de", "trashmail.io", "mailnesia.com", "maildrop.cc", "getnada.com",
        "nada.email", "dispostable.com", "fakeinbox.com", "mintemail.com", "mohmal.com", "emailondeck.com", "mytemp.email",
        "spamgourmet.com", "mailcatch.com", "mailnull.com", "jetable.org", "jetable.com", "link2mail.net",
        "mail-temporaire.fr", "mail-temporaire.com", "spambox.us", "discard.email", "discardmail.com", "mailpoof.com",
        "burnermail.io", "inboxbear.com", "minuteinbox.com", "emailfake.com", "fakemail.net", "getairmail.com",
        "harakirimail.com", "incognitomail.org", "mailforspam.com", "moakt.com", "owlymail.com", "spamdecoy.net",
        "anonbox.net", "armyspy.com", "cuvox.de", "dayrep.com", "einrot.com", "fleckens.hu", "gustr.com", "jourrapide.com",
        "rhyta.com", "superrito.com", "teleworm.us", "1secmail.com", "1secmail.org", "1secmail.net", "esiix.com",
        "wwjmp.com", "xojxe.com", "yoggm.com", "kzccv.com", "qiott.com", "crazymailing.com", "emltmp.com", "byom.de",
        "trbvm.com", "mailsac.com", "inboxkitten.com", "dropmail.me", "mail7.io", "fexpost.com", "fextemp.com",
        "linshiyouxiang.net", "tempm.com", "mvrht.net", "spambog.com", "mailexpire.com", "mailmetrash.com", "wegwerfmail.de",
        "wegwerfmail.net", "einmalmail.de", "trash-mail.com", "filzmail.com", "kurzepost.de", "objectmail.com",
        "proxymail.eu", "rcpt.at", "trash-mail.at", "trashmail.at", "trashmail.me", "wh4f.org", "spamfree24.org",
        "mailtothis.com", "zetmail.com", "33mail.com", "anonaddy.me", "mailbox92.biz", "lroid.com", "vomoto.com",
    )

    // ================================================================== Mot de passe

    enum class PasswordProblem { TOO_SHORT, TOO_LONG, CONTROL, COMMON, LIKE_HANDLE, LIKE_EMAIL, WEAK }

    /** Score indicatif de 0 à 4 (jauge de l'inscription). */
    fun passwordScore(pw: String): Int {
        if (pw.isEmpty()) return 0
        var score = 0
        if (pw.length >= 10) score++
        if (pw.length >= 14) score++
        if (pw.any { it.isUpperCase() } && pw.any { it.isLowerCase() }) score++
        if (pw.any { it.isDigit() } && pw.any { !it.isLetterOrDigit() }) score++
        if (isCommonPassword(pw)) score = minOf(score, 1)
        return score.coerceIn(if (pw.length >= 6) 1 else 0, 4)
    }

    private val EDGE_JUNK = Regex("^[^\\p{L}]+|[^\\p{L}]+$")

    /** Mot de passe de la liste des plus courants, éventuellement entouré de chiffres ou symboles. */
    fun isCommonPassword(pw: String): Boolean {
        val lower = pw.lowercase(Locale.ROOT)
        val set = CommonPasswords.SET
        if (lower in set) return true
        val base = lower.replace(EDGE_JUNK, "")
        if (base.length >= 4 && base in set) return true
        // Répétitions et motifs pauvres : « aaaaaaaaaa », « 1212121212 », « abcabcabca ».
        if (lower.codePoints().distinct().count() < 4) return true
        return false
    }

    /** Premier problème du mot de passe (ou nul). [handle] et [email] : interdits comme mot de passe. */
    fun checkPassword(pw: String, handle: String = "", email: String = ""): PasswordProblem? {
        if (pw.codePoints().anyMatch { Character.isISOControl(it) || isBidiControl(it) || (Character.getType(it) == Character.FORMAT.toInt()) }) return PasswordProblem.CONTROL
        if (pw.length < PASSWORD_MIN) return PasswordProblem.TOO_SHORT
        if (pw.length > PASSWORD_MAX) return PasswordProblem.TOO_LONG
        val lower = pw.lowercase(Locale.ROOT)
        val base = lower.replace(EDGE_JUNK, "")
        val h = handle.lowercase(Locale.ROOT).removePrefix("@")
        if (h.length >= HANDLE_MIN && (lower == h || base == h || base == h.replace("_", ""))) return PasswordProblem.LIKE_HANDLE
        val e = email.trim().lowercase(Locale.ROOT)
        val local = e.substringBefore('@')
        if (e.isNotEmpty() && (lower == e || base == e || (local.length >= 3 && (lower == local || base == local.replace(EDGE_JUNK, ""))))) return PasswordProblem.LIKE_EMAIL
        if (isCommonPassword(pw)) return PasswordProblem.COMMON
        if (passwordScore(pw) < 2) return PasswordProblem.WEAK
        return null
    }

    // ================================================================== Pseudo

    enum class HandleProblem { EMPTY, INVISIBLE, LOOKALIKE, MIXED_SCRIPTS, BAD_CHARS, TOO_SHORT, TOO_LONG, EDGE_UNDERSCORE, RESERVED }

    /** Charte du pseudo, identique à firebase/firestore.rules (handles/{h}). */
    const val HANDLE_RULES_REGEX = "^[a-z0-9][a-z0-9_]{1,18}[a-z0-9]$"
    private val HANDLE_REGEX = Regex(HANDLE_RULES_REGEX)

    /**
     * Mots réservés n'importe où dans le pseudo (variantes 4/a, 3/e, 1/i/l, 0/o, 5/s, 7/t et « _ »
     * intercalés compris). « admin » et « staff » seulement en début, en fin ou entre « _ »
     * (« badminton » reste permis). Recopié tel quel dans firestore.rules.
     */
    const val RESERVED_RULES_REGEX =
        "([l1i]_*u_*c_*[i1l]_*[o0]_*[l1i]_*[e3]|[l1i]_*u_*[z2]_*[e3]_*[l1i]_*[l1i]_*[e3]|[t7]_*[e3]_*[s5]_*[s5]_*[e3]_*r_*[a4]|m_*[o0]_*d_*[e3]_*r_*[a4]_*[t7]" +
            "|[o0]_*f_*f_*[i1l]_*c_*[i1l]_*[e3]_*[l1i]|[o0]_*f_*f_*[i1l]_*c_*[i1l]_*[a4]_*[l1i]|[s5]_*u_*p_*p_*[o0]_*r_*[t7]" +
            "|h_*[e3]_*[l1i]_*p_*d_*[e3]_*[s5]_*k|[s5]_*[e3]_*c_*u_*r_*[i1l]_*[t7]_*[e3]|[s5]_*[e3]_*c_*u_*r_*[i1l]_*[t7]_*y" +
            "|(^|_)[a4]_*d_*m_*[i1l]_*n|[a4]_*d_*m_*[i1l]_*n($|_)|(^|_)[s5]_*[t7]_*[a4]_*f_*f|[s5]_*[t7]_*[a4]_*f_*f($|_))"
    private val RESERVED_REGEX = Regex(".*$RESERVED_RULES_REGEX.*")

    /** Pseudos réservés tels quels (liste identique à firestore.rules). */
    val RESERVED_EXACT: List<String> = listOf(
        "root", "system", "systeme", "aide", "help", "contact", "abuse", "noreply", "no_reply", "postmaster", "webmaster",
        "hostmaster", "info", "moderation", "modo", "mod", "mods", "team", "equipe", "service", "null", "undefined",
        "anonymous", "anonyme", "everyone", "here", "bot", "robot", "owner", "test", "demo", "api", "app", "www", "mail",
        "signal", "google", "firebase", "android", "apple", "police", "gendarmerie", "justice", "legal", "juridique", "dpo",
        "rgpd", "gdpr", "privacy", "confidentialite", "compte", "account", "settings", "reglages", "verified", "verifie",
        "certifie", "sceau", "bouclier", "coffre", "cercle", "sceller", "mosaique", "demandes", "moi", "toi", "you",
    )
    private val RESERVED_SET = RESERVED_EXACT.toHashSet()

    /**
     * Ce que le champ « @pseudo » garde de la frappe : forme NFKC (« ａｄｍｉｎ » → « admin »), minuscules,
     * sans « @ » initial ni espaces aux extrémités. Les caractères douteux restent, pour être expliqués.
     */
    fun normalizeHandleTyping(raw: String): String {
        val n = Normalizer.normalize(raw, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
        val trimmed = n.trim().removePrefix("@")
        return capChars(Normalizer.normalize(trimmed, Normalizer.Form.NFKC), HANDLE_FIELD_MAX)
    }

    /** Lettres d'autres alphabets qui imitent des lettres latines (cyrillique, grec, etc.). */
    private val CONFUSABLES: Set<Int> = (
        "аеорсухіјѕԁԛԝӏһԍкмнтвьѵүɡɑοαειικνρτυχϲϳԀʏℓ" +
            "АВЕКМНОРСТХІЈЅΑΒΕΖΗΙΚΜΝΟΡΤΥΧ"
        ).codePoints().toArray().toHashSet()

    /** Premier problème du pseudo (déjà passé par [normalizeHandleTyping]) ou nul. */
    fun checkHandle(input: String): HandleProblem? {
        val h = input
        if (h.isEmpty()) return HandleProblem.EMPTY
        val cps = h.codePoints().toArray()
        if (cps.any { isInvisible(it) || isBidiControl(it) }) return HandleProblem.INVISIBLE
        val scripts = HashSet<Character.UnicodeScript>()
        var latin = false
        var confusable = false
        var otherLetters = 0
        var confusableLetters = 0
        for (cp in cps) {
            val t = Character.getType(cp)
            if (t == Character.NON_SPACING_MARK.toInt() || t == Character.ENCLOSING_MARK.toInt() || t == Character.COMBINING_SPACING_MARK.toInt()) {
                confusable = true; continue
            }
            if (!Character.isLetterOrDigit(cp)) continue
            val sc = Character.UnicodeScript.of(cp)
            if (sc == Character.UnicodeScript.COMMON || sc == Character.UnicodeScript.INHERITED) continue
            scripts += sc
            if (sc == Character.UnicodeScript.LATIN) latin = true
            else {
                otherLetters++
                if (cp in CONFUSABLES) { confusable = true; confusableLetters++ }
            }
        }
        if (confusable && (latin || (otherLetters > 0 && otherLetters == confusableLetters))) return HandleProblem.LOOKALIKE
        if (scripts.size > 1) return HandleProblem.MIXED_SCRIPTS
        if (cps.any { !(it in 'a'.code..'z'.code || it in '0'.code..'9'.code || it == '_'.code) }) return HandleProblem.BAD_CHARS
        if (h.length < HANDLE_MIN) return HandleProblem.TOO_SHORT
        if (h.length > HANDLE_MAX) return HandleProblem.TOO_LONG
        if (h.startsWith('_') || h.endsWith('_')) return HandleProblem.EDGE_UNDERSCORE
        if (!HANDLE_REGEX.matches(h)) return HandleProblem.BAD_CHARS
        if (h in RESERVED_SET || RESERVED_REGEX.matches(h)) return HandleProblem.RESERVED
        return null
    }

    // ================================================================== Messages d'erreur

    private val TECHNICAL = Regex(
        "(Exception|Error:|PERMISSION_DENIED|UNAVAILABLE|UNAUTHENTICATED|DEADLINE_EXCEEDED|FAILED_PRECONDITION|" +
            "RESOURCE_EXHAUSTED|NOT_FOUND|ALREADY_EXISTS|INTERNAL|java\\.|kotlin\\.|com\\.google|firebase|://|" +
            "\\bnull\\b|\\b[A-Z]{2,}_[A-Z_]{2,}\\b|^\\s*\\[|\\bat [a-z]+\\.[a-z])",
    )

    /** Vrai si [msg] ressemble à un message technique (anglais, code, pile) à ne pas montrer tel quel. */
    fun looksTechnical(msg: String?): Boolean = msg.isNullOrBlank() || msg.length > 300 || TECHNICAL.containsMatchIn(msg)
}

/**
 * Délai progressif après des échecs de connexion (côté appli ; Firebase Auth a ses propres limites
 * côté serveur). 3 essais libres, puis 2 s, 4 s, 8 s… jusqu'à 5 min. Partagé par toutes les saisies
 * du mot de passe de l'appli (connexion, réauthentification).
 */
class LoginThrottle(private val clock: () -> Long = System::currentTimeMillis) {
    private var failures = 0
    private var until = 0L

    /** Millisecondes à attendre avant le prochain essai (0 = libre). */
    fun waitMs(): Long = (until - clock()).coerceAtLeast(0L)

    fun onFailure() {
        failures++
        if (failures >= FREE_TRIES) until = clock() + delayFor(failures)
    }

    fun onSuccess() { failures = 0; until = 0L }

    companion object {
        const val FREE_TRIES = 3
        const val MAX_DELAY_MS = 300_000L
        fun delayFor(failures: Int): Long =
            if (failures < FREE_TRIES) 0L else minOf(MAX_DELAY_MS, 2_000L shl minOf(failures - FREE_TRIES, 20))
        /** Instance de l'appli (survit aux changements d'écran). */
        val shared = LoginThrottle()
    }
}
