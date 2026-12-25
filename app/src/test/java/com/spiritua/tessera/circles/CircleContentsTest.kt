package com.spiritua.tessera.circles

import com.spiritua.tessera.data.SealedMedia
import com.spiritua.tessera.messaging.SealedContent
import com.spiritua.tessera.security.EncryptedFileStore
import com.spiritua.tessera.security.HardwareCipher
import com.spiritua.tessera.transport.Schema
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Base64

/** Puce simulée : les magasins de test ne passent pas par le Keystore. */
internal object NoHardware : HardwareCipher {
    override fun encrypt(plain: ByteArray, aad: ByteArray): ByteArray = plain.copyOf()
    override fun decrypt(blob: ByteArray, aad: ByteArray): ByteArray = blob.copyOf()
}

/** Limite de 13 personnes, pièces jointes, sondages, mentions, compatibilité du magasin local. */
class CircleContentsTest {
    private val b64 = Base64.getEncoder()
    private val id = "A".repeat(22)

    // ================================================================== Limite

    @Test fun limitFitsFirestoreAndBlobReaders() {
        assertEquals(13, CircleRules.MAX)
        // Tous les membres sauf l'expéditeur sont lecteurs déclarés de la pièce jointe.
        assertTrue(CircleRules.MAX - 1 <= Schema.MAX_BLOB_READERS)
        // Document msgs au pire cas : exemplaires de 64 Kio + r (uid de 128 caractères) + marge large pour le reste.
        val worst = CircleRules.MAX.toLong() * GroupEnvelope.SLOT_SIZES.max() + CircleRules.MAX * 129L + 4_096
        assertTrue("$worst octets", worst < 1L shl 20)
    }

    @Test fun rulesFileUsesTheSameLimits() {
        val rules = listOf(File("../firebase/firestore.rules"), File("firebase/firestore.rules")).first { it.isFile }.readText()
        assertTrue(rules.contains("nouv().inv.size() >= ${CircleRules.MIN - 1} && nouv().inv.size() <= ${CircleRules.MAX - 1}"))
        assertTrue(rules.contains("anc().m.size() + nouv().inv.size() <= ${CircleRules.MAX};"))
        assertTrue(rules.contains("l.size() >= 1 && l.size() <= ${Schema.MAX_BLOB_READERS}"))
        assertTrue(rules.contains("nouv().m.size() >= 3 && nouv().m.size() <= ${VaultRules.MAX_MEMBERS}"))
    }

    @Test fun signedRosterOfThirteenIsAcceptedNotFourteen() {
        fun people(n: Int) = (1..n).associate { "membre%022d".format(it) to ByteArray(33) { b -> b.toByte() } }
        val p = people(13)
        val bytes = CircleRoster.encode("cid", p.keys.first(), 1, 1, p, emptyMap())
        assertEquals(13, CircleRoster.structure("cid", bytes)!!.members.size)
        assertTrue("jointe à chaque message : ${bytes.size} octets", bytes.size < 2048)
        assertTrue(runCatching { CircleRoster.encode("cid", p.keys.first(), 1, 1, people(14), emptyMap()) }.isFailure)
    }

    // ================================================================== Pièces jointes

    private fun media(kind: String = Kinds.C_MEDIA) = SealedContent(
        id = id, kind = kind, blobId = "B".repeat(22), mediaKey = b64.encodeToString(ByteArray(32)), mediaNonce = b64.encodeToString(ByteArray(12)),
        mime = "image/jpeg", sentAt = 5L, name = "photo.jpg", size = 100L, ext = "{\"sr\":\"composition\"}",
    )

    @Test fun descriptorKeepsOnlyUsefulFields() {
        val desc = CircleMedia.descriptor(media(), SealedContent.IMAGE)!!
        assertEquals(SealedContent.IMAGE, desc.kind)
        assertEquals(id, desc.id) // donnée associée du chiffrement
        assertNull(desc.ext)
        assertEquals("photo.jpg", desc.name)
    }

    @Test fun malformedAttachmentsAreIgnored() {
        assertNull(CircleMedia.descriptor(media(), null))
        assertNull("type inconnu", CircleMedia.descriptor(media(), "hologramme"))
        assertNull(CircleMedia.descriptor(media().copy(blobId = "../x"), SealedContent.IMAGE))
        assertNull(CircleMedia.descriptor(media().copy(mediaKey = b64.encodeToString(ByteArray(16))), SealedContent.IMAGE))
        assertNull(CircleMedia.descriptor(media().copy(mediaNonce = "%%"), SealedContent.IMAGE))
        assertNull(CircleMedia.descriptor(media().copy(size = 1L shl 40), SealedContent.FILE))
        assertNull("vidéo sans segments", CircleMedia.descriptor(media(), SealedContent.VIDEO))
        assertNotNull(CircleMedia.descriptor(media().copy(seg = 64 * 1024), SealedContent.VIDEO))
    }

    // ================================================================== Sondages

    private val ref = PollRules.ref("alice0", id)
    private fun ev(n: Int, from: String, choice: Int, at: Long, poll: String = ref, cid: String = "c") = PollEvent("e$n", cid, poll, from, choice, at)

    @Test fun pollShape() {
        assertNotNull(PollRules.clean("Où ?", listOf("Ici", "Là")))
        assertNotNull(PollRules.clean("Où ?", (1..6).map { "$it" }))
        assertNull(PollRules.clean("Où ?", listOf("Ici")))
        assertNull(PollRules.clean("Où ?", (1..7).map { "$it" }))
        assertNull(PollRules.clean("  ", listOf("a", "b")))
        assertNull("doublon", PollRules.clean("Où ?", listOf("a", " a ")))
        assertNull(PollRules.clean("Où ?", listOf("a", "")))
        assertTrue(PollRules.isRef(ref))
        assertTrue(!PollRules.isRef("alice0") && !PollRules.isRef("alice0/x"))
    }

    @Test fun oneEditableVotePerMemberInAnyOrder() {
        val events = listOf(ev(1, "bob000", 0, 10), ev(2, "carol0", 1, 11), ev(3, "bob000", 1, 12), ev(4, "bob000", 5, 13))
        for (order in listOf(events, events.reversed(), events.shuffled())) {
            val t = PollRules.tally(ref, "c", 2, order)
            assertEquals(listOf(0, 2), t.counts)
            assertEquals(mapOf("bob000" to 1, "carol0" to 1), t.votes)
            assertNull(t.closedAt)
        }
    }

    @Test fun onlyAuthorClosesAndLateVotesDoNotCount() {
        val events = listOf(
            ev(1, "bob000", 0, 10),
            ev(2, "carol0", PollRules.CLOSE, 11), // pas l'auteur : sans effet
            ev(3, "carol0", 1, 12),
            ev(4, "alice0", PollRules.CLOSE, 20),
            ev(5, "bob000", 1, 21), // après la clôture : le vote précédent reste
            ev(6, "alice0", PollRules.CLOSE, 30),
        )
        val t = PollRules.tally(ref, "c", 2, events.shuffled())
        assertEquals(20L, t.closedAt)
        assertEquals(mapOf("bob000" to 0, "carol0" to 1), t.votes)
    }

    @Test fun withdrawnVoteDisappearsAndLateWithdrawalDoesNotCount() {
        val w = PollRules.WITHDRAW
        val retire = listOf(ev(1, "bob000", 0, 10), ev(2, "carol0", 1, 11), ev(3, "bob000", w, 12))
        for (order in listOf(retire, retire.reversed())) {
            val t = PollRules.tally(ref, "c", 2, order)
            assertEquals(listOf(0, 1), t.counts)
            assertEquals("la clé disparaît, pas de vote fantôme", mapOf("carol0" to 1), t.votes)
        }
        assertEquals("revote", mapOf("bob000" to 1), PollRules.tally(ref, "c", 2, listOf(ev(1, "bob000", 0, 10), ev(2, "bob000", w, 11), ev(3, "bob000", 1, 12))).votes)
        val clos = listOf(ev(1, "bob000", 0, 10), ev(2, "alice0", PollRules.CLOSE, 20), ev(3, "bob000", w, 21))
        assertEquals("retrait après la clôture", mapOf("bob000" to 0), PollRules.tally(ref, "c", 2, clos.shuffled()).votes)
        assertEquals("retrait à l'instant de la clôture", emptyMap<String, Int>(), PollRules.tally(ref, "c", 2, listOf(ev(1, "bob000", 0, 10), ev(2, "alice0", PollRules.CLOSE, 20), ev(3, "bob000", w, 20))).votes)
        assertTrue("une clôture ne passe pas pour un vote", !PollRules.isVote(PollRules.CLOSE) && PollRules.isVote(w) && PollRules.isVote(5) && !PollRules.isVote(6))
    }

    @Test fun votesOfAnotherPollOrCircleDoNotCount() {
        val events = listOf(ev(1, "bob000", 0, 1, poll = PollRules.ref("eve000", id)), ev(2, "bob000", 0, 1, cid = "autre"))
        assertEquals(listOf(0, 0), PollRules.tally(ref, "c", 2, events).counts)
    }

    // ================================================================== Mentions

    private val handles = mapOf("u1" to "alice", "u2" to "bob_7")

    @Test fun mentionsOnlySignedMembers() {
        val text = "Salut @Alice, @bob_7. et @inconnu, mail@alice @alice2"
        assertEquals(listOf("u1", "u2"), MentionRules.find(text, handles))
        val s = MentionRules.spans(text, handles).first()
        assertEquals("@Alice", text.substring(s.start, s.end))
        assertEquals("pseudo porté par deux uid", emptyList<String>(), MentionRules.find("@alice", handles + ("u3" to "alice")))
    }

    @Test fun announcedMentionsAreChecked() {
        assertEquals(listOf("u1"), MentionRules.accept("@alice @bob_7", listOf("u1", "u9"), handles))
        assertEquals("absent du texte", emptyList<String>(), MentionRules.accept("rien", listOf("u1"), handles))
        assertEquals("ancien client", emptyList<String>(), MentionRules.accept("@alice", null, handles))
    }

    // ================================================================== Compatibilité

    /** Champs de [Ext] connus des versions publiées avant les sondages. */
    @Serializable private data class OldExt(val cid: String? = null, val name: String? = null, val text: String? = null, val sr: String? = null, val ss: String? = null)

    @Test fun oldClientReadsNewPayloads() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
        val wire = json.encodeToString(Ext.serializer(), Ext(text = "Où ?", options = listOf("a", "b"), poll = ref, choice = 1, media = "image", mentions = listOf("u1"), sr = "s"))
        val old = json.decodeFromString(OldExt.serializer(), wire)
        assertEquals("Où ?", old.text)
        assertEquals("s", old.sr)
    }

    private fun newStore(f: File) = EncryptedFileStore(f, "test", null, NoHardware)

    @Test fun messagesSavedByOldVersionStayReadable() {
        val f = Files.createTempDirectory("cercles").toFile().resolve("c.bin")
        val m = SealedMedia.seal("bonjour".toByteArray(), "m1")
        fun e(b: ByteArray) = b64.encodeToString(b)
        val now = System.currentTimeMillis()
        newStore(f).putString(
            "m.m1",
            """{"id":"m1","circleId":"c","from":"bob000","sentAt":$now,"ct":"${e(m.ciphertext)}","key":"${e(m.exportKey())}","nonce":"${e(m.exportNonce())}","aad":"${e(m.exportAad())}","system":false}""",
        )
        val msg = CircleStore(newStore(f)).messages.value.single()
        assertEquals(CircleMessageInfo(), msg.info)
        assertArrayEquals("bonjour".toByteArray(), msg.media!!.open())
    }

    @Test fun newContentsPersistAndExpire() {
        val f = Files.createTempDirectory("cercles").toFile().resolve("c.bin")
        val now = System.currentTimeMillis()
        val info = CircleMessageInfo(SealedContent.IMAGE, mode = "ECLAIR", mime = "image/jpeg", fileName = "a.jpg", size = 9)
        CircleStore(newStore(f)).apply {
            addMessage(CircleMessage("m1", "c", "bob000", now, SealedMedia.seal(ByteArray(3), "m1"), info = info))
            addPollEvent(PollEvent("e1", "c", ref, "bob000", 1, now, pending = true))
            addPollEvent(PollEvent("e2", "autre", ref, "bob000", 1, now))
        }
        val s = CircleStore(newStore(f))
        assertEquals(info, s.messages.value.single().info)
        s.settlePollEvent("e1", now + 5)
        s.settlePollEvent("e1", now + 9) // déjà fixée
        assertEquals(now + 5, CircleStore(newStore(f)).pollEvents.value.first { it.id == "e1" }.at)
        s.purgeExpired(now + 23L * 3_600_000)
        assertEquals(2, s.pollEvents.value.size)
        s.purgeExpired(now + 24L * 3_600_000 + 10)
        assertTrue(s.messages.value.isEmpty() && s.pollEvents.value.isEmpty())
        assertTrue(CircleStore(newStore(f)).run { messages.value.isEmpty() && pollEvents.value.isEmpty() })
    }

    // ================================================================== Ouverture

    @Test fun singleViewKeyIsDestroyedOnDisk() {
        val f = Files.createTempDirectory("cercles").toFile().resolve("c.bin")
        val media = SealedMedia.seal("secret".toByteArray(), "m1")
        val s = CircleStore(newStore(f))
        s.addMessage(CircleMessage("m1", "c", "bob000", System.currentTimeMillis(), media, info = CircleMessageInfo(mode = "ECLAIR")))
        assertTrue(s.message("m1")!!.awaits("alice0"))
        assertTrue("mon propre message n'attend pas", !s.message("m1")!!.awaits("bob000"))
        s.markOpened("m1")
        assertTrue(CircleStore(newStore(f)).message("m1")!!.run { opened && this.media != null && !awaits("alice0") })
        s.consumeSingleView("m1")
        assertTrue("clé effacée en mémoire", runCatching { media.open() }.isFailure)
        for (store in listOf(s, CircleStore(newStore(f)))) assertTrue(store.message("m1")!!.run { opened && this.media == null })
    }

    @Test fun updateWarningOnlyWhenCrossingEight() {
        assertTrue(CircleRules.needsUpdateWarning(8, 9) && CircleRules.needsUpdateWarning(1, 13))
        assertTrue(!CircleRules.needsUpdateWarning(1, 8) && !CircleRules.needsUpdateWarning(9, 10))
    }
}
