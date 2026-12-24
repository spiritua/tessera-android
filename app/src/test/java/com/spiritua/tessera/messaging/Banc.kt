package com.spiritua.tessera.messaging

import com.spiritua.tessera.circles.NoHardware
import com.spiritua.tessera.crypto.CryptoEngine
import com.spiritua.tessera.data.Contact
import com.spiritua.tessera.data.VaultRepository
import com.spiritua.tessera.security.AccountStore
import com.spiritua.tessera.security.EncryptedFileStore
import com.spiritua.tessera.transport.Ids
import com.spiritua.tessera.transport.InboxItem
import com.spiritua.tessera.transport.LocalDemoTransport
import com.spiritua.tessera.transport.Schema
import com.spiritua.tessera.transport.Transport
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/**
 * Deux vrais [Messenger] reliés par un faux serveur. Seule la cryptographie Signal est simulée (enveloppe liée à la clé
 * du destinataire, pas de cliquet) : un rejeu du serveur arrive donc jusqu'aux règles de l'appli.
 */
internal class Banc {
    val dir = Files.createTempDirectory("banc").toFile()
    val boites = ConcurrentHashMap<String, MutableList<InboxItem>>()
    /** Heure du serveur = heure réelle + décalage. */
    @Volatile var decalage = 0L
    @Volatile var envois = 0

    fun ik(uid: String) = MessageDigest.getInstance("SHA-256").digest(uid.toByteArray()) + byteArrayOf(5)
    fun file(name: String) = EncryptedFileStore(dir.resolve(name), name, null, NoHardware)
    fun boite(uid: String): MutableList<InboxItem> = boites.getOrPut(uid) { mutableListOf() }

    inner class Crypto(uid: String) : CryptoEngine {
        private val mine = ik(uid)
        private fun sig(k: ByteArray, m: ByteArray) = MessageDigest.getInstance("SHA-512").digest(k + m)
        override fun ensureIdentity() = Unit
        override fun hasIdentity() = true
        override fun publicBundle() = CryptoEngine.PublicBundle(1, 1, mine, 1, ByteArray(33), ByteArray(64), 1, ByteArray(1568), ByteArray(64))
        override fun generateOneTimePreKeys(count: Int) = CryptoEngine.OneTimeKeys(emptyList(), emptyList())
        override fun fingerprint() = ""
        override fun hasSession(peerId: String, deviceId: Int) = true
        override fun startSession(peerId: String, bundle: CryptoEngine.PublicBundle) = Unit
        override fun encrypt(peerId: String, plaintext: ByteArray, deviceId: Int) = CryptoEngine.Envelope(2, plaintext.copyOf())
        override fun decrypt(peerId: String, envelope: CryptoEngine.Envelope, deviceId: Int) = envelope.body.copyOf()
        override fun sealTo(recipientIdentityKey: ByteArray, plain: ByteArray) = recipientIdentityKey + plain
        override fun openSealed(sealed: ByteArray): ByteArray {
            require(sealed.copyOf(33).contentEquals(mine)) { "pas pour moi" }
            return sealed.copyOfRange(33, sealed.size)
        }
        override fun sign(message: ByteArray) = sig(mine, message)
        override fun verify(identityKey: ByteArray, message: ByteArray, signature: ByteArray) = sig(identityKey, message).contentEquals(signature)
        override fun peerIdentity(peerId: String): ByteArray? = ik(peerId)
        override fun peerIdentityChanged(peerId: String) = false
        override fun trustPeerIdentity(peerId: String, identityKey: ByteArray) = Unit
        override fun preKeyMessageIdentity(body: ByteArray) = ByteArray(33)
        override fun safetyNumber(myId: String, peerId: String, peerIdentityKey: ByteArray) = ""
        override fun wipe() = Unit
    }

    inner class Reseau(private val uid: String) : Transport by LocalDemoTransport() {
        override suspend fun fetchIdentityKey(uid: String): ByteArray? = ik(uid)
        override suspend fun send(toUid: String, accessKey: ByteArray, envelope: ByteArray, retractHash: ByteArray): Result<String> {
            envois++
            val id = Ids.random()
            boite(toUid) += InboxItem(id, envelope, System.currentTimeMillis() + decalage, Schema.State.SEALED)
            return Result.success(id)
        }
        override suspend fun deleteFromInbox(messageId: String): Result<Unit> {
            boite(uid).removeAll { it.id == messageId }
            return Result.success(Unit)
        }
        override suspend fun requestRetraction(toUid: String, messageId: String, retractSecret: ByteArray): Result<Unit> = runCatching {
            val i = boite(toUid).indexOfFirst { it.id == messageId }
            boite(toUid)[i] = boite(toUid)[i].copy(state = Schema.State.RETRACT_REQUESTED, envelope = ByteArray(0))
        }
        override suspend fun answerRetraction(messageId: String, accepted: Boolean, signature: ByteArray): Result<Unit> = Result.success(Unit)
    }

    inner class Tel(val uid: String, pair: String) {
        val account = AccountStore(file("compte-$uid")).also { a -> a.update { it.copy(uid = uid, handle = uid.take(5), readStatusVisible = true) } }
        val vault = VaultRepository(file("coffre-$uid"))
        val crypto = Crypto(uid)
        val reseau = Reseau(uid)
        val service = MessageService(crypto, reseau, { uid })
        val messenger = Messenger(crypto, reseau, service, vault, account, file("boite-$uid"), Quarantine({ null }, {})) { Result.success(Unit) }

        init {
            val b64 = Base64.getEncoder()
            vault.upsertContact(Contact(pair, pair.take(5), b64.encodeToString(ik(pair)), b64.encodeToString(ByteArray(32)), Contact.ACTIVE))
        }

        /** Relève la boîte, dans l'ordre donné par [ordre] si précisé (un appel par élément). */
        suspend fun relever(ordre: List<InboxItem>? = null) {
            if (ordre == null) messenger.processInbox(boite(uid).toList()) else ordre.forEach { messenger.processInbox(listOf(it)) }
        }
        suspend fun texte(id: String): String = messenger.openPayload(vault.message(id)!!).getOrThrow().toString(Charsets.UTF_8)
        /** Contenu brut déposé par un client modifié. */
        suspend fun deposer(vers: String, c: SealedContent) = service.sendContent(vers, ByteArray(32), c, ik(vers)).getOrThrow().messageId
    }

    val alice = Tel(ALICE, BOB)
    val bob = Tel(BOB, ALICE)

    companion object {
        const val ALICE = "alice00001"
        const val BOB = "bob0000001"
    }
}
