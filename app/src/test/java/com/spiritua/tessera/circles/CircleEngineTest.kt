package com.spiritua.tessera.circles

import android.app.Application
import com.spiritua.tessera.crypto.CryptoEngine
import com.spiritua.tessera.data.Kind
import com.spiritua.tessera.data.ModifEnAttente
import com.spiritua.tessera.data.VaultRepository
import com.spiritua.tessera.domain.ReadMode
import com.spiritua.tessera.messaging.Autocollants
import com.spiritua.tessera.messaging.ContenuTexte
import com.spiritua.tessera.messaging.Fonctions
import com.spiritua.tessera.messaging.MessageService
import com.spiritua.tessera.security.AccountStore
import com.spiritua.tessera.security.EncryptedFileStore
import com.spiritua.tessera.transport.Ids
import com.spiritua.tessera.transport.LocalDemoTransport
import com.spiritua.tessera.transport.Transport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/**
 * Trois vrais [CircleEngine] reliés par un faux serveur : seule la cryptographie Signal est simulée
 * (enveloppe liée à la clé du destinataire, signature = SHA-512(clé ‖ message)).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class CircleEngineTest {
    private val cid = "C".repeat(22)
    private val scope = CoroutineScope(Dispatchers.Default + Job())
    private val dir = Files.createTempDirectory("moteur").toFile()

    private val keys = listOf(ALICE, BOB, CAROL).associateWith { ik(it) }
    private val circle = MutableStateFlow<ServerCircle?>(ServerCircle(cid, ALICE, listOf(ALICE, BOB, CAROL), emptyList()))
    private val msgs = MutableStateFlow<List<ServerCircleMsg>>(emptyList())
    private val blobs = ConcurrentHashMap<String, Pair<ByteArray, List<String>>>()
    @Volatile private var onUpload: () -> Unit = {}

    /** Départ demandé par chaque écoute des messages. */
    private val departs = java.util.concurrent.CopyOnWriteArrayList<Pair<String, Long>>()

    @After fun stop() = scope.cancel()

    private fun ik(uid: String) = MessageDigest.getInstance("SHA-256").digest(uid.toByteArray()) + byteArrayOf(5)
    private fun sign(k: ByteArray, m: ByteArray): ByteArray = MessageDigest.getInstance("SHA-512").digest(k + m)

    private inner class FakeCrypto(uid: String) : CryptoEngine {
        val mine = ik(uid)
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
        override fun sign(message: ByteArray) = sign(mine, message)
        override fun verify(identityKey: ByteArray, message: ByteArray, signature: ByteArray) = sign(identityKey, message).contentEquals(signature)
        override fun peerIdentity(peerId: String): ByteArray? = keys[peerId]
        override fun peerIdentityChanged(peerId: String) = false
        override fun trustPeerIdentity(peerId: String, identityKey: ByteArray) = Unit
        override fun preKeyMessageIdentity(body: ByteArray) = ByteArray(33)
        override fun safetyNumber(myId: String, peerId: String, peerIdentityKey: ByteArray) = ""
        override fun wipe() = Unit
    }

    /** Pièces jointes : lecteurs déclarés appliqués comme dans les règles. */
    private inner class FakeTransport(private val uid: String) : Transport by LocalDemoTransport() {
        override suspend fun uploadBlob(ciphertext: ByteArray, onProgress: (Int, Int) -> Unit, readers: List<String>): Result<String> {
            val bid = Ids.random()
            blobs[bid] = ciphertext to readers
            onUpload()
            return Result.success(bid)
        }
        override suspend fun downloadBlob(blobId: String): Result<ByteArray> = runCatching {
            val (ct, readers) = blobs.getValue(blobId)
            check(uid in readers) { "refusé" }
            ct
        }
    }

    private inner class FakeBackend(private val uid: String) : CircleBackend {
        override fun me() = uid
        override suspend fun fetchCircle(cid: String) = Result.success(circle.value)
        override fun watchCircle(cid: String): Flow<ServerCircle?> = circle
        override fun messages(cid: String, depuis: Long): Flow<List<ServerCircleMsg>> {
            departs += uid to depuis
            return msgs.map { l -> l.filter { it.at > depuis } }
        }
        override suspend fun postMessage(cid: String, mid: String, env: ByteArray, order: List<String>, slot: Int) = runCatching {
            check(order == circle.value!!.members && env.size == slot * order.size) { "règles" }
            synchronized(msgs) {
                // Horloge du serveur en avance d'une minute sur les téléphones, strictement croissante.
                val at = maxOf(System.currentTimeMillis() + SKEW, (msgs.value.lastOrNull()?.at ?: 0L) + 1)
                msgs.value = msgs.value + ServerCircleMsg(mid, env, order, slot, at)
            }
        }
        override suspend fun createCircle(cid: String, invited: List<String>) = Result.success(Unit)
        override suspend fun acceptInvite(cid: String) = Result.success(Unit)
        override suspend fun declineInvite(cid: String) = Result.success(Unit)
        override suspend fun leave(cid: String, newOwner: String?) = Result.success(Unit)
        override suspend fun invite(cid: String, invited: List<String>) = Result.success(Unit)
        override suspend fun exclude(cid: String, uid: String) = Result.success(Unit)
        override suspend fun dissolve(cid: String) = Result.success(Unit)
        override suspend fun purgeMessages(cid: String) = 0
        override suspend fun createVault(vid: String, members: List<String>, k: Int, env: ByteArray) = Result.success(Unit)
        override suspend fun fetchVault(vid: String): ServerVault? = null
        override suspend fun deleteVault(vid: String) = Result.success(Unit)
        override suspend fun requestOpening(vid: String, oid: String) = Result.success(0L)
        override suspend fun openingBy(vid: String, oid: String): Pair<String, Long>? = null
        override suspend fun postPart(vid: String, oid: String, env: ByteArray) = Result.success(Unit)
        override fun parts(vid: String, oid: String): Flow<List<Pair<String, ByteArray>>> = emptyFlow()
        override suspend fun closeOpening(vid: String, oid: String, partUids: List<String>) = Unit
        override suspend fun sendForwarded(toUid: String, accessKey: ByteArray, envelope: ByteArray, retractHash: ByteArray, grantId: String) = Result.success("")
        override suspend fun fetchGrant(grantId: String): ServerGrant? = null
    }

    private fun file(name: String) = EncryptedFileStore(dir.resolve(name), name, null, NoHardware)

    private fun phone(uid: String): CircleEngine {
        val account = AccountStore(file("compte-$uid"))
        account.update { it.copy(uid = uid, handle = HANDLES.getValue(uid), animal = ANIMALS[uid].orEmpty()) }
        val crypto = FakeCrypto(uid)
        val transport = FakeTransport(uid)
        val direct = Direct(crypto, MessageService(crypto, transport, { uid }), { error("inutile ici") }, VaultRepository(file("coffre-$uid")), account)
        val store = CircleStore(file("cercles-$uid"))
        val roster = CircleRoster.encode(cid, ALICE, 1, 1, keys, emptyMap())
        val b64 = Base64.getEncoder()
        store.upsertCircle(
            Circle(
                cid, "Amis", ALICE, circle.value!!.members,
                roster = keys.mapValues { (u, k) -> CircleMember(u, HANDLES.getValue(u), b64.encodeToString(k)) },
                sr = b64.encodeToString(roster), ss = b64.encodeToString(sign(ik(ALICE), CircleRoster.signedMessage(roster))), sv = 1,
            ),
        )
        return CircleEngine(direct, store, transport, FakeBackend(uid)).also { e -> scope.launch { e.run() } }
    }

    private suspend fun until(what: String, cond: () -> Boolean) {
        try {
            withTimeout(20_000) { while (!cond()) delay(20) }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            throw AssertionError("délai dépassé : $what")
        }
    }

    private fun CircleEngine.last(kind: String) = store.messages.value.lastOrNull { it.info.kind == kind }

    @Test fun mediaIsEncryptedOnceForSignedMembersOnly() = runBlocking {
        val a = phone(ALICE); val b = phone(BOB); val c = phone(CAROL)
        // Le serveur ajoute un membre fantôme, absent de la composition signée.
        circle.value = circle.value!!.copy(members = listOf(ALICE, BOB, GHOST, CAROL))
        val photo = ByteArray(5_000) { it.toByte() }
        b.sendMedia(cid, Kind.IMAGE, photo, "image/jpeg", "plage.jpg", ReadMode.ECLAIR).getOrThrow()
        val (ct, readers) = blobs.values.single()
        assertEquals("un seul dépôt, membres signés sans l'expéditeur", setOf(ALICE, CAROL), readers.toSet())
        assertFalse(String(ct, Charsets.ISO_8859_1).contains(String(photo.copyOf(64), Charsets.ISO_8859_1)))
        for (e in listOf(a, c)) {
            until("photo reçue") { e.last("image") != null }
            val m = e.last("image")!!
            assertEquals(BOB, m.from)
            assertEquals("plage.jpg", m.info.fileName)
            assertEquals(ReadMode.ECLAIR.name, m.info.mode)
            assertArrayEquals(photo, e.openMedia(m.id).getOrThrow())
        }
        // L'exemplaire du fantôme est de l'aléa : il ne commence pas par une clé de destinataire connue.
        val doc = msgs.value.single()
        val slot = GroupEnvelope.slotFor(doc.env, doc.order, doc.slot, GHOST)!!
        assertTrue(keys.values.none { it.contentEquals(slot.copyOf(33)) })
    }

    @Test fun compositionChangeDuringUploadStopsTheMessage() = runBlocking {
        val b = phone(BOB)
        onUpload = { circle.value = circle.value!!.copy(members = listOf(ALICE, BOB)) }
        assertTrue(b.sendMedia(cid, Kind.FILE, ByteArray(10), null, "x.txt", ReadMode.MURMURE).isFailure)
        assertTrue("rien n'est déposé dans le Cercle", msgs.value.isEmpty())
        assertTrue(b.store.messages.value.none { it.info.isMedia })
    }

    @Test fun readModeAndProfilePictureTravelSealed() = runBlocking {
        val a = phone(ALICE); val b = phone(BOB); val c = phone(CAROL)
        b.sendText(cid, "une seule fois", ReadMode.ECLAIR).getOrThrow()
        for (e in listOf(a, c)) {
            until("texte reçu") { e.last("text") != null }
            assertEquals(ReadMode.ECLAIR, e.last("text")!!.mode)
            assertTrue(e.last("text")!!.awaits(e.store.circle(cid)!!.members.first { it != BOB }))
            assertEquals("image de profil de l'expéditeur", "tigre-sport", e.store.circle(cid)!!.roster[BOB]!!.animal)
            assertTrue("clé signée gardée", e.store.circle(cid)!!.roster[BOB]!!.ik.isNotBlank())
        }
        // Code malformé (ancien client modifié) : ignoré.
        a.sendText(cid, "bonjour").getOrThrow()
        until("texte d'Alice reçu") { c.store.messages.value.any { it.from == ALICE } }
        assertEquals("", c.store.circle(cid)!!.roster[ALICE]!!.animal)
        assertEquals(ReadMode.MURMURE, c.store.messages.value.first { it.from == ALICE }.mode)
    }

    /** Partage depuis une autre appli : le mode choisi vaut aussi pour un texte envoyé à un Cercle. */
    @Test fun sharedTextKeepsItsReadMode() = runBlocking {
        val a = phone(ALICE); val b = phone(BOB)
        val envoi = com.spiritua.tessera.partage.EnvoiLuzelle({ error("inutile ici") }, { a })
        envoi.texte(com.spiritua.tessera.partage.Destination.Cercle(cid), "une seule fois", ReadMode.ECLAIR)
        until("texte reçu") { b.last("text") != null }
        assertEquals(ReadMode.ECLAIR, b.last("text")!!.mode)
        assertEquals(ReadMode.ECLAIR, a.last("text")!!.mode)
    }

    @Test fun oldVersionsAreNamedUntilTheyShowTheirFeatures() = runBlocking {
        val a = phone(ALICE); val b = phone(BOB); val c = phone(CAROL)
        assertEquals(listOf("@bob", "@carol"), a.pasAJour(cid, Fonctions.CONTENUS_CERCLE).sorted())
        b.sendText(cid, "bonjour").getOrThrow()
        until("version de Bob") { a.pasAJour(cid, Fonctions.CONTENUS_CERCLE) == listOf("@carol") }
        assertEquals("Bob ne sait encore rien des autres", 2, b.pasAJour(cid, Fonctions.CONTENUS_CERCLE).size)
        // Une fonction plus récente que ce que Bob annonce.
        assertEquals(2, a.pasAJour(cid, Fonctions.VERSION + 1).size)
        // Averti, jamais bloqué.
        a.createPoll(cid, "Où ?", listOf("Paris", "Douala")).getOrThrow()
        until("sondage reçu") { c.last("poll") != null }
        c.sendText(cid, "Paris").getOrThrow()
        until("version de Carole") { a.pasAJour(cid, Fonctions.CONTENUS_CERCLE).isEmpty() }
    }

    @Test fun pollVotesAndClosureAgreeOnEveryPhone() = runBlocking {
        val a = phone(ALICE); val b = phone(BOB); val c = phone(CAROL)
        val all = listOf(a, b, c)
        assertTrue(b.createPoll(cid, "Où ?", listOf("Paris")).isFailure)
        b.createPoll(cid, "Où ?", listOf("Paris", "Douala", "Lyon")).getOrThrow()
        all.forEach { e -> until("sondage reçu") { e.last("poll") != null } }
        fun CircleEngine.result() = last("poll")!!.let { tally(it, poll(it)!!) }
        a.vote(a.last("poll")!!.id, 0).getOrThrow()
        c.vote(c.last("poll")!!.id, 2).getOrThrow()
        c.vote(c.last("poll")!!.id, 1).getOrThrow()
        assertTrue(c.vote(c.last("poll")!!.id, 3).isFailure)
        all.forEach { e -> until("votes") { e.result().votes == mapOf(ALICE to 0, CAROL to 1) } }
        assertTrue("seul l'auteur clôt", a.closePoll(a.last("poll")!!.id).isFailure)
        b.closePoll(b.last("poll")!!.id).getOrThrow()
        val closedAt = msgs.value.last().at
        all.forEach { e ->
            // Heure du serveur, y compris pour mes propres votes et ma propre clôture (horloge décalée).
            until("clôture à l'heure du serveur") { e.result().closedAt == closedAt && e.store.pollEvents.value.none { it.pending } }
            assertEquals(listOf(1, 1, 0), e.result().counts)
            assertTrue(e.vote(e.last("poll")!!.id, 0).isFailure)
        }
        // Un vote a la même taille qu'un texte court : le serveur ne les distingue pas.
        a.sendText(cid, "oui").getOrThrow()
        assertEquals(1, msgs.value.map { it.slot }.toSet().size)
    }

    @Test fun voteCanBeWithdrawnUntilClosure() = runBlocking {
        val a = phone(ALICE); val b = phone(BOB); val c = phone(CAROL)
        val all = listOf(a, b, c)
        b.createPoll(cid, "Où ?", listOf("Paris", "Douala")).getOrThrow()
        all.forEach { e -> until("sondage reçu") { e.last("poll") != null } }
        val id = b.last("poll")!!.id
        fun CircleEngine.votes() = last("poll")!!.let { tally(it, poll(it)!!) }.votes
        val avant = msgs.value.size
        a.unvote(id).getOrThrow()
        assertEquals("rien à retirer : rien d'envoyé", avant, msgs.value.size)
        a.vote(id, 0).getOrThrow(); c.vote(id, 1).getOrThrow()
        all.forEach { e -> until("votes") { e.votes() == mapOf(ALICE to 0, CAROL to 1) } }
        a.unvote(id).getOrThrow()
        all.forEach { e -> until("retrait") { e.votes() == mapOf(CAROL to 1) } }
        b.closePoll(id).getOrThrow()
        all.forEach { e -> until("clôture") { e.last("poll")!!.let { e.tally(it, e.poll(it)!!) }.closedAt != null } }
        assertTrue(c.unvote(id).isFailure)
        all.forEach { e -> assertEquals(mapOf(CAROL to 1), e.votes()) }
    }

    @Test fun mentionReachesOnlyTheNamedMember() = runBlocking {
        val a = phone(ALICE); val b = phone(BOB); val c = phone(CAROL)
        a.sendText(cid, "@bob regarde, @fantome aussi").getOrThrow()
        for (e in listOf(b, c)) until("texte reçu") { e.last("text") != null }
        assertEquals(listOf(BOB), b.last("text")!!.info.mentions)
        assertTrue(b.mentionsMe(b.last("text")!!))
        assertFalse(c.mentionsMe(c.last("text")!!))
        assertNotEquals(emptyList<String>(), a.last("text")!!.info.mentions)
    }

    @Test fun readingResumesWhereItStopped() = runBlocking {
        val a = phone(ALICE); val b = phone(BOB)
        repeat(3) { a.sendText(cid, "n$it").getOrThrow() }
        until("trois textes") { b.store.messages.value.count { it.from == ALICE } == 3 }
        val lu = msgs.value.last().at
        until("repère au dernier message") { b.store.curseur(cid) == lu }
        // L'écoute partielle d'un appel ne déplace pas le repère : elle peut laisser un trou derrière elle.
        val d = phone(CAROL)
        until("Carol a tout lu") { d.store.curseur(cid) == lu }
        assertEquals("première écoute : tout", 0L, departs.first { it.first == BOB }.second)
        // Appli relancée : même magasin, départ au repère, rien en double.
        val relance = CircleStore(file("cercles-$BOB"))
        assertEquals(lu, relance.curseur(cid))
        assertEquals(3, relance.messages.value.count { it.from == ALICE })
        // Quitter le Cercle oublie sa place : une nouvelle invitation relit les 24 dernières heures.
        relance.removeCircle(cid)
        assertEquals(0L, relance.curseur(cid))
    }

    // ------------------------------------------------------------------ Appels de groupe

    private class Recu(val cid: String, val de: String, val s: com.spiritua.tessera.calls.GroupeWire, val at: Long)
    private fun CircleEngine.noter() = java.util.concurrent.CopyOnWriteArrayList<Recu>().also { l -> onAppel = { c, de, s, at -> l += Recu(c, de, s, at) } }
    private val gid = "G".repeat(22)

    @Test fun appelDeGroupeUnDepotEtAChacunSonLien() = runBlocking {
        val a = phone(ALICE); val b = phone(BOB); val c = phone(CAROL)
        val rb = b.noter(); val rc = c.noter(); val ra = a.noter()
        circle.value = circle.value!!.copy(members = listOf(ALICE, BOB, GHOST, CAROL))
        val sdp = com.spiritua.tessera.calls.GroupeSignal.serrer("v=0\r\n" + (0 until 60).joinToString("") { "a=candidate:$it 1 udp 1 192.0.2.$it 5$it typ host\r\n" })
        val signal = com.spiritua.tessera.calls.GroupeWire(gid, "in", p = listOf(ALICE))
        val mid = a.envoyerAppel(cid, signal, mapOf(BOB to com.spiritua.tessera.calls.LienWire("L".repeat(22), "o", sdp))).getOrThrow()
        until("signal chez Bob") { rb.isNotEmpty() }
        until("signal chez Carole") { rc.isNotEmpty() }
        assertEquals("un seul dépôt", 1, msgs.value.size)
        assertEquals(sdp, rb.single().s.l!!.z)
        assertEquals("Carole ne reçoit pas l'offre faite à Bob", null, rc.single().s.l)
        assertEquals(ALICE, rc.single().de)
        until("heure du serveur de mon dépôt") { a.heureServeur(cid, mid) == msgs.value.single().at }
        assertTrue(ra.isEmpty())
        // Éphémère : rien dans la conversation. Le fantôme ne peut ni recevoir ni appeler.
        assertTrue((a.store.messages.value + b.store.messages.value + c.store.messages.value).isEmpty())
        assertEquals(setOf(ALICE, CAROL), b.autorisesAppel(cid))
        // Exclu : plus personne pour lui, et plus lui pour les autres.
        circle.value = circle.value!!.copy(members = listOf(ALICE, CAROL))
        until("Bob exclu") { b.autorisesAppel(cid) == null && a.autorisesAppel(cid) == setOf(CAROL) }
    }

    @Test fun signalDAppelRecopieDansUnAutreCercleRefuse() = runBlocking {
        val a = phone(ALICE); val b = phone(BOB)
        val rb = b.noter()
        val autre = "D".repeat(22)
        // Même exemplaire scellé, déposé par le serveur dans un autre Cercle commun.
        for (e in listOf(a, b)) e.store.circle(cid)!!.let { c ->
            val roster = CircleRoster.encode(autre, ALICE, 1, 1, keys, emptyMap())
            val b64 = Base64.getEncoder()
            e.store.upsertCircle(c.copy(id = autre, sr = b64.encodeToString(roster), ss = b64.encodeToString(sign(ik(ALICE), CircleRoster.signedMessage(roster)))))
        }
        a.envoyerAppel(cid, com.spiritua.tessera.calls.GroupeWire(gid, "ring", p = listOf(ALICE)), emptyMap()).getOrThrow()
        // Le faux serveur sert les mêmes documents pour tous les Cercles ; seul le bon doit être retenu.
        // Lu d'abord dans le mauvais Cercle, l'exemplaire est jeté : ni signal, ni texte, n'y apparaît.
        a.sendText(cid, "fin").getOrThrow()
        kotlinx.coroutines.delay(1_500)
        assertTrue("${rb.map { it.cid }}", rb.all { it.cid == cid })
        assertTrue(b.store.messages.value.none { it.circleId == autre })
    }

    /** Version sans appels de groupe : type inconnu ignoré (même code que onAppel absent), champ inconnu sans effet sur la lecture. */
    @Test fun ancienClientIgnoreLAppel() = runBlocking {
        val a = phone(ALICE); val b = phone(BOB)
        a.envoyerAppel(cid, com.spiritua.tessera.calls.GroupeWire(gid, "ring", p = listOf(ALICE)), emptyMap()).getOrThrow()
        a.sendText(cid, "bonjour").getOrThrow()
        until("texte reçu après le signal") { b.last("text") != null }
        assertEquals(1, b.store.messages.value.size)
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; encodeDefaults = false }
        val ext = json.encodeToString(Ext.serializer(), Ext(cid = cid, appel = com.spiritua.tessera.calls.GroupeWire(gid, "ring")))
        assertEquals(cid, json.decodeFromString(AncienExt.serializer(), ext).cid)
    }

    @kotlinx.serialization.Serializable private data class AncienExt(val cid: String? = null, val text: String? = null)

    @Test fun editsReplaceTheTextOnEveryPhone() = runBlocking {
        val a = phone(ALICE); val b = phone(BOB); val c = phone(CAROL)
        a.sendText(cid, "rdv 21 h").getOrThrow()
        for (e in listOf(b, c)) until("texte") { e.last("text") != null }
        val id = a.last("text")!!.id
        val old = b.last("text")!!.media!!
        assertTrue("seul l'auteur", b.modifier(id, "x").isFailure)
        a.modifier(id, "rdv 20 h @bob").getOrThrow()
        for (e in listOf(a, b, c)) {
            until("modifié") { e.last("text")!!.info.revision == 1 }
            assertEquals(ContenuTexte.Texte("rdv 20 h @bob"), e.lire(id).getOrThrow())
            assertEquals(1, e.store.messages.value.size)
        }
        assertTrue("mention ajoutée", b.mentionsMe(b.last("text")!!))
        assertTrue("ancien texte effacé", runCatching { old.open() }.isFailure)
        // Le serveur rejoue la même modification sous un autre identifiant.
        val doc = msgs.value.last()
        msgs.value = msgs.value + ServerCircleMsg(Ids.random(), doc.env, doc.order, doc.slot, doc.at + 1)
        a.sendText(cid, "fin").getOrThrow()
        until("suite") { b.store.messages.value.size == 2 }
        assertEquals(1, b.store.messages.value.first { it.id == id }.info.revision)
    }

    @Test fun editBeforeOriginalAndForeignEdit() = runBlocking {
        val a = phone(ALICE); val b = phone(BOB)
        a.sendText(cid, "un").getOrThrow()
        until("premier") { b.last("text") != null }
        val id = a.last("text")!!.id
        a.modifier(id, "deux").getOrThrow()
        until("modifié") { b.last("text")!!.info.revision == 1 }
        // Carol reçoit la modification d'abord (original retenu par le serveur), puis l'original.
        val all = msgs.value
        msgs.value = all.filter { it.id != id }
        val c = phone(CAROL)
        until("modification vue") { c.store.isSeen(all.last().id) }
        assertTrue(c.store.messages.value.isEmpty())
        msgs.value = all
        until("original reçu") { c.last("text") != null }
        assertEquals(ContenuTexte.Texte("deux"), c.lire(id).getOrThrow())
        assertEquals(1, c.last("text")!!.info.revision)
        // Une modification de Bob en attente pour un message d'Alice ne compte pas.
        c.store.garderModif(cid, ModifEnAttente("Z".repeat(22), BOB, false, 1, "piraté", System.currentTimeMillis()))
        assertEquals(null, c.store.prendreModif(cid, "Z".repeat(22), ALICE))
    }

    @Test fun stickerIsACodeInsideAReadableText() = runBlocking {
        Autocollants.catalogue = { setOf("renard-paris") }
        val a = phone(ALICE); val b = phone(BOB)
        assertTrue(a.envoyerAutocollant(cid, "licorne-espace").isFailure)
        a.envoyerAutocollant(cid, "renard-paris").getOrThrow()
        until("autocollant") { b.last("text") != null }
        val m = b.last("text")!!
        assertTrue(m.info.autocollant)
        assertEquals(ContenuTexte.Autocollant("renard-paris", true), b.lire(m.id).getOrThrow())
        assertTrue(a.modifier(a.last("text")!!.id, "x").isFailure)
        Autocollants.catalogue = { emptySet() }
        assertEquals(ContenuTexte.Autocollant("renard-paris", false), b.lire(m.id).getOrThrow())
        assertTrue(blobs.isEmpty())
    }

    private companion object {
        val ANIMALS = mapOf("bob0000001" to "tigre-sport", "alice00001" to "../secret")
        const val ALICE = "alice00001"
        const val BOB = "bob0000001"
        const val CAROL = "carol00001"
        const val GHOST = "fantome001"
        const val SKEW = 60_000L
        val HANDLES = mapOf(ALICE to "alice", BOB to "bob", CAROL to "carol")
    }
}
