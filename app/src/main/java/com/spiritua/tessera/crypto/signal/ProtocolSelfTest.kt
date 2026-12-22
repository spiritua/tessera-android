package com.spiritua.tessera.crypto.signal

import com.spiritua.tessera.crypto.MediaCipher
import com.spiritua.tessera.crypto.Shamir

/**
 * Auto-test lancé depuis le Bouclier : deux identités éphémères (« Toi » et « Léa », en mémoire)
 * ouvrent une session PQXDH, échangent des messages dans les deux sens (Double Ratchet),
 * puis on vérifie AES-256-GCM et Shamir 3/5. Rien n'est envoyé sur le réseau.
 */
object ProtocolSelfTest {

    data class Report(val ok: Boolean, val lines: List<String>)

    fun run(): Report {
        val lines = mutableListOf<String>()
        return try {
            val alice = SignalCryptoEngine(TesseraProtocolStore(MemoryBackend()), { "toi" })
            val bob = SignalCryptoEngine(TesseraProtocolStore(MemoryBackend()), { "lea" })
            alice.ensureIdentity()
            bob.ensureIdentity()
            lines += "Identités X25519 + pré-clés Kyber-1024 créées"

            alice.startSession("lea", bob.publicBundle())
            lines += "Session PQXDH ouverte"

            val first = alice.encrypt("lea", "Bonjour Léa".toByteArray())
            check(first.type == 3) { "le premier message doit ouvrir la session" }
            val got1 = String(bob.decrypt("toi", first))
            check(got1 == "Bonjour Léa") { "déchiffrement incorrect" }

            val reply = bob.encrypt("toi", "Bien reçu".toByteArray())
            val got2 = String(alice.decrypt("lea", reply))
            check(got2 == "Bien reçu") { "réponse incorrecte" }

            val again = alice.encrypt("lea", "Clé neuve".toByteArray())
            check(again.type == 2) { "le ratchet doit être établi" }
            check(String(bob.decrypt("toi", again)) == "Clé neuve")
            lines += "Double Ratchet : 3 messages, une clé neuve chacun"

            val blob = "pièces".repeat(200).toByteArray()
            val sealed = MediaCipher.encrypt(blob, "msg-1".toByteArray())
            val back = MediaCipher.decrypt(sealed.ciphertext, sealed.key, sealed.nonce, "msg-1".toByteArray())
            check(back.contentEquals(blob))
            lines += "AES-256-GCM : blob chiffré puis vérifié"

            val secret = MediaCipher.newKey()
            val shares = Shamir.split(secret, 5, 3)
            check(Shamir.combine(listOf(shares[0], shares[2], shares[4])).contentEquals(secret))
            lines += "Coffre à plusieurs clés : 3 clés sur 5 suffisent"

            val sig = alice.sign("autorisation".toByteArray())
            check(bob.verify(alice.publicBundle().identityKey, "autorisation".toByteArray(), sig))
            lines += "Signature des autorisations vérifiée"

            alice.wipe(); bob.wipe()
            Report(true, lines)
        } catch (t: Throwable) {
            lines += "Échec : ${t.javaClass.simpleName} ${t.message.orEmpty()}"
            Report(false, lines)
        }
    }
}
