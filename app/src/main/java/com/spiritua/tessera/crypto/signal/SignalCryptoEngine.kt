package com.spiritua.tessera.crypto.signal

import com.spiritua.tessera.crypto.CryptoEngine
import com.spiritua.tessera.crypto.Padding
import org.signal.libsignal.protocol.IdentityKey
import org.signal.libsignal.protocol.IdentityKeyPair
import org.signal.libsignal.protocol.SessionBuilder
import org.signal.libsignal.protocol.SessionCipher
import org.signal.libsignal.protocol.SignalProtocolAddress
import org.signal.libsignal.protocol.ecc.ECKeyPair
import org.signal.libsignal.protocol.ecc.ECPublicKey
import org.signal.libsignal.protocol.fingerprint.NumericFingerprintGenerator
import org.signal.libsignal.protocol.kem.KEMKeyPair
import org.signal.libsignal.protocol.kem.KEMKeyType
import org.signal.libsignal.protocol.kem.KEMPublicKey
import org.signal.libsignal.protocol.message.CiphertextMessage
import org.signal.libsignal.protocol.message.PreKeySignalMessage
import org.signal.libsignal.protocol.message.SignalMessage
import org.signal.libsignal.protocol.state.KyberPreKeyRecord
import org.signal.libsignal.protocol.state.PreKeyBundle
import org.signal.libsignal.protocol.state.SignedPreKeyRecord
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Chiffrement de bout en bout avec libsignal : PQXDH (X25519 + Kyber-1024) pour ouvrir la session,
 * puis Double Ratchet (clé neuve à chaque message). Les contenus sont remplis ([Padding]) avant chiffrement.
 *
 * [localName] est l'identifiant de ce compte (uid) ; [localDeviceId] celui de CE téléphone (1 = appareil
 * principal, 2 à 5 = appareil lié avec sa propre identité : docs/SECURITE.md § 13).
 * Non thread-safe (comme libsignal) : appels sérialisés par [lock].
 */
class SignalCryptoEngine(
    private val store: TesseraProtocolStore,
    private val localName: () -> String,
    private val localDeviceId: () -> Int = { 1 },
) : CryptoEngine {

    private val lock = Any()
    private val random = SecureRandom()

    private fun localAddress() = SignalProtocolAddress(localName().ifBlank { "local" }, localDeviceId())

    override fun hasIdentity(): Boolean = synchronized(lock) { store.hasLocalIdentity() }

    override fun ensureIdentity() {
        synchronized(lock) {
            if (store.hasLocalIdentity()) return
            val identity = IdentityKeyPair.generate()
            val registrationId = 1 + random.nextInt(16380)
            store.saveLocalIdentity(identity, registrationId)
            rotatePreKeys(identity)
        }
    }

    /** Génère une pré-clé signée (X25519) et une pré-clé Kyber de dernier recours, signées par l'identité. */
    private fun rotatePreKeys(identity: IdentityKeyPair) {
        val now = System.currentTimeMillis()
        val signedId = LAST_RESORT_MIN_ID + random.nextInt(0xFFFFFF)
        val signedPair = ECKeyPair.generate()
        val signedSig = identity.privateKey.calculateSignature(signedPair.publicKey.serialize())
        store.storeSignedPreKey(signedId, SignedPreKeyRecord(signedId, now, signedPair, signedSig))

        val kyberId = LAST_RESORT_MIN_ID + random.nextInt(0xFFFFFF)
        val kyberPair = KEMKeyPair.generate(KEMKeyType.KYBER_1024)
        val kyberSig = identity.privateKey.calculateSignature(kyberPair.publicKey.serialize())
        store.storeKyberPreKey(kyberId, KyberPreKeyRecord(kyberId, now, kyberPair, kyberSig))
    }

    override fun publicBundle(): CryptoEngine.PublicBundle = synchronized(lock) {
        val identity = store.getIdentityKeyPair()
        val signed = store.loadSignedPreKeys().maxByOrNull { it.timestamp }
            ?: throw IllegalStateException("pré-clé signée absente")
        val kyber = store.loadKyberPreKeys().filter { it.id >= LAST_RESORT_MIN_ID }.maxByOrNull { it.timestamp }
            ?: throw IllegalStateException("pré-clé Kyber absente")
        CryptoEngine.PublicBundle(
            registrationId = store.getLocalRegistrationId(),
            deviceId = localDeviceId(),
            identityKey = identity.publicKey.serialize(),
            signedPreKeyId = signed.id,
            signedPreKey = signed.keyPair.publicKey.serialize(),
            signedPreKeySignature = signed.signature,
            kyberPreKeyId = kyber.id,
            kyberPreKey = kyber.keyPair.publicKey.serialize(),
            kyberPreKeySignature = kyber.signature,
        )
    }

    override fun generateOneTimePreKeys(count: Int): CryptoEngine.OneTimeKeys = synchronized(lock) {
        val identity = store.getIdentityKeyPair()
        val now = System.currentTimeMillis()
        val ec = ArrayList<Pair<Int, ByteArray>>(count)
        val pq = ArrayList<Triple<Int, ByteArray, ByteArray>>(count)
        val ecRecords = ArrayList<org.signal.libsignal.protocol.state.PreKeyRecord>(count)
        val pqRecords = ArrayList<KyberPreKeyRecord>(count)
        val taken = HashSet<Int>()
        var next = store.nextOneTimeId()
        repeat(count.coerceIn(0, 1000)) {
            // AUD-21 : on ne réutilise jamais l'identifiant d'une prékey encore en attente (non consommée) ;
            // sinon un message d'ouverture déjà en route viserait une clé remplacée.
            var guard = 0
            while ((next in taken || store.containsPreKey(next) || store.containsKyberPreKey(next)) && guard <= ONE_TIME_MAX_ID) {
                next = (next + 1) % (ONE_TIME_MAX_ID + 1)
                guard++
            }
            if (guard > ONE_TIME_MAX_ID) return@repeat // les 1000 identifiants sont occupés : rien à remplacer
            val id = next
            taken += id
            next = (next + 1) % (ONE_TIME_MAX_ID + 1)
            val pair = ECKeyPair.generate()
            ecRecords += org.signal.libsignal.protocol.state.PreKeyRecord(id, pair)
            ec += id to pair.publicKey.serialize()
            val kem = KEMKeyPair.generate(KEMKeyType.KYBER_1024)
            val pub = kem.publicKey.serialize()
            val sig = identity.privateKey.calculateSignature(pub)
            pqRecords += KyberPreKeyRecord(id, now, kem, sig)
            pq += Triple(id, pub, sig)
        }
        // Une seule écriture du magasin chiffré (avant : 2 réécritures complètes par prékey, soit
        // ~50 Mo chiffrés par la puce StrongBox pour 100 prékeys : l'inscription ne finissait jamais).
        store.storeOneTimeBatch(ecRecords, pqRecords, next)
        CryptoEngine.OneTimeKeys(ec, pq)
    }

    override fun fingerprint(): String = synchronized(lock) {
        val pub = store.getIdentityKeyPair().publicKey.serialize()
        val digest = MessageDigest.getInstance("SHA-256").digest(pub)
        // 6 groupes de 5 chiffres, lisibles à voix haute.
        (0 until 6).joinToString(" ") { g ->
            val v = ((digest[g * 4].toLong() and 0xFF) shl 24) or
                ((digest[g * 4 + 1].toLong() and 0xFF) shl 16) or
                ((digest[g * 4 + 2].toLong() and 0xFF) shl 8) or
                (digest[g * 4 + 3].toLong() and 0xFF)
            "%05d".format(v % 100_000)
        }
    }

    override fun hasSession(peerId: String, deviceId: Int): Boolean = synchronized(lock) {
        store.containsSession(SignalProtocolAddress(peerId, deviceId))
    }

    override fun startSession(peerId: String, bundle: CryptoEngine.PublicBundle) {
        synchronized(lock) {
            require(bundle.isAcceptable()) { "Paquet de clés refusé (prékey Kyber ou signature manquante)" }
            val remote = SignalProtocolAddress(peerId, bundle.deviceId)
            val preKeyPublic: ECPublicKey? = bundle.preKey?.let { ECPublicKey(it) }
            val pkb = PreKeyBundle(
                bundle.registrationId,
                bundle.deviceId,
                if (preKeyPublic != null) bundle.preKeyId else PreKeyBundle.NULL_PRE_KEY_ID,
                preKeyPublic,
                bundle.signedPreKeyId,
                ECPublicKey(bundle.signedPreKey),
                bundle.signedPreKeySignature,
                IdentityKey(bundle.identityKey),
                bundle.kyberPreKeyId,
                KEMPublicKey(bundle.kyberPreKey),
                bundle.kyberPreKeySignature,
            )
            SessionBuilder(store, store, store, store, remote, localAddress()).process(pkb)
        }
    }

    private fun cipher(peerId: String, deviceId: Int) =
        SessionCipher(store, store, store, store, store, localAddress(), SignalProtocolAddress(peerId, deviceId))

    override fun encrypt(peerId: String, plaintext: ByteArray, deviceId: Int): CryptoEngine.Envelope = synchronized(lock) {
        val msg: CiphertextMessage = cipher(peerId, deviceId).encrypt(Padding.pad(plaintext))
        CryptoEngine.Envelope(msg.type, msg.serialize())
    }

    override fun decrypt(peerId: String, envelope: CryptoEngine.Envelope, deviceId: Int): ByteArray = synchronized(lock) {
        val c = cipher(peerId, deviceId)
        val padded = when (envelope.type) {
            CiphertextMessage.PREKEY_TYPE -> c.decrypt(PreKeySignalMessage(envelope.body))
            CiphertextMessage.WHISPER_TYPE -> c.decrypt(SignalMessage(envelope.body))
            else -> throw IllegalArgumentException("type de message inconnu : ${envelope.type}")
        }
        try {
            Padding.unpad(padded)
        } finally {
            padded.fill(0)
        }
    }

    override fun sealTo(recipientIdentityKey: ByteArray, plain: ByteArray): ByteArray =
        IdentityKey(recipientIdentityKey).publicKey.seal(plain, HPKE_INFO, byteArrayOf())

    override fun openSealed(sealed: ByteArray): ByteArray = synchronized(lock) {
        store.getIdentityKeyPair().privateKey.open(sealed, HPKE_INFO, byteArrayOf())
    }

    override fun sign(message: ByteArray): ByteArray = synchronized(lock) {
        store.getIdentityKeyPair().privateKey.calculateSignature(message)
    }

    override fun verify(identityKey: ByteArray, message: ByteArray, signature: ByteArray): Boolean =
        runCatching { IdentityKey(identityKey).publicKey.verifySignature(message, signature) }.getOrDefault(false)

    override fun peerIdentity(peerId: String): ByteArray? = synchronized(lock) {
        store.getIdentity(SignalProtocolAddress(peerId, 1))?.serialize()
    }

    override fun peerIdentityChanged(peerId: String): Boolean = synchronized(lock) {
        store.identityChanged(SignalProtocolAddress(peerId, 1))
    }

    override fun trustPeerIdentity(peerId: String, identityKey: ByteArray) {
        synchronized(lock) {
            val address = SignalProtocolAddress(peerId, 1)
            val key = IdentityKey(identityKey)
            val previous = store.getIdentity(address)
            if (previous != null && previous != key) store.deleteSession(address)
            store.replaceIdentity(address, key)
            store.markIdentityVerified(address)
        }
    }

    override fun preKeyMessageIdentity(body: ByteArray): ByteArray =
        PreKeySignalMessage(body).identityKey.serialize()

    override fun safetyNumber(myId: String, peerId: String, peerIdentityKey: ByteArray): String = synchronized(lock) {
        val mine = store.getIdentityKeyPair().publicKey
        NumericFingerprintGenerator(FINGERPRINT_ITERATIONS)
            .createFor(FINGERPRINT_VERSION, myId.toByteArray(), mine, peerId.toByteArray(), IdentityKey(peerIdentityKey))
            .displayableFingerprint.displayText
    }

    override fun wipe() {
        synchronized(lock) { store.wipe() }
    }

    override fun deviceIdentity(peerId: String, deviceId: Int): ByteArray? = synchronized(lock) {
        store.getIdentity(SignalProtocolAddress(peerId, deviceId))?.serialize()
    }

    override fun resetDevice(peerId: String, deviceId: Int) {
        if (deviceId == 1) return
        synchronized(lock) {
            val address = SignalProtocolAddress(peerId, deviceId)
            store.deleteSession(address)
            store.forgetIdentity(address)
        }
    }

    private companion object {
        const val HPKE_INFO = "tessera/sealed-sender/v1"
        /** Les prékeys « de dernier recours » ont un identifiant >= 1000 ; 0..999 = usage unique. */
        const val LAST_RESORT_MIN_ID = 1000
        const val ONE_TIME_MAX_ID = 999
        /** Comme Signal : 5200 itérations (> 112 bits), version 2 (identifiants stables = uid). */
        const val FINGERPRINT_ITERATIONS = 5200
        const val FINGERPRINT_VERSION = 2
    }
}
