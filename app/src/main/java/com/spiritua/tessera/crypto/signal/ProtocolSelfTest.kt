package com.spiritua.tessera.crypto.signal

import com.spiritua.tessera.R
import com.spiritua.tessera.i18n.Tr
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
            lines += Tr.s(R.string.identites_x25519_pre_cles_kyber)

            alice.startSession("lea", bob.publicBundle())
            lines += Tr.s(R.string.session_pqxdh_ouverte)

            val first = alice.encrypt("lea", "Bonjour Léa".toByteArray())
            check(first.type == 3) { Tr.s(R.string.premier_message_doit_ouvrir_session) }
            val got1 = String(bob.decrypt("toi", first))
            check(got1 == "Bonjour Léa") { Tr.s(R.string.dechiffrement_incorrect) }

            val reply = bob.encrypt("toi", "Bien reçu".toByteArray())
            val got2 = String(alice.decrypt("lea", reply))
            check(got2 == "Bien reçu") { Tr.s(R.string.reponse_incorrecte) }

            val again = alice.encrypt("lea", "Clé neuve".toByteArray())
            check(again.type == 2) { Tr.s(R.string.ratchet_doit_etre_etabli) }
            check(String(bob.decrypt("toi", again)) == "Clé neuve")
            lines += Tr.s(R.string.double_ratchet_3_messages_cle)

            val blob = "pièces".repeat(200).toByteArray()
            val sealed = MediaCipher.encrypt(blob, "msg-1".toByteArray())
            val back = MediaCipher.decrypt(sealed.ciphertext, sealed.key, sealed.nonce, "msg-1".toByteArray())
            check(back.contentEquals(blob))
            lines += Tr.s(R.string.aes_256_gcm_blob_chiffre)

            val secret = MediaCipher.newKey()
            val shares = Shamir.split(secret, 5, 3)
            check(Shamir.combine(listOf(shares[0], shares[2], shares[4])).contentEquals(secret))
            lines += Tr.s(R.string.coffre_plusieurs_cles_3_cles)

            val sig = alice.sign("autorisation".toByteArray())
            check(bob.verify(alice.publicBundle().identityKey, "autorisation".toByteArray(), sig))
            lines += Tr.s(R.string.signature_autorisations_verifiee)

            alice.wipe(); bob.wipe()
            Report(true, lines)
        } catch (t: Throwable) {
            lines += Tr.s(R.string.echec, t.javaClass.simpleName, t.message.orEmpty())
            Report(false, lines)
        }
    }
}
