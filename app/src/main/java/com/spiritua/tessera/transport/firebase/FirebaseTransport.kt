package com.spiritua.tessera.transport.firebase

import com.spiritua.tessera.R
import com.spiritua.tessera.i18n.Tr
import com.google.firebase.Timestamp
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.Blob
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.WriteBatch
import com.spiritua.tessera.crypto.CryptoEngine
import com.spiritua.tessera.domain.Expiry
import com.spiritua.tessera.domain.ShareGrant
import com.spiritua.tessera.transport.AccountDeletionReport
import com.spiritua.tessera.moderation.EvidenceSealer
import com.spiritua.tessera.transport.AuthOutcome
import com.spiritua.tessera.transport.Compteurs
import com.spiritua.tessera.transport.Ids
import com.spiritua.tessera.transport.InboxItem
import com.spiritua.tessera.transport.PurgeLedger
import com.spiritua.tessera.transport.PurgeReport
import com.spiritua.tessera.transport.Schema
import com.spiritua.tessera.transport.SentState
import com.spiritua.tessera.transport.Transport
import com.spiritua.tessera.transport.UnitesUtilisees
import kotlinx.coroutines.launch
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import com.spiritua.tessera.ui.auth.SetupFailure
import com.spiritua.tessera.ui.auth.SetupJournal
import java.util.Date

/**
 * Transport réel sur Firebase (forfait Spark) : Auth (e-mail + mot de passe), Firestore (boîte aux
 * lettres chiffrée, clés publiques, blobs en morceaux de 256 Kio). Aligné sur firebase/firestore.rules.
 *
 * Le serveur ne reçoit que : des enveloppes scellées (taille fixe), des empreintes, des horodatages.
 * Aucun champ « expéditeur » dans les messages (expéditeur scellé).
 *
 * Sans TTL (forfait Spark), la suppression physique des documents expirés est faite par leurs
 * propriétaires via [purgeServer] ; [ledger] garde la trace des blobs et autorisations créés ici.
 */
class FirebaseTransport(
    private val ledger: PurgeLedger = PurgeLedger.inMemory(),
    /** Identifiant de CE téléphone (1 = principal) : un appareil lié lit sa propre boîte dmail/{uid}/d{n}. */
    private val deviceBox: () -> Int = { 1 },
) : Transport {
    override val isRemote = true
    override val label: String get() = Tr.s(R.string.serveur_luciole_firebase)

    private val auth: FirebaseAuth get() = FirebaseAuth.getInstance()
    private val db: FirebaseFirestore get() = FirebaseFirestore.getInstance()

    private fun me(): String = auth.currentUser?.uid ?: throw IllegalStateException(Tr.s(R.string.non_connecte))

    // ------------------------------------------------------------------ Compte

    override suspend fun signUp(email: String, password: String): AuthOutcome = try {
        SetupJournal.log("auth : inscription e-mail")
        val res = withTimeout(AUTH_TIMEOUT_MS) { auth.createUserWithEmailAndPassword(email.trim(), password).await() }
        val user = res.user ?: throw IllegalStateException(Tr.s(R.string.compte_non_cree))
        runCatching { withTimeout(AUTH_TIMEOUT_MS) { user.sendEmailVerification().await() } }
        SetupJournal.log("auth : compte créé", "vérifié=${user.isEmailVerified}")
        AuthOutcome.Ok(user.uid, user.isEmailVerified)
    } catch (e: Exception) {
        SetupJournal.log("auth : échec inscription", e.javaClass.simpleName)
        AuthOutcome.Failure(FirebaseErrors.french(e))
    }

    override suspend fun signIn(email: String, password: String): AuthOutcome = try {
        SetupJournal.log("auth : connexion e-mail")
        val res = withTimeout(AUTH_TIMEOUT_MS) { auth.signInWithEmailAndPassword(email.trim(), password).await() }
        val user = res.user ?: throw IllegalStateException(Tr.s(R.string.connexion_refusee))
        // Jeton frais : les règles exigent email_verified (un jeton émis avant le clic du lien dirait faux).
        if (user.isEmailVerified) runCatching { withTimeout(AUTH_TIMEOUT_MS) { user.getIdToken(true).await() } }
        SetupJournal.log("auth : connecté", "vérifié=${user.isEmailVerified}")
        AuthOutcome.Ok(user.uid, user.isEmailVerified)
    } catch (e: Exception) {
        SetupJournal.log("auth : échec connexion", e.javaClass.simpleName)
        AuthOutcome.Failure(FirebaseErrors.french(e))
    }

    override suspend fun sendVerificationEmail(): Boolean =
        runCatching { auth.currentUser?.sendEmailVerification()?.await(); true }.getOrDefault(false)

    override suspend fun refreshEmailVerified(): Boolean {
        val user = auth.currentUser ?: return false
        return try {
            withTimeout(AUTH_TIMEOUT_MS) { user.reload().await() }
            val fresh = auth.currentUser
            if (fresh != null && fresh.isEmailVerified) {
                // Après le clic du lien, le jeton en cache dit encore email_verified = false : on le renouvelle.
                withTimeout(AUTH_TIMEOUT_MS) { fresh.getIdToken(true).await() }
                SetupJournal.log("auth : e-mail vérifié, jeton renouvelé")
                true
            } else {
                SetupJournal.log("auth : e-mail pas encore vérifié")
                false
            }
        } catch (e: TimeoutCancellationException) {
            SetupJournal.log("auth : vérification sans réponse du serveur")
            throw SetupFailure(SetupFailure.Kind.TIMEOUT, "auth", e)
        } catch (e: Exception) {
            SetupJournal.log("auth : vérification impossible", e.javaClass.simpleName)
            false
        }
    }

    override fun currentUid(): String? = auth.currentUser?.uid

    override suspend fun sendPasswordReset(email: String): Boolean = try {
        auth.useAppLanguage()
        auth.sendPasswordResetEmail(email.trim()).await()
        true
    } catch (e: FirebaseAuthInvalidUserException) {
        true // compte inconnu : même réponse qu'un envoi réussi (aucune énumération des comptes)
    } catch (e: Exception) {
        false // réseau, adresse mal formée, trop de demandes
    }

    override suspend fun signOut() = auth.signOut()

    override suspend fun signInWithGoogle(idToken: String): AuthOutcome = try {
        SetupJournal.log("auth : connexion Google")
        val res = withTimeout(AUTH_TIMEOUT_MS) { auth.signInWithCredential(GoogleAuthProvider.getCredential(idToken, null)).await() }
        val user = res.user ?: throw IllegalStateException(Tr.s(R.string.connexion_refusee))
        // Les règles exigent email_verified : un compte Google l'a toujours, mais on rafraîchit le jeton.
        runCatching { withTimeout(AUTH_TIMEOUT_MS) { user.getIdToken(true).await() } }
        SetupJournal.log(
            "auth : connecté (Google)",
            "vérifié=${user.isEmailVerified} fournisseurs=${user.providerData.map { it.providerId }.filter { it != "firebase" }.sorted().joinToString("+")}",
        )
        AuthOutcome.Ok(user.uid, user.isEmailVerified)
    } catch (e: Exception) {
        SetupJournal.log("auth : échec Google", e.javaClass.simpleName)
        AuthOutcome.Failure(FirebaseErrors.french(e))
    }

    override suspend fun myHandle(): Result<String?> = runCatching {
        val snap = db.collection(Schema.USERS).document(me()).get(Source.SERVER).await()
        if (snap.exists()) snap.getString("handle") else null
    }

    // ------------------------------------------------------------------ Profil, pseudo, clés

    override suspend fun claimHandle(handle: String): Result<Unit> = runCatching {
        require(Schema.HANDLE_REGEX.matches(handle)) { Tr.s(R.string.pseudo_invalide) }
        val uid = me()
        // Profil + pseudo + unité de quota dans le même lot (règle users : unite('h:' + uid)).
        withQuota(Schema.Quota.profile(uid)) { batch ->
            batch.set(
                db.collection(Schema.USERS).document(uid),
                mapOf("handle" to handle, "age15" to true, "createdAt" to FieldValue.serverTimestamp()),
            )
            batch.set(db.collection(Schema.HANDLES).document(handle), mapOf("uid" to uid))
        }
        Unit
    }

    override suspend fun lookupHandle(handle: String): String? = runCatching {
        val snap = db.collection(Schema.HANDLES).document(handle).get().await()
        snap.getString("uid")
    }.getOrNull()

    override suspend fun publishKeys(bundle: CryptoEngine.PublicBundle): Result<Unit> = runCatching {
        require(bundle.isAcceptable()) { Tr.s(R.string.paquet_cles_incomplet_prekey_kyber) }
        val ref = db.collection(Schema.KEYS).document(me())
        val existing = ref.get().await()
        val sameIdentity = existing.exists() &&
            existing.getBlob("ik")?.toBytes()?.contentEquals(bundle.identityKey) == true
        val data = hashMapOf<String, Any>(
            "ik" to Blob.fromBytes(bundle.identityKey),
            "spk" to Blob.fromBytes(bundle.signedPreKey),
            "spkId" to bundle.signedPreKeyId.toLong(),
            "spkSig" to Blob.fromBytes(bundle.signedPreKeySignature),
            "pq" to Blob.fromBytes(bundle.kyberPreKey),
            "pqId" to bundle.kyberPreKeyId.toLong(),
            "pqSig" to Blob.fromBytes(bundle.kyberPreKeySignature),
            "reg" to bundle.registrationId.toLong(),
        )
        // Reprise idempotente : paquet déjà publié à l'identique => rien à écrire (ni unité de quota).
        if (sameIdentity && existing.getTimestamp("ikAt") != null && samePublishedBundle(existing, bundle)) return@runCatching
        // Clé d'identité inchangée : on garde ikAt ; sinon ikAt = heure serveur (alerte chez les contacts).
        data["ikAt"] = if (sameIdentity) existing.getTimestamp("ikAt") ?: FieldValue.serverTimestamp()
                       else FieldValue.serverTimestamp()
        // Publier ou republier son paquet coûte une unité (règle keys : unite('y:' + uid)).
        withQuota(Schema.Quota.keys(me())) { b -> b.set(ref, data) }
        // Nouvelle identité (téléphone effacé, réinstallation) : les prékeys à usage unique encore en
        // ligne appartiennent à l'ancienne identité ; un contact qui en prendrait une échouerait.
        if (existing.exists() && !sameIdentity) {
            runCatching { deleteOneByOne(ref.collection(Schema.OTPK)) }
            runCatching { deleteOneByOne(ref.collection(Schema.OTPQ)) }
        }
        Unit
    }

    private fun samePublishedBundle(s: DocumentSnapshot, b: CryptoEngine.PublicBundle): Boolean =
        s.getBlob("spk")?.toBytes()?.contentEquals(b.signedPreKey) == true &&
            s.getLong("spkId") == b.signedPreKeyId.toLong() &&
            s.getBlob("spkSig")?.toBytes()?.contentEquals(b.signedPreKeySignature) == true &&
            s.getBlob("pq")?.toBytes()?.contentEquals(b.kyberPreKey) == true &&
            s.getLong("pqId") == b.kyberPreKeyId.toLong() &&
            s.getBlob("pqSig")?.toBytes()?.contentEquals(b.kyberPreKeySignature) == true &&
            s.getLong("reg") == b.registrationId.toLong()

    override suspend fun fetchKeys(uid: String): CryptoEngine.PublicBundle? = try {
        val s = db.collection(Schema.KEYS).document(uid).get().await()
        if (!s.exists()) {
            null
        } else {
            var bundle = CryptoEngine.PublicBundle(
                registrationId = s.getLong("reg")!!.toInt(),
                deviceId = 1,
                identityKey = s.bytes("ik"),
                signedPreKeyId = s.getLong("spkId")!!.toInt(),
                signedPreKey = s.bytes("spk"),
                signedPreKeySignature = s.bytes("spkSig"),
                kyberPreKeyId = s.getLong("pqId")!!.toInt(),
                kyberPreKey = s.bytes("pq"),
                kyberPreKeySignature = s.bytes("pqSig"),
            )
            // Prékeys à usage unique : on en prend une de chaque (liste limitée à 1), consommée
            // (supprimée) contre une unité de quota. Stock vide : prékeys de dernier recours.
            consumeOneTime(uid, Schema.OTPK)?.let { (kid, d) ->
                bundle = bundle.copy(preKeyId = kid, preKey = d.bytes("pk"))
            }
            consumeOneTime(uid, Schema.OTPQ)?.let { (kid, d) ->
                bundle = bundle.copy(kyberPreKeyId = kid, kyberPreKey = d.bytes("pk"), kyberPreKeySignature = d.bytes("sig"))
            }
            if (bundle.isAcceptable()) bundle else null
        }
    } catch (e: Exception) {
        null
    }

    private suspend fun consumeOneTime(uid: String, kind: String): Pair<Int, DocumentSnapshot>? = try {
        val col = db.collection(Schema.KEYS).document(uid).collection(kind)
        val doc = col.limit(1).get().await().documents.firstOrNull()
        val kid = doc?.id?.toIntOrNull()
        if (doc == null || kid == null) {
            null
        } else {
            val label = if (kind == Schema.OTPK) Schema.Quota.otpk(uid, doc.id) else Schema.Quota.otpq(uid, doc.id)
            withQuota(label) { b -> b.delete(doc.reference) }
            kid to doc
        }
    } catch (e: Exception) {
        null
    }

    override suspend fun publishOneTimeKeys(keys: CryptoEngine.OneTimeKeys): Result<Unit> = runCatching {
        val base = db.collection(Schema.KEYS).document(me())
        // Lots de 50 écritures (limite Firestore : 500 par lot ; ~45 Kio par lot, progression régulière).
        (keys.ecKeys.map { (id, pk) -> Triple(Schema.OTPK, id, mapOf<String, Any>("pk" to Blob.fromBytes(pk))) } +
            keys.kyberKeys.map { (id, pk, sig) ->
                Triple(Schema.OTPQ, id, mapOf<String, Any>("pk" to Blob.fromBytes(pk), "sig" to Blob.fromBytes(sig)))
            })
            .chunked(50)
            .forEach { part ->
                // Reprise idempotente : un document de même identifiant laissé par une tentative précédente
                // (ou par une ancienne identité) ferait refuser tout le lot (règle otpk/otpq : create seulement).
                // Le titulaire peut supprimer ses prékeys sans quota ; supprimer un document absent est permis.
                val clear = db.batch()
                part.forEach { (kind, id, _) -> clear.delete(base.collection(kind).document(id.toString())) }
                clear.commit().await()
                val batch = db.batch()
                part.forEach { (kind, id, data) -> batch.set(base.collection(kind).document(id.toString()), data) }
                batch.commit().await()
            }
    }

    override suspend fun fetchIdentityKey(uid: String): ByteArray? = try {
        db.collection(Schema.KEYS).document(uid).get(Source.SERVER).await().getBlob("ik")?.toBytes()
    } catch (e: Exception) {
        null
    }

    override suspend fun compteSansCles(uid: String): Boolean = try {
        !db.collection(Schema.KEYS).document(uid).get(Source.SERVER).await().exists()
    } catch (e: Exception) {
        false
    }

    // ------------------------------------------------------------------ Demandes de contact

    override suspend fun sendContactRequest(toUid: String, envelope: ByteArray): Result<Unit> = runCatching {
        require(envelope.size in Schema.REQUEST_SIZES) { Tr.s(R.string.taille_demande_refusee) }
        val rid = Ids.random()
        val ref = db.collection(Schema.REQ).document(toUid).collection(Schema.ITEMS).document(rid)
        withQuota(Schema.Quota.request(toUid, rid)) { b ->
            b.set(
                ref,
                mapOf(
                    Schema.Item.ENV to Blob.fromBytes(envelope),
                    Schema.Item.AT to FieldValue.serverTimestamp(),
                    Schema.Item.EXP to exp24(),
                ),
            )
        }
    }

    override fun contactRequests(): Flow<List<InboxItem>> = callbackFlow {
        val uid = auth.currentUser?.uid
        if (uid == null) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }
        val registration = db.collection(Schema.REQ).document(uid).collection(Schema.ITEMS)
            .orderBy(Schema.Item.AT, com.google.firebase.firestore.Query.Direction.DESCENDING)
            .limit(Schema.REQUEST_LIST_LIMIT)
            .addSnapshotListener { snap, error ->
                if (error != null || snap == null) return@addSnapshotListener
                val now = System.currentTimeMillis()
                val items = snap.documents.mapNotNull { d ->
                    val env = d.getBlob(Schema.Item.ENV)?.toBytes() ?: return@mapNotNull null
                    InboxItem(
                        d.id, env, d.getTimestamp(Schema.Item.AT)?.toDate()?.time ?: now, Schema.State.SEALED,
                        qrToken = d.getString(QR_FIELD_TOKEN),
                    )
                }.filterNot { Expiry.isExpired(it.sentAt, now) }
                trySend(items)
            }
        awaitClose { registration.remove() }
    }

    override suspend fun deleteContactRequest(requestId: String): Result<Unit> = runCatching {
        db.collection(Schema.REQ).document(me()).collection(Schema.ITEMS).document(requestId).delete().await()
        Unit
    }

    // ------------------------------------------------------------------ QR à usage unique (SECURITE.md § 16)

    private fun qrSlotRef(uid: String, slot: Int): DocumentReference =
        db.collection(Schema.QR_TOKENS).document(uid).collection(Schema.QR_TOKEN_SLOTS).document(slot.toString())

    /** Principal : 0 ; appareil lié n° 2 : 1 ; n° 3 à 5 : 2 (deux téléphones du compte ne se révoquent pas). */
    override fun qrSlot(): Int = (deviceBox() - 1).coerceIn(0, 2)

    override suspend fun publishQrToken(slot: Int, tokenHash: String): Result<Long> = runCatching {
        require(slot in 0..2 && QR_HASH.matches(tokenHash))
        val expMs = System.currentTimeMillis() + QR_VALIDITY_MS
        // set : création, ou remplacement (= révocation) du jeton précédent de cet emplacement.
        withQuota(Schema.Quota.qrToken(me(), slot)) { b ->
            b.set(
                qrSlotRef(me(), slot),
                mapOf(
                    QR_FIELD_HASH to tokenHash,
                    Schema.Item.AT to FieldValue.serverTimestamp(),
                    Schema.Item.EXP to Timestamp(Date(expMs)),
                ),
            )
        }
        expMs
    }

    override fun watchQrToken(slot: Int, tokenHash: String): Flow<Boolean> = callbackFlow {
        val uid = auth.currentUser?.uid
        if (uid == null) {
            trySend(false)
            close()
            return@callbackFlow
        }
        val registration = qrSlotRef(uid, slot).addSnapshotListener { snap, error ->
            if (error != null || snap == null) return@addSnapshotListener
            // Consommé (supprimé par la demande), remplacé, ou purgé : le QR affiché ne vaut plus rien.
            trySend(snap.exists() && snap.getString(QR_FIELD_HASH) == tokenHash)
        }
        awaitClose { registration.remove() }
    }

    override suspend fun revokeQrToken(slot: Int, tokenHash: String): Result<Unit> = runCatching {
        val ref = qrSlotRef(me(), slot)
        val snap = ref.get(Source.SERVER).await()
        if (snap.exists() && snap.getString(QR_FIELD_HASH) == tokenHash) ref.delete().await()
        Unit
    }

    override suspend fun sendQrContactRequest(toUid: String, envelope: ByteArray, slot: Int, token: String): Result<Unit> = runCatching {
        require(envelope.size in Schema.REQUEST_SIZES) { Tr.s(R.string.taille_demande_refusee) }
        require(slot in 0..2 && QR_TOKEN.matches(token))
        val rid = java.security.MessageDigest.getInstance("SHA-256").digest(token.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val ref = db.collection(Schema.REQ).document(toUid).collection(Schema.ITEMS).document(rid)
        // Un seul lot : compteur, demande (identifiant = empreinte du jeton) et consommation du jeton.
        withQuota(Schema.Quota.request(toUid, rid)) { b ->
            b.set(
                ref,
                mapOf(
                    Schema.Item.ENV to Blob.fromBytes(envelope),
                    Schema.Item.AT to FieldValue.serverTimestamp(),
                    Schema.Item.EXP to exp24(),
                    QR_FIELD_TOKEN to token,
                    QR_FIELD_SLOT to slot.toString(),
                ),
            )
            b.delete(qrSlotRef(toUid, slot))
        }
    }

    private fun DocumentSnapshot.bytes(field: String): ByteArray =
        getBlob(field)?.toBytes() ?: throw IllegalStateException("champ $field manquant")

    // ------------------------------------------------------------------ Boîte aux lettres

    override suspend fun configureMailbox(accessKeyHash: ByteArray, readVisible: Boolean): Result<Unit> = runCatching {
        require(accessKeyHash.size == 32)
        val ref = db.collection(Schema.MAIL).document(me())
        val existing = ref.get().await()
        val keepAt = existing.exists() && existing.getBoolean("rv") == readVisible
        // Reprise idempotente : réglages déjà en ligne à l'identique => rien à écrire (ni unité de quota).
        if (keepAt && existing.getTimestamp("rvAt") != null &&
            existing.getBlob("akh")?.toBytes()?.contentEquals(accessKeyHash) == true
        ) return@runCatching
        val data = mapOf(
            "akh" to Blob.fromBytes(accessKeyHash),
            "rv" to readVisible,
            "rvAt" to (if (keepAt) existing.getTimestamp("rvAt") ?: FieldValue.serverTimestamp()
                       else FieldValue.serverTimestamp()),
        )
        // Toute écriture des réglages de boîte coûte une unité (règle mail : unite('a:' + uid)).
        withQuota(Schema.Quota.mailbox(me())) { b -> b.set(ref, data) }
        Unit
    }

    /**
     * Lot « avec une unité de quota » : le compteur rate/{moi} est réécrit EN ENTIER (ws, n, ds, dn, m)
     * avec l'étiquette exacte de l'objet payé, dans le MÊME WriteBatch que cet objet ([writes]).
     * Les règles vérifient l'état après le lot (getAfter). En cas de refus (course entre deux envois
     * ou décalage d'horloge sur la fenêtre), on relit le compteur et on retente une fois.
     */
    /** Boîte de CE téléphone : mail/{uid}/items (principal) ou dmail/{uid}/d{n} (appareil lié, docs/SECURITE.md § 13). */
    private fun myBox(uid: String): CollectionReference {
        val d = deviceBox()
        return if (d == 1) db.collection(Schema.MAIL).document(uid).collection(Schema.ITEMS)
        else db.collection("dmail").document(uid).collection("d$d")
    }

    internal suspend fun withQuota(label: String, chunks: Int = 0, writes: (WriteBatch) -> Unit) {
        try {
            commitWithQuota(label, chunks, writes)
        } catch (e: QuotaWait) {
            throw e
        } catch (e: Exception) {
            commitWithQuota(label, chunks, writes)
        }
    }

    override suspend fun unitesUtilisees(): UnitesUtilisees? = try {
        val s = db.collection(Schema.RATE).document(me()).get(Source.SERVER).await()
        val t = System.currentTimeMillis()
        fun compte(debut: String, champ: String, duree: Long): Long =
            s.getTimestamp(debut)?.takeIf { t < it.toDate().time + duree }?.let { s.getLong(champ) } ?: 0L
        UnitesUtilisees(compte("ws", "n", 10 * 60_000L), compte("ds", "dn", 24 * 3_600_000L))
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /** Quota de la fenêtre de 10 min (ou du jour) atteint : [waitMs] avant de pouvoir réécrire. */
    class QuotaWait(val waitMs: Long, val daily: Boolean, detail: String? = null) :
        IllegalStateException(detail ?: if (daily) Tr.s(R.string.quota_jour_atteint_600_envois) else Tr.s(R.string.quota_atteint_reprise_dans_quelques))

    /**
     * [chunks] > 0 : en-tête de pièce jointe, qui réserve ses morceaux dans la fenêtre de volume
     * (cs/cn : 768 morceaux de 256 Kio par 24 h) ; les morceaux eux-mêmes ne coûtent plus d'unité.
     * Les champs cs/cn, une fois présents, sont toujours recopiés (les règles refusent leur disparition).
     */
    private suspend fun commitWithQuota(label: String, chunks: Int, writes: (WriteBatch) -> Unit) {
        val rateRef: DocumentReference = db.collection(Schema.RATE).document(me())
        val snap = rateRef.get(Source.SERVER).await()
        val nowMs = System.currentTimeMillis()
        val batch = db.batch()
        if (!snap.exists()) {
            batch.set(
                rateRef,
                mapOf(
                    "ws" to FieldValue.serverTimestamp(), "n" to 1L,
                    "ds" to FieldValue.serverTimestamp(), "dn" to 1L,
                    "m" to label,
                ) + (if (chunks > 0) mapOf("cs" to FieldValue.serverTimestamp(), "cn" to chunks.toLong()) else emptyMap<String, Any>()),
            )
        } else {
            val ws = snap.getTimestamp("ws")
            val ds = snap.getTimestamp("ds")
            val n = snap.getLong("n") ?: 0L
            val dn = snap.getLong("dn") ?: 0L
            val resetW = ws == null || nowMs >= ws.toDate().time + 10 * 60_000L
            val resetD = ds == null || nowMs >= ds.toDate().time + 24 * 3_600_000L
            // Plafonds des règles (60 / 10 min, 600 / 24 h) : inutile d'envoyer un lot qui sera refusé.
            if (!resetD && dn >= DAY_MAX) throw QuotaWait(ds!!.toDate().time + 24 * 3_600_000L - nowMs, daily = true)
            if (!resetW && n >= WINDOW_MAX) throw QuotaWait(ws!!.toDate().time + 10 * 60_000L - nowMs, daily = false)
            val data = HashMap<String, Any>()
            data["ws"] = if (resetW) FieldValue.serverTimestamp() else (ws ?: FieldValue.serverTimestamp())
            data["n"] = if (resetW) 1L else n + 1
            data["ds"] = if (resetD) FieldValue.serverTimestamp() else (ds ?: FieldValue.serverTimestamp())
            data["dn"] = if (resetD) 1L else dn + 1
            data["m"] = label
            val cs = snap.getTimestamp("cs")
            val cn = snap.getLong("cn") ?: 0L
            if (cs != null || chunks > 0) {
                // Marge de 2 min : on ne rouvre la fenêtre que si le serveur la voit sûrement échue.
                val resetC = cs == null || nowMs >= cs.toDate().time + VOLUME_WINDOW_MS + 120_000L
                val stillOpen = cs != null && nowMs < cs.toDate().time + VOLUME_WINDOW_MS
                when {
                    chunks == 0 -> { data["cs"] = cs!!; data["cn"] = cn }
                    resetC -> { data["cs"] = FieldValue.serverTimestamp(); data["cn"] = chunks.toLong() }
                    stillOpen && cn + chunks <= VOLUME_MAX -> { data["cs"] = cs!!; data["cn"] = cn + chunks }
                    else -> throw QuotaWait(
                        cs!!.toDate().time + VOLUME_WINDOW_MS + 120_000L - nowMs, daily = true,
                        detail = Tr.s(R.string.volume_jour_atteint_192_mio),
                    )
                }
            }
            batch.set(rateRef, data)
        }
        writes(batch)
        batch.commit().await()
    }

    private fun exp24(): Timestamp = Timestamp(Date(System.currentTimeMillis() + 23L * 3_600_000 + 50 * 60_000))

    override suspend fun send(toUid: String, accessKey: ByteArray, envelope: ByteArray, retractHash: ByteArray): Result<String> = runCatching {
        require(envelope.size in Schema.ENVELOPE_SIZES) { Tr.s(R.string.taille_enveloppe_refusee) }
        require(accessKey.size == 32 && retractHash.size == 32)
        val mid = Ids.random()
        val ref = db.collection(Schema.MAIL).document(toUid).collection(Schema.ITEMS).document(mid)
        withQuota(Schema.Quota.message(toUid, mid)) { b ->
            b.set(
                ref,
                mapOf(
                    Schema.Item.ENV to Blob.fromBytes(envelope),
                    Schema.Item.ACCESS_KEY to Blob.fromBytes(accessKey),
                    Schema.Item.RETRACT_HASH to Blob.fromBytes(retractHash),
                    Schema.Item.AT to FieldValue.serverTimestamp(),
                    Schema.Item.EXP to exp24(),
                    Schema.Item.STATE to Schema.State.SEALED,
                ),
            )
        }
        mid
    }

    override fun inbox(): Flow<List<InboxItem>> = callbackFlow {
        var releve = false
        val uid = auth.currentUser?.uid
        if (uid == null) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }
        // Les plus RÉCENTS : sans tri, Firestore range par identifiant, que l'expéditeur choisit.
        val registration = myBox(uid)
            .orderBy(Schema.Item.AT, com.google.firebase.firestore.Query.Direction.DESCENDING)
            .limit(Schema.INBOX_LIMIT)
            .addSnapshotListener { snap, error ->
                if (error != null || snap == null) return@addSnapshotListener
                trySend(lireBoite(snap.documents))
                // Boîte pleine : le reste est relevé page par page, une fois.
                if (snap.size() >= Schema.INBOX_LIMIT && !releve) { releve = true; launch { runCatching { trySend(inboxServeur()) } } }
            }
        awaitClose { registration.remove() }
    }

    override suspend fun inboxServeur(): List<InboxItem> {
        val uid = auth.currentUser?.uid ?: return emptyList()
        val tout = ArrayList<InboxItem>()
        var q = myBox(uid).orderBy(Schema.Item.AT, com.google.firebase.firestore.Query.Direction.DESCENDING).limit(Schema.INBOX_LIMIT)
        repeat(PAGES_BOITE) {
            val docs = q.get(Source.SERVER).await().documents
            tout += lireBoite(docs)
            if (docs.size < Schema.INBOX_LIMIT) return tout
            q = q.startAfter(docs.last())
        }
        return tout
    }

    private fun lireBoite(docs: List<com.google.firebase.firestore.DocumentSnapshot>): List<InboxItem> {
        val now = System.currentTimeMillis()
        return docs.mapNotNull { d ->
            val env = d.getBlob(Schema.Item.ENV)?.toBytes() ?: return@mapNotNull null
            InboxItem(
                id = d.id,
                envelope = env,
                sentAt = d.getTimestamp(Schema.Item.AT)?.toDate()?.time ?: now,
                state = d.getString(Schema.Item.STATE) ?: Schema.State.SEALED,
            )
        }.filterNot { Expiry.isExpired(it.sentAt, now) } // expiré, en attente de purge
    }

    private fun item(uid: String, mid: String) =
        db.collection(Schema.MAIL).document(uid).collection(Schema.ITEMS).document(mid)

    override suspend fun markOpened(messageId: String): Result<Unit> = runCatching {
        myBox(me()).document(messageId).update(Schema.Item.STATE, Schema.State.OPENED).await()
        Unit
    }

    override suspend fun requestRetraction(toUid: String, messageId: String, retractSecret: ByteArray): Result<Unit> = runCatching {
        require(retractSecret.size == 32)
        item(toUid, messageId).update(
            mapOf(
                Schema.Item.STATE to Schema.State.RETRACT_REQUESTED,
                Schema.Item.RETRACT_SECRET to Blob.fromBytes(retractSecret),
                Schema.Item.ENV to Blob.fromBytes(ByteArray(0)),
            ),
        ).await()
        Unit
    }

    override suspend fun answerRetraction(messageId: String, accepted: Boolean, signature: ByteArray): Result<Unit> = runCatching {
        require(signature.size == 64)
        myBox(me()).document(messageId).update(
            mapOf(
                Schema.Item.STATE to (if (accepted) Schema.State.RETRACTED else Schema.State.RETRACT_REFUSED),
                Schema.Item.ACK to Blob.fromBytes(signature),
            ),
        ).await()
        Unit
    }

    override suspend fun deleteFromInbox(messageId: String): Result<Unit> = runCatching {
        myBox(me()).document(messageId).delete().await()
        Unit
    }

    override fun watchSent(toUid: String, messageId: String): Flow<SentState?> = callbackFlow {
        val registration = item(toUid, messageId).addSnapshotListener { snap, error ->
            if (error != null) {
                // Refus après 24 h ou document purgé : plus rien à suivre.
                trySend(null)
                return@addSnapshotListener
            }
            if (snap == null || !snap.exists()) {
                trySend(null)
            } else {
                trySend(SentState(snap.getString(Schema.Item.STATE) ?: Schema.State.SEALED, snap.getBlob(Schema.Item.ACK)?.toBytes()))
            }
        }
        awaitClose { registration.remove() }
    }

    // ------------------------------------------------------------------ Blobs (morceaux de 256 Kio)

    override suspend fun uploadBlob(ciphertext: ByteArray, onProgress: (Int, Int) -> Unit, readers: List<String>): Result<String> = runCatching {
        val readerUids = readers.distinct()
        require(readerUids.size in 1..MAX_READERS) { "Destinataires de la pièce jointe : 1 à $MAX_READERS" }
        // En-tête de longueur (4 octets) + données, complété à un multiple de 256 Kio.
        val framed = ByteArray(4 + ciphertext.size)
        framed[0] = (ciphertext.size ushr 24).toByte()
        framed[1] = (ciphertext.size ushr 16).toByte()
        framed[2] = (ciphertext.size ushr 8).toByte()
        framed[3] = ciphertext.size.toByte()
        ciphertext.copyInto(framed, 4)
        val n = (framed.size + Schema.CHUNK_SIZE - 1) / Schema.CHUNK_SIZE
        require(n in 1..Schema.MAX_CHUNKS) { Tr.s(R.string.fichier_trop_gros_16_mio_2) }
        val bid = Ids.random()
        val head = db.collection(Schema.BLOBS).document(bid)
        val exp = exp24()
        pacedQuota(n, 0, onProgress) {
            withQuota(Schema.Quota.blob(bid), chunks = n) { b ->
                // r : lecteurs déclarés (empreintes salées par bid) ; seuls eux et moi lisent les morceaux.
                val r = readerUids.map { Blob.fromBytes(Schema.blobReader(it, bid)) }
                b.set(head, mapOf("o" to me(), "n" to n.toLong(), "r" to r, "at" to FieldValue.serverTimestamp(), "exp" to exp))
            }
        }
        // Noté dès l'en-tête créé : même un envoi interrompu sera purgé (morceaux absents : suppression permise).
        runCatching { ledger.addBlob(bid, n, exp.toDate().time) }
        for (i in 0 until n) {
            val chunk = ByteArray(Schema.CHUNK_SIZE)
            val from = i * Schema.CHUNK_SIZE
            val to = minOf(framed.size, from + Schema.CHUNK_SIZE)
            framed.copyInto(chunk, 0, from, to)
            val cref = head.collection(Schema.CHUNKS).document(i.toString())
            // Morceau gratuit : déjà réservé par l'en-tête (règle blobs/{bid}/c/{i}).
            val data = mapOf("d" to Blob.fromBytes(chunk), "at" to FieldValue.serverTimestamp(), "exp" to exp)
            try {
                cref.set(data).await()
            } catch (e: Exception) {
                // Morceaux immuables : si la première écriture est passée (accusé perdu), une 2e serait refusée.
                val already = runCatching { cref.get(Source.SERVER).await().exists() }.getOrDefault(false)
                if (!already) cref.set(data).await()
            }
            chunk.fill(0)
            onProgress(i + 1, n)
        }
        bid
    }

    /**
     * Une pièce jointe coûte 1 unité (l'en-tête) et réserve ses morceaux dans la fenêtre de volume.
     * Si la fenêtre de 10 min est pleine, on attend qu'elle se renouvelle (au plus 11 min, signalé par
     * onProgress(-1, n)) puis on reprend. Les plafonds journaliers (unités ou volume) arrêtent l'envoi.
     */
    private suspend fun pacedQuota(n: Int, done: Int, onProgress: (Int, Int) -> Unit, block: suspend () -> Unit) {
        repeat(3) {
            try {
                block()
                return
            } catch (e: QuotaWait) {
                if (e.daily) throw e
                onProgress(-1, n)
                delay(e.waitMs.coerceIn(1_000L, 11 * 60_000L) + 3_000L)
                onProgress(done, n)
            }
        }
        block()
    }

    override suspend fun downloadBlob(blobId: String): Result<ByteArray> = runCatching {
        // L'en-tête (o = expéditeur) n'est lisible que par son propriétaire (audit X18) : le nombre de
        // morceaux se déduit du préfixe de longueur (4 octets) du morceau 0.
        suspend fun chunk(i: Int): ByteArray {
            val c = db.collection(Schema.BLOBS).document(blobId).collection(Schema.CHUNKS).document(i.toString()).get().await()
            if (!c.exists()) throw NoSuchElementException(Tr.s(R.string.blob_efface))
            return c.getBlob("d")?.toBytes() ?: throw NoSuchElementException("Morceau manquant")
        }
        val first = chunk(0)
        val len0 = ((first[0].toInt() and 0xFF) shl 24) or ((first[1].toInt() and 0xFF) shl 16) or
            ((first[2].toInt() and 0xFF) shl 8) or (first[3].toInt() and 0xFF)
        val n = (4L + len0 + Schema.CHUNK_SIZE - 1) / Schema.CHUNK_SIZE
        require(len0 >= 0 && n in 1..Schema.MAX_CHUNKS.toLong()) { "Blob corrompu" }
        val all = ByteArray(n.toInt() * Schema.CHUNK_SIZE)
        first.copyInto(all, 0)
        for (i in 1 until n.toInt()) chunk(i).copyInto(all, i * Schema.CHUNK_SIZE)
        val len = ((all[0].toInt() and 0xFF) shl 24) or ((all[1].toInt() and 0xFF) shl 16) or
            ((all[2].toInt() and 0xFF) shl 8) or (all[3].toInt() and 0xFF)
        require(len in 0..(all.size - 4)) { "Blob corrompu" }
        all.copyOfRange(4, 4 + len)
    }

    // ------------------------------------------------------------------ Partage, signalement

    override suspend fun publishGrant(grant: ShareGrant): Result<Unit> = runCatching {
        require(Ids.isValid(grant.grantId))
        val ref = db.collection(Schema.GRANTS).document(grant.grantId)
        val grantExp = Timestamp(Date(System.currentTimeMillis() + ShareGrant.VALIDITY_MS - 30_000))
        withQuota(Schema.Quota.grant(grant.grantId)) { b ->
            b.set(
                ref,
                mapOf(
                    "a" to grant.authorUid,
                    "b" to grant.requesterUid,
                    "c" to grant.recipientUid,
                    "fp" to Blob.fromBytes(grant.contentHash),
                    "sig" to Blob.fromBytes(grant.signature),
                    "at" to FieldValue.serverTimestamp(),
                    "exp" to grantExp,
                    "u" to false,
                ),
            )
        }
        runCatching { ledger.addGrant(grant.grantId, grantExp.toDate().time) }
        Unit
    }

    override suspend fun addBlobReader(blobId: String, uid: String): Result<Unit> = runCatching {
        val head = db.collection(Schema.BLOBS).document(blobId)
        val snap = head.get(Source.SERVER).await()
        if (!snap.exists()) throw NoSuchElementException(Tr.s(R.string.blob_efface))
        val current = (snap.get("r") as? List<*>)?.filterIsInstance<Blob>() ?: emptyList()
        val add = Blob.fromBytes(Schema.blobReader(uid, blobId))
        if (current.any { it.toBytes().contentEquals(add.toBytes()) }) return@runCatching
        require(current.size < MAX_READERS) { "Destinataires de la pièce jointe : $MAX_READERS au plus" }
        withQuota(Schema.Quota.blobReaders(blobId)) { b -> b.update(head, "r", current + add) }
    }

    override suspend fun consumeGrant(grantId: String, messageId: String): Result<Unit> = runCatching {
        // mh = SHA-256(mid) : l'auteur, qui lit l'autorisation, n'apprend pas l'identifiant (audit X07).
        db.collection(Schema.GRANTS).document(grantId)
            .update(mapOf("u" to true, "mh" to Blob.fromBytes(Schema.grantMessageHash(messageId)))).await()
        // Le bénéficiaire peut aussi la supprimer (règle grants : a ou b) une fois expirée.
        runCatching { ledger.addGrant(grantId, System.currentTimeMillis() + ShareGrant.VALIDITY_MS) }
        Unit
    }

    /**
     * Signalement (section « appareils et modération » des règles) : 1 unité de quota ET le plafond
     * rcap/{moi} (10 par 24 h) dans le même lot. [evidence] : preuves rescellées pour la clé de
     * modération (moderation/EvidenceSealer : « TSV1 » ‖ k ‖ …), k = octets 4 à 12.
     */
    override suspend fun report(targetUid: String, reason: String, evidence: ByteArray?): Result<Unit> = runCatching {
        require(reason in Schema.REPORT_REASONS)
        val rid = Ids.random()
        val ref = db.collection(Schema.REPORTS).document(rid)
        val data = hashMapOf<String, Any>(
            "by" to me(), "t" to targetUid, "r" to reason, "at" to FieldValue.serverTimestamp(),
        )
        if (evidence != null) {
            require(evidence.size in EvidenceSealer.SIZES) { Tr.s(R.string.preuves_taille_refusee) }
            data["ev"] = Blob.fromBytes(evidence)
            data["k"] = Blob.fromBytes(evidence.copyOfRange(4, 12))
        }
        val capRef = db.collection("rcap").document(me())
        val cap = capRef.get(Source.SERVER).await()
        val label = Schema.Quota.report(rid)
        val capData = HashMap<String, Any>()
        val ds = cap.getTimestamp("ds")
        val dn = cap.getLong("dn") ?: 0L
        val reset = !cap.exists() || ds == null || System.currentTimeMillis() >= ds.toDate().time + 24 * 3_600_000L
        if (!reset && dn >= REPORTS_PER_DAY) throw IllegalStateException(Tr.s(R.string.plafond_atteint_10_signalements_par))
        capData["ds"] = if (reset) FieldValue.serverTimestamp() else ds!!
        capData["dn"] = if (reset) 1L else dn + 1
        capData["m"] = label
        withQuota(label) { b ->
            b.set(ref, data)
            b.set(capRef, capData)
        }
    }

    // ------------------------------------------------------------------ Suppression du compte

    override fun signInProvider(): String? {
        val user = auth.currentUser ?: return null
        val ids = user.providerData.map { it.providerId }
        return when {
            GoogleAuthProvider.PROVIDER_ID in ids -> GoogleAuthProvider.PROVIDER_ID
            EmailAuthProvider.PROVIDER_ID in ids -> EmailAuthProvider.PROVIDER_ID
            else -> ids.firstOrNull { it != "firebase" }
        }
    }

    override suspend fun reauthenticatePassword(password: String): Result<Unit> = runCatching {
        val user = auth.currentUser ?: throw IllegalStateException(Tr.s(R.string.non_connecte))
        val email = user.email ?: throw IllegalStateException(Tr.s(R.string.adresse_e_mail_inconnue))
        try {
            user.reauthenticate(EmailAuthProvider.getCredential(email, password)).await()
        } catch (e: Exception) {
            throw IllegalStateException(FirebaseErrors.french(e))
        }
        Unit
    }

    override suspend fun reauthenticateGoogle(idToken: String): Result<Unit> = runCatching {
        val user = auth.currentUser ?: throw IllegalStateException(Tr.s(R.string.non_connecte))
        try {
            user.reauthenticate(GoogleAuthProvider.getCredential(idToken, null)).await()
        } catch (e: Exception) {
            throw IllegalStateException(FirebaseErrors.french(e))
        }
        Unit
    }

    /**
     * Ordre choisi pour rester conforme aux règles à chaque étape :
     *  1) sous-collections listables par le titulaire (boîte, demandes, prékeys) ;
     *  2) pièces jointes (morceaux + en-tête dans le même lot) et autorisations notées dans le registre ;
     *  3) profil + pseudo (même lot), clés, réglages de boîte ;
     *  4) compteurs anti-abus : étiquette vidée, puis suppression s'ils sont neutres (sinon les règles refusent :
     *     ils restent, nombres et dates seulement, jusqu'au nettoyage quotidien).
     * Les messages déposés chez d'autres ne sont pas à nous : leurs destinataires les purgent (24 h).
     */
    override suspend fun deleteAccountData(): Result<AccountDeletionReport> = runCatching {
        val uid = me()
        // Jetons de notification (réveils FCM, functions/) : plus aucun réveil vers ce compte.
        runCatching { PushTokens(this).removeAll() }
        val inbox = deleteAllListed(db.collection(Schema.MAIL).document(uid).collection(Schema.ITEMS), Schema.INBOX_LIMIT)
        val requests = deleteAllListed(db.collection(Schema.REQ).document(uid).collection(Schema.ITEMS), Schema.REQUEST_LIST_LIMIT)
        val keyRef = db.collection(Schema.KEYS).document(uid)
        // Prékeys : la règle ne permet de lister qu'un document à la fois (anti-énumération).
        val prekeys = deleteOneByOne(keyRef.collection(Schema.OTPK)) + deleteOneByOne(keyRef.collection(Schema.OTPQ))
        // Appareils liés (docs/SECURITE.md § 13) : boîtes d2 à d5, paquets de clés, liste signée, liaison en cours.
        var deviceItems = 0
        for (d in 2..5) {
            deviceItems += deleteAllListed(db.collection("dmail").document(uid).collection("d$d"), Schema.INBOX_LIMIT)
            runCatching { keyRef.collection("dev").document(d.toString()).delete().await() }
        }
        runCatching { FirebaseDeviceTransport.deleteDeviceList(db, uid) }
        runCatching { db.collection("links").document(uid).delete().await() }
        for (slot in 0..2) runCatching { qrSlotRef(uid, slot).delete().await() }

        var blobs = 0
        for (e in ledger.due(PurgeLedger.Kind.BLOB, Long.MAX_VALUE, 0L)) {
            try {
                val batch = db.batch()
                PurgeLedger.blobPaths(e.id, e.chunks).forEach { batch.delete(db.document(it)) }
                batch.commit().await()
                blobs++
            } catch (_: Exception) {
                // déjà effacé (refus des règles) : rien d'autre à faire
            }
            ledger.done(e)
        }
        var grants = 0
        for (e in ledger.due(PurgeLedger.Kind.GRANT, Long.MAX_VALUE, 0L)) {
            if (runCatching { db.collection(Schema.GRANTS).document(e.id).delete().await() }.isSuccess) grants++
            ledger.done(e)
        }

        val profile = db.collection(Schema.USERS).document(uid).get(Source.SERVER).await()
        val sauvegarde = FirebaseSauvegarde.aSupprimer(db, uid)
        val batch = db.batch()
        // Sauvegarde chiffrée : les règles n'acceptent sa suppression qu'avec celle du profil, dans le même lot.
        sauvegarde?.let { batch.delete(it) }
        if (profile.exists()) {
            batch.delete(profile.reference)
            profile.getString("handle")?.let { h -> batch.delete(db.collection(Schema.HANDLES).document(h)) }
        }
        batch.delete(keyRef)
        batch.delete(db.collection(Schema.MAIL).document(uid))
        batch.commit().await()

        // Compteurs anti-abus (rate, fcap, rcap) : supprimés seulement s'ils sont neutres (fenêtres échues), sinon les
        // règles refusent et ils restent. Leur étiquette, qui peut nommer un destinataire, est donc vidée d'abord.
        suspend fun retirer(ref: DocumentReference, etiquette: Boolean): Boolean = Compteurs.retirer(
            existe = { ref.get(Source.SERVER).await().exists() },
            vider = { if (etiquette) ref.update("m", "").await() },
            supprimer = { ref.delete().await() },
        )
        retirer(FirebaseFrappe.compteur(db, uid), etiquette = true)
        val counterDeleted = listOf(
            retirer(db.collection(Schema.RATE).document(uid), etiquette = true),
            // « r:<identifiant aléatoire du signalement> » : ne nomme personne, et les règles n'y touchent pas.
            retirer(db.collection("rcap").document(uid), etiquette = false),
        ).all { it }
        AccountDeletionReport(inbox + deviceItems, requests, prekeys, blobs, grants, counterDeleted)
    }

    override suspend fun deleteAuthAccount(): Result<Unit> = runCatching {
        val user = auth.currentUser ?: return@runCatching
        try {
            user.delete().await()
        } catch (e: Exception) {
            throw IllegalStateException(FirebaseErrors.french(e))
        }
        Unit
    }

    /** Supprime tous les documents d'une collection listable par le titulaire, page après page. */
    private suspend fun deleteAllListed(col: CollectionReference, pageLimit: Long): Int {
        var total = 0
        repeat(MAX_DELETE_PAGES) {
            val docs = col.limit(pageLimit).get(Source.SERVER).await().documents
            if (docs.isEmpty()) return total
            PurgeLedger.batches(docs.map { it.reference }).forEach { part ->
                val b = db.batch()
                part.forEach { b.delete(it) }
                b.commit().await()
            }
            total += docs.size
        }
        return total
    }

    /** Prékeys : liste limitée à 1 par les règles, donc un document à la fois (1000 au plus). */
    private suspend fun deleteOneByOne(col: CollectionReference): Int {
        var total = 0
        while (total <= Schema.ONE_TIME_MAX_ID) {
            val doc = col.limit(1).get(Source.SERVER).await().documents.firstOrNull() ?: break
            doc.reference.delete().await()
            total++
        }
        return total
    }

    // ------------------------------------------------------------------ Purge (sans TTL)

    /**
     * Purge physique des documents expirés dont ce compte est propriétaire (firestore.rules) :
     *  1) mail/{moi}/items : liste permise au propriétaire (limite 200) → requête `at` < maintenant − 24 h ;
     *  2) req/{moi}/items : idem (limite 50) ;
     *  3) blobs/{bid} + c/{i} dont je suis `o` : non listables → identifiants notés à l'envoi,
     *     morceaux et en-tête supprimés dans le MÊME lot (la règle des morceaux lit l'en-tête avant le lot) ;
     *  4) grants/{gid} dont je suis `a` ou `b` : non listables → identifiants notés.
     * Rien d'autre n'est tenté (messages envoyés chez autrui : c'est au destinataire de purger).
     */
    override suspend fun purgeServer(minIntervalMs: Long): PurgeReport {
        val uid = auth.currentUser?.uid ?: return PurgeReport()
        val now = System.currentTimeMillis()
        if (!ledger.tryStart(now, minIntervalMs)) return PurgeReport()
        val cutoff = Timestamp(Date(PurgeLedger.inboxCutoffMs(now)))
        val inbox = runCatching {
            purgeOlderThan(myBox(uid), cutoff, Schema.INBOX_LIMIT)
        }.getOrDefault(0)
        val requests = runCatching {
            purgeOlderThan(db.collection(Schema.REQ).document(uid).collection(Schema.ITEMS), cutoff, Schema.REQUEST_LIST_LIMIT)
        }.getOrDefault(0)

        var blobs = 0
        for (e in ledger.due(PurgeLedger.Kind.BLOB, now)) {
            try {
                val batch = db.batch()
                PurgeLedger.blobPaths(e.id, e.chunks).forEach { batch.delete(db.document(it)) }
                batch.commit().await()
                ledger.done(e)
                blobs++
            } catch (ex: Exception) {
                onPurgeFailure(e, ex)
            }
        }
        var grants = 0
        for (e in ledger.due(PurgeLedger.Kind.GRANT, now)) {
            try {
                db.collection(Schema.GRANTS).document(e.id).delete().await()
                ledger.done(e)
                grants++
            } catch (ex: Exception) {
                onPurgeFailure(e, ex)
            }
        }
        return PurgeReport(inbox = inbox, requests = requests, blobs = blobs, grants = grants)
    }

    /** Supprime par lots (≤ 500) les documents de [col] envoyés avant [cutoff] ; pages de [pageLimit]. */
    private suspend fun purgeOlderThan(col: CollectionReference, cutoff: Timestamp, pageLimit: Long): Int {
        var total = 0
        repeat(MAX_PURGE_PAGES) {
            val docs = col.whereLessThan(Schema.Item.AT, cutoff).limit(pageLimit).get().await().documents
            if (docs.isEmpty()) return total
            PurgeLedger.batches(docs.map { it.reference }).forEach { part ->
                val batch = db.batch()
                part.forEach { batch.delete(it) }
                batch.commit().await()
            }
            total += docs.size
            if (docs.size < pageLimit) return total
        }
        return total
    }

    /** Refus des règles alors qu'on est propriétaire = document déjà effacé : on oublie l'entrée. */
    private fun onPurgeFailure(e: PurgeLedger.Entry, ex: Exception) {
        if (ex is FirebaseFirestoreException && ex.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
            ledger.done(e)
        } else {
            ledger.failed(e)
        }
    }

    private companion object {
        /** Délai maximal d'un appel Firebase Auth (connexion, vérification de l'e-mail). */
        const val AUTH_TIMEOUT_MS = 30_000L
        /** Relève complète : 2 000 éléments de moins de 24 h au plus. */
        const val PAGES_BOITE = 10
        const val MAX_PURGE_PAGES = 10
        const val MAX_DELETE_PAGES = 50
        const val WINDOW_MAX = UnitesUtilisees.MAX_10_MIN
        const val DAY_MAX = UnitesUtilisees.MAX_JOUR
        /** Volume des pièces jointes (règles : cs/cn) : 768 morceaux de 256 Kio par 24 h. */
        const val VOLUME_MAX = 768L
        const val VOLUME_WINDOW_MS = 24L * 3_600_000L
        /** Plafond des signalements (règle rcap/{uid}). */
        const val REPORTS_PER_DAY = 10L
        /** Lecteurs déclarés d'une pièce jointe (règle blobs : lecteurs, 12 au plus). */
        const val MAX_READERS = Schema.MAX_BLOB_READERS
        /** QR à usage unique (règles qrt/{uid}/t/{s} et demandeQr) : champs, formes, durée. */
        const val QR_FIELD_HASH = "h"
        const val QR_FIELD_TOKEN = "q"
        const val QR_FIELD_SLOT = "s"
        const val QR_VALIDITY_MS = 5L * 60_000L
        val QR_HASH = Regex("^[0-9a-f]{64}$")
        val QR_TOKEN = Regex("^[A-Za-z0-9_-]{22}$")
    }
}
