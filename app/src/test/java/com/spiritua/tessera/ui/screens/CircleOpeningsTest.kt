package com.spiritua.tessera.ui.screens

import android.app.Application
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.spiritua.tessera.circles.Circle
import com.spiritua.tessera.circles.CircleBackend
import com.spiritua.tessera.circles.CircleEngine
import com.spiritua.tessera.circles.CircleMedia
import com.spiritua.tessera.circles.CircleMessage
import com.spiritua.tessera.circles.CircleMessageInfo
import com.spiritua.tessera.circles.CircleStore
import com.spiritua.tessera.circles.Direct
import com.spiritua.tessera.crypto.CryptoEngine
import com.spiritua.tessera.data.SealedMedia
import com.spiritua.tessera.data.VaultRepository
import com.spiritua.tessera.domain.ReadMode
import com.spiritua.tessera.guetteur.Raison
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.messaging.Autocollants
import com.spiritua.tessera.messaging.MessageService
import com.spiritua.tessera.messaging.SealedContent
import com.spiritua.tessera.messaging.TexteForme
import com.spiritua.tessera.security.AccountState
import com.spiritua.tessera.security.AccountStore
import com.spiritua.tessera.security.EncryptedFileStore
import com.spiritua.tessera.security.HardwareCipher
import com.spiritua.tessera.transport.Ids
import com.spiritua.tessera.transport.LocalDemoTransport
import com.spiritua.tessera.transport.Transport
import com.spiritua.tessera.ui.theme.LocalMotion
import com.spiritua.tessera.ui.theme.TesseraTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock
import java.io.ByteArrayOutputStream
import java.lang.reflect.Proxy
import java.nio.file.Files
import java.time.Duration

/** Enchaînement d'ouverture dans un Cercle : vrai moteur et vrai magasin ; seules l'empreinte et l'horloge sont pilotées. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [30], qualifiers = "fr-w390dp-h844dp-xhdpi", application = Application::class)
class CircleOpeningsTest {
    @get:Rule val compose = createComposeRule()

    private object SansPuce : HardwareCipher {
        override fun encrypt(plain: ByteArray, aad: ByteArray): ByteArray = plain.copyOf()
        override fun decrypt(blob: ByteArray, aad: ByteArray): ByteArray = blob.copyOf()
    }

    private val dir = Files.createTempDirectory("ouvertures").toFile()
    private fun fichier(nom: String) = EncryptedFileStore(dir.resolve(nom), nom, null, SansPuce)
    private inline fun <reified T> factice(): T = Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, m, _ -> error("inattendu : ${m.name}") } as T

    private val blobs = HashMap<String, ByteArray>()
    private val transport = object : Transport by LocalDemoTransport() {
        override suspend fun uploadBlob(ciphertext: ByteArray, onProgress: (Int, Int) -> Unit, readers: List<String>): Result<String> = Ids.random().let { blobs[it] = ciphertext; Result.success(it) }
        override suspend fun downloadBlob(blobId: String): Result<ByteArray> = runCatching { blobs.getValue(blobId) }
    }
    private val service = MessageService(factice<CryptoEngine>(), transport, { MOI })
    private val store = CircleStore(fichier("cercles")).apply { upsertCircle(Circle(CID, "Amis", MOI, listOf(MOI, LEA))) }
    private val engine = CircleEngine(
        Direct(factice<CryptoEngine>(), service, { error("inutile ici") }, VaultRepository(fichier("coffre")), AccountStore(fichier("compte")).also { a -> a.update { it.copy(uid = MOI) } }),
        store, transport, factice<CircleBackend>(),
    )

    private var compte by mutableStateOf(AccountState(uid = MOI, handle = "boris"))
    private var present by mutableStateOf(true)
    private val guetteur = GuetteurApi()
    private lateinit var o: OuverturesCercle
    private val statuts = mutableListOf<String?>()
    private val pleinEcran = mutableListOf<String>()
    /** Réponse à l'empreinte ; null : l'invite reste affichée ([attente]). */
    private var empreinte: Boolean? = true
    private var demandes = 0
    private var attente: ((Boolean) -> Unit)? = null

    @After fun fin() { Autocollants.catalogue = { emptySet() }; dir.deleteRecursively() }

    private fun texte(id: String, clair: String, mode: ReadMode = ReadMode.MURMURE, de: String = LEA, autocollant: Boolean = false) =
        store.addMessage(CircleMessage(id, CID, de, System.currentTimeMillis(), SealedMedia.seal(clair.toByteArray(), id), info = CircleMessageInfo(mode = mode.name, autocollant = autocollant)))

    private fun modifie(id: String, clair: String, de: String = LEA) = store.remplacerTexte(id, de, store.message(id)!!.info.revision + 1, clair, emptyList())

    private fun afficher() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            Tr.init(LocalContext.current)
            CompositionLocalProvider(LocalMotion provides false, LocalGuetteur provides guetteur) {
                TesseraTheme {
                    if (present) {
                        val messages by store.messages.collectAsState()
                        val liste = rememberLazyListState()
                        val porte: Porte = { suite -> demandes++; empreinte.let { if (it == null) attente = suite else suite(it) } }
                        o = rememberOuverturesCercle(engine, CID, compte, liste, porte, { pleinEcran += it }) { statuts += it }
                        LazyColumn(Modifier.fillMaxSize(), state = liste) { items(messages, key = { it.id }) { Box(Modifier.fillMaxWidth().height(60.dp)) } }
                    }
                }
            }
        }
        tourner()
    }

    /** Laisse finir le travail en arrière-plan sans avancer le temps de lecture. */
    private fun tourner() = repeat(6) { Thread.sleep(15); compose.waitForIdle(); compose.mainClock.advanceTimeByFrame() }
    private fun jusqua(quoi: String, cond: () -> Boolean) {
        repeat(300) { if (cond()) return; Thread.sleep(10); compose.waitForIdle(); compose.mainClock.advanceTimeByFrame() }
        throw AssertionError("délai dépassé : $quoi")
    }
    private fun secondes(n: Int) = repeat(n * 4) {
        ShadowSystemClock.advanceBy(Duration.ofMillis(250))
        compose.mainClock.advanceTimeBy(250)
        compose.waitForIdle()
    }
    private fun toucher(id: String) = compose.runOnUiThread { o.basculer(id) }
    private fun clair(id: String) = o.textes[id]?.clair

    // ================================================================== Texte

    @Test fun texteOuvertPuisRebrouille() {
        texte("t1", "bonjour")
        afficher()
        assertNull(clair("t1"))
        assertFalse("rien n'est ouvert par le seul affichage", store.message("t1")!!.opened)
        toucher("t1")
        jusqua("texte ouvert") { clair("t1") == "bonjour" }
        assertEquals(1, demandes)
        assertTrue(store.message("t1")!!.opened)
        secondes(27)
        assertEquals("encore lisible pendant l'animation et la durée du mode", "bonjour", clair("t1"))
        secondes(9)
        assertNull(clair("t1"))
        assertNotNull("un Murmure se rouvre", store.message("t1")!!.media)
        assertTrue(o.peutOuvrir(store.message("t1")!!))
    }

    @Test fun empreinteRefuseeNOuvreRienEtNeNoteRien() {
        texte("e1", "secret", ReadMode.ECLAIR)
        empreinte = false
        afficher()
        toucher("e1"); tourner()
        assertNull(clair("e1"))
        assertFalse("l'unique vue n'est pas entamée", store.message("e1")!!.opened)
        assertEquals(Tr.s(com.spiritua.tessera.R.string.ouverture_annulee), statuts.last())
        empreinte = true
        toucher("e1")
        jusqua("second essai accepté") { clair("e1") == "secret" }
    }

    @Test fun invitePendanteNeSOuvrePasDeuxFois() {
        texte("t1", "bonjour")
        empreinte = null
        afficher()
        toucher("t1"); toucher("t1"); tourner()
        assertEquals(1, demandes)
        assertFalse(store.message("t1")!!.opened)
        compose.runOnUiThread { attente!!(true) }
        jusqua("ouvert") { clair("t1") == "bonjour" }
    }

    @Test fun guetteurRebrouilleAussitot() {
        texte("t1", "bonjour"); texte("e1", "secret", ReadMode.ECLAIR)
        afficher()
        toucher("t1"); toucher("e1")
        jusqua("ouverts") { clair("t1") != null && clair("e1") != null }
        tourner() // le Guetteur se branche à l'image suivante
        assertFalse(guetteur.ouverts.isEmpty())
        compose.runOnUiThread { guetteur.ouverts.values.toList().forEach { it(Raison.TELEPHONE) } }
        assertNull(clair("t1")); assertNull(clair("e1"))
        assertNull("Éclair interrompu : terminé", store.message("e1")!!.media)
    }

    // ================================================================== Éclair

    @Test fun eclairSeLitUneFois() {
        texte("e1", "secret", ReadMode.ECLAIR)
        afficher()
        toucher("e1")
        jusqua("ouvert") { clair("e1") == "secret" }
        secondes(20)
        assertNull(clair("e1"))
        assertNull("clé détruite", store.message("e1")!!.media)
        assertFalse(o.peutOuvrir(store.message("e1")!!))
        toucher("e1"); tourner()
        assertNull(clair("e1"))
        assertFalse("une modification tardive ne rend pas la vue", modifie("e1", "nouveau"))
        tourner()
        assertNull(clair("e1"))
    }

    @Test fun quitterLEcranTermineLEclair() {
        texte("e1", "secret", ReadMode.ECLAIR); texte("t1", "bonjour")
        afficher()
        toucher("e1"); toucher("t1")
        jusqua("ouverts") { clair("e1") != null && clair("t1") != null }
        compose.runOnUiThread { present = false }
        tourner()
        assertNull(store.message("e1")!!.media)
        assertNotNull(store.message("t1")!!.media)
        assertTrue("plus aucun clair", o.textes.isEmpty())
    }

    @Test fun monEclairNeSeRelitPas() {
        texte("e1", "secret", ReadMode.ECLAIR, de = MOI)
        afficher()
        toucher("e1"); tourner()
        assertNull(clair("e1"))
        assertEquals(0, demandes)
        assertNotNull(store.message("e1")!!.media)
    }

    // ================================================================== Modification

    @Test fun texteModifiePendantLaLecture() {
        texte("t1", "rdv 21 h")
        afficher()
        toucher("t1")
        jusqua("ouvert") { clair("t1") == "rdv 21 h" }
        secondes(20)
        val reste = o.textes["t1"]!!.secondes
        assertTrue(modifie("t1", "rdv 20 h"))
        jusqua("nouvelle version à l'écran") { clair("t1") == "rdv 20 h" }
        assertTrue("la lecture n'est pas prolongée", o.textes["t1"]!!.secondes <= reste)
        assertTrue(store.message("t1")!!.info.modifieApresLecture)
        secondes(14)
        assertNull(clair("t1"))
    }

    @Test fun eclairModifiePendantSonUniqueVue() {
        texte("e1", "secret", ReadMode.ECLAIR)
        afficher()
        toucher("e1")
        jusqua("ouvert") { clair("e1") == "secret" }
        secondes(10)
        modifie("e1", "corrigé")
        jusqua("corrigé") { clair("e1") == "corrigé" }
        secondes(9)
        assertNull("même fin qu'à l'origine", clair("e1"))
        assertNull(store.message("e1")!!.media)
    }

    @Test fun modifiePendantLEmpreinte() {
        texte("t1", "avant")
        empreinte = null
        afficher()
        toucher("t1")
        modifie("t1", "après")
        compose.runOnUiThread { attente!!(true) }
        jusqua("version actuelle") { clair("t1") != null }
        assertEquals("après", clair("t1"))
    }

    @Test fun effacePendantLaLecture() {
        texte("t1", "bonjour")
        afficher()
        toucher("t1")
        jusqua("ouvert") { clair("t1") != null }
        store.purgeExpired(System.currentTimeMillis() + 25L * 3_600_000)
        jusqua("refermé") { clair("t1") == null }
    }

    // ================================================================== Mode simple, autocollants, photo

    @Test fun modeSimpleOuvreSeulSaufEclair() {
        compte = compte.copy(simpleMode = true)
        texte("t1", "bonjour"); texte("e1", "secret", ReadMode.ECLAIR)
        afficher()
        jusqua("ouvert seul") { clair("t1") == "bonjour" }
        assertTrue("sans fin", o.textes["t1"]!!.secondes < 0)
        assertFalse(store.message("e1")!!.opened)
        assertEquals(0, demandes)
        modifie("t1", "bonsoir")
        jusqua("modifié") { clair("t1") == "bonsoir" }
        compose.runOnUiThread { compte = compte.copy(simpleMode = false) }
        jusqua("retour en sécurité") { clair("t1") == null }
    }

    @Test fun autocollantSansOuvertureEtCodeInconnu() {
        Autocollants.catalogue = { setOf("renard-paris") }
        texte("s1", TexteForme.autocollant("renard-paris"), autocollant = true)
        texte("s2", TexteForme.autocollant("dragon-lune"), autocollant = true)
        texte("s3", TexteForme.autocollant("renard-paris"), ReadMode.ECLAIR, autocollant = true)
        afficher()
        jusqua("vu") { store.message("s1")!!.opened }
        assertEquals("renard-paris", o.autocollant(store.message("s1")!!)!!.code)
        assertFalse(o.autocollant(store.message("s2")!!)!!.connu)
        assertFalse("rien à ouvrir", o.peutOuvrir(store.message("s1")!!))
        assertNull("un Éclair reste scellé", o.autocollant(store.message("s3")!!))
        assertFalse(store.message("s3")!!.opened)
        assertEquals(0, demandes)
    }

    private fun photo(id: String, mode: ReadMode) {
        val jpeg = ByteArrayOutputStream().also { Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        val base = SealedContent(Ids.random(), SealedContent.IMAGE, mime = "image/jpeg", mode = mode.name, sentAt = 1L)
        val desc = CircleMedia.descriptor(runBlocking { service.attachMedia(base, jpeg, listOf(LEA)) { _, _ -> } }, SealedContent.IMAGE)!!
        store.addMessage(CircleMessage(id, CID, LEA, System.currentTimeMillis(), SealedMedia.seal(service.encodeContent(desc), id), info = CircleMessageInfo(SealedContent.IMAGE, mode = mode.name)))
    }

    @Test fun photoDansSaBulleMaisEclairEnPleinEcran() {
        photo("p1", ReadMode.MURMURE); photo("p2", ReadMode.ECLAIR)
        afficher()
        toucher("p2")
        assertEquals(listOf("p2"), pleinEcran)
        assertFalse("noté par l'écran plein, après l'empreinte", store.message("p2")!!.opened)
        toucher("p1")
        jusqua("photo ouverte") { "p1" in o.photos }
        assertEquals(1, demandes)
        assertTrue(store.message("p1")!!.opened)
        secondes(35)
        assertTrue("refermée", o.photos.isEmpty())
    }

    private companion object {
        val CID = "C".repeat(22)
        const val MOI = "boris00001"
        const val LEA = "lea0000001"
    }
}
