package com.spiritua.tessera.sauvegarde

import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Clé de récupération de la sauvegarde : 128 bits aléatoires, tirés sur le téléphone, montrés UNE fois à
 * l'utilisateur et jamais envoyés au serveur ni enregistrés (le téléphone ne garde que les clés dérivées).
 *
 * Forme écrite : 30 symboles en 6 groupes de 5 (base32 de Crockford : ni I, ni L, ni O, ni U), soit
 * 128 bits de clé + 22 bits de somme de contrôle (SHA-256 tronqué) : une faute de copie passe inaperçue
 * moins d'une fois sur 4 millions. À la saisie : casse, espaces et tirets ignorés, O lu 0, I et L lus 1.
 */
class CleRecuperation internal constructor(octets: ByteArray) {
    private val cle = octets.copyOf()

    init { require(cle.size == TAILLE) { "clé de récupération : $TAILLE octets" } }

    internal fun octets(): ByteArray = cle.copyOf()

    fun texte(): String {
        val n = BigInteger(1, cle).shiftLeft(BITS_SOMME).or(BigInteger.valueOf(somme(cle)))
        val s = (SYMBOLES - 1 downTo 0).map { ALPHABET[n.shiftRight(5 * it).toInt() and 31] }.joinToString("")
        return s.chunked(GROUPE).joinToString("-")
    }

    fun memeQue(autre: CleRecuperation): Boolean = MessageDigest.isEqual(cle, autre.cle)

    fun effacer() = cle.fill(0)

    /** Jamais la clé dans un journal ou un message d'erreur. */
    override fun toString(): String = "CleRecuperation(…)"

    sealed interface Lecture {
        class Valide(val cle: CleRecuperation) : Lecture
        /** Longueur différente de [SYMBOLES] ([saisis] symboles lus). */
        data class Longueur(val saisis: Int) : Lecture
        /** Caractère hors de l'alphabet, au rang [rang] (1 = premier symbole). */
        data class Caractere(val rang: Int) : Lecture
        /** Bonne forme, mais somme de contrôle fausse : faute de copie. */
        data object Somme : Lecture
    }

    companion object {
        const val TAILLE = 16
        const val SYMBOLES = 30
        const val GROUPE = 5
        private const val BITS_SOMME = 22
        private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
        private val DOMAINE = "luzelle/sauvegarde/somme/v1\n".toByteArray()

        fun nouvelle(hasard: SecureRandom = SecureRandom()): CleRecuperation {
            val o = ByteArray(TAILLE).also { hasard.nextBytes(it) }
            return CleRecuperation(o).also { o.fill(0) }
        }

        private fun somme(cle: ByteArray): Long {
            val h = MessageDigest.getInstance("SHA-256").run { update(DOMAINE); digest(cle) }
            val v = ((h[0].toLong() and 0xFF) shl 16) or ((h[1].toLong() and 0xFF) shl 8) or (h[2].toLong() and 0xFF)
            return v shr (24 - BITS_SOMME)
        }

        /** Saisie sans séparateurs, en majuscules, O lu 0, I et L lus 1 ; un caractère interdit est gardé tel quel. */
        internal fun normaliser(saisie: String): String = buildString {
            for (c in saisie) {
                if (c.isWhitespace() || c == '\u00A0' || c in "-‐‑‒–—_.") continue
                append(when (val m = c.uppercaseChar()) { 'O' -> '0'; 'I', 'L' -> '1'; else -> m })
            }
        }

        fun lire(saisie: String): Lecture {
            var n = BigInteger.ZERO
            var lus = 0
            for (x in normaliser(saisie)) {
                val v = ALPHABET.indexOf(x)
                if (v < 0) return Lecture.Caractere(lus + 1)
                lus++
                if (lus <= SYMBOLES) n = n.shiftLeft(5).or(BigInteger.valueOf(v.toLong()))
            }
            if (lus != SYMBOLES) return Lecture.Longueur(lus)
            val brut = n.shiftRight(BITS_SOMME).toByteArray() // big-endian, éventuel zéro de signe en tête
            val cle = ByteArray(TAILLE)
            val pris = minOf(TAILLE, brut.size)
            brut.copyInto(cle, TAILLE - pris, brut.size - pris, brut.size)
            brut.fill(0)
            val attendue = n.and(BigInteger.ONE.shiftLeft(BITS_SOMME) - BigInteger.ONE).toLong()
            return if (somme(cle) == attendue) Lecture.Valide(CleRecuperation(cle)) else Lecture.Somme
        }
    }
}
