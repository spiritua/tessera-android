package com.spiritua.tessera.partage

import android.app.Application
import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.Process
import android.provider.OpenableColumns
import com.spiritua.tessera.data.Kind
import com.spiritua.tessera.domain.ReadMode
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.media.VideoPrep
import com.spiritua.tessera.messaging.Messenger
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File

/** Appli tierce : sert des fichiers sous un type de son choix. */
class AppliTierce : ContentProvider() {
    override fun onCreate() = true
    override fun getType(uri: Uri): String? = pieces[uri.lastPathSegment]?.first
    override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor =
        MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME)).apply { addRow(arrayOf<Any?>("../../" + uri.lastPathSegment)) }
    override fun insert(uri: Uri, v: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val f = File.createTempFile("tierce", ".bin")
        f.writeBytes(pieces.getValue(uri.lastPathSegment!!).second)
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }
    companion object { val pieces = HashMap<String, Pair<String?, ByteArray>>() }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PartageEntrantTest {
    private val app = RuntimeEnvironment.getApplication()
    private var verrouille = false
    private var heure = 1_000L
    private var uidFichier = Process.myUid() + 1
    private val vers = mutableListOf<Destination>()
    private var refuse: Destination? = null
    private var preparations = 0
    private val textes = mutableListOf<String>()
    private val envoyes = mutableListOf<Triple<Kind, ByteArray, String>>()
    private val videos = mutableListOf<File>()
    private var enPanne = false
    private val moi = Destination.Contact("bob0000001")

    private val envoi = object : EnvoiPartage {
        override suspend fun texte(d: Destination, texte: String, mode: ReadMode) { vers += d; check(d != refuse) { "réseau" }; textes += texte }
        override suspend fun piece(d: Destination, kind: Kind, octets: ByteArray, mime: String, nom: String, mode: ReadMode) {
            vers += d
            check(d != refuse) { "réseau" }
            envoyes += Triple(kind, octets.copyOf(), "$mime $nom")
        }
        override suspend fun video(d: Destination, video: VideoPrep.Prepared, mode: ReadMode) {
            vers += d
            assertTrue(video.file.exists())
            videos += video.file
            check(!enPanne) { "réseau" }
        }
    }
    private val partage = PartageEntrant(
        app, { verrouille }, envoi,
        preparerVideo = { preparations++; VideoPrep.Prepared(VideoPrep.newTempFile(app).apply { writeBytes(ByteArray(100) { 1 }) }, VideoPrep.Meta(1, 1, 1, 0), false) },
        proprietaire = { uidFichier }, horloge = { heure },
    )

    @Before fun fournisseur() {
        Tr.init(app)
        AppliTierce.pieces.clear()
        Robolectric.setupContentProvider(AppliTierce::class.java, "autre.appli")
    }

    private fun uri(nom: String, mime: String?, octets: ByteArray): Uri {
        AppliTierce.pieces[nom] = mime to octets
        return Uri.parse("content://autre.appli/$nom")
    }
    private fun intent(vararg uris: Uri, texte: String? = null) = Intent(if (uris.size > 1) Intent.ACTION_SEND_MULTIPLE else Intent.ACTION_SEND).apply {
        component = ComponentName(app, PartageEntrant.ENTREE)
        if (uris.size > 1) putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris.toList())) else uris.firstOrNull()?.let { putExtra(Intent.EXTRA_STREAM, it) }
        texte?.let { putExtra(Intent.EXTRA_TEXT, it) }
    }

    /** JPEG portant un bloc EXIF reconnaissable, comme la position ajoutée par un appareil photo. */
    private fun photoGps(): ByteArray {
        val b = Bitmap.createBitmap(40, 30, Bitmap.Config.ARGB_8888)
        val jpeg = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        val exif = "Exif\u0000\u0000GPSLatitude=48.85".toByteArray(Charsets.ISO_8859_1)
        val n = exif.size + 2
        return jpeg.copyOf(2) + byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (n shr 8).toByte(), n.toByte()) + exif + jpeg.copyOfRange(2, jpeg.size)
    }
    private fun contient(o: ByteArray, s: String) = String(o, Charsets.ISO_8859_1).contains(s)

    @Test fun `verrouillee, rien n est montre, lu ni envoye`() = runBlocking {
        verrouille = true
        assertTrue(partage.recevoir(intent(uri("a.txt", "text/plain", ByteArray(3)), texte = "secret")))
        assertTrue(partage.disponible.value)
        assertTrue(partage.contenu().isFailure)
        assertTrue(partage.envoyer(moi, ReadMode.MURMURE).isFailure)
        verrouille = false
        val c = partage.contenu().getOrThrow()
        assertEquals(listOf(PartageEntrant.Type.TEXTE, PartageEntrant.Type.FICHIER), c.elements.map { it.type })
        assertEquals("a.txt", c.elements[1].nom)
        assertEquals(2, partage.envoyer(moi, ReadMode.MURMURE).getOrThrow().envoyes)
        assertEquals(listOf("secret"), textes)
        assertFalse(partage.disponible.value)
        assertTrue("un partage ne part qu'une fois", partage.envoyer(moi, ReadMode.MURMURE).isFailure)
    }

    @Test fun `expire, et oublie au verrouillage`() = runBlocking {
        partage.recevoir(intent(texte = "x"))
        heure += PartageEntrant.VALIDITE_MS + 1
        assertTrue(partage.contenu().isFailure)
        assertFalse(partage.disponible.value)
        partage.recevoir(intent(texte = "x"))
        partage.oublier()
        assertTrue(partage.contenu().isFailure)
    }

    @Test fun `seulement par l entree Partager`() {
        assertFalse(partage.recevoir(null))
        assertFalse(partage.recevoir(intent(texte = "x").setComponent(ComponentName(app, "com.spiritua.tessera.MainActivity"))))
        assertFalse(partage.recevoir(intent(texte = "x").setAction(Intent.ACTION_VIEW)))
        assertFalse(partage.recevoir(intent(texte = "x").addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)))
        assertFalse(partage.disponible.value)
    }

    @Test fun `adresses hostiles refusees`() = runBlocking {
        val p = app.packageName
        val hostiles = listOf(
            "file:///data/data/$p/no_backup/secure/vault.bin", "/data/data/$p/x", "content:opaque", "content:///x", "android.resource://$p/raw/x", "http://x/y",
            "content://$p.fournisseur/x", "content://0@$p.fournisseur/x", "content://0%40$p.fournisseur/x", "content://autre.appli/../../data/data/$p/x",
            "content://autre.appli/%2e%2e%2f%2e%2e%2fdata", "CONTENT://autre.appli/x",
        ).map(Uri::parse)
        for (u in hostiles) {
            partage.recevoir(intent(u))
            val c = partage.contenu().getOrThrow()
            assertEquals(u.toString(), 0 to 1, c.elements.size to c.refuses)
        }
        // Mauvais type d'objet à la place d'une adresse : pas d'arrêt.
        assertTrue(partage.recevoir(intent().putExtra(Intent.EXTRA_STREAM, "file:///x")))
    }

    @Test fun `un fichier de Luzelle servi par une autre appli est refuse`() = runBlocking {
        uidFichier = Process.myUid()
        partage.recevoir(intent(uri("a.pdf", "application/pdf", ByteArray(5))))
        assertEquals(1, partage.envoyer(moi, ReadMode.MURMURE).getOrThrow().echecs.size)
        assertTrue(envoyes.isEmpty())
    }

    @Test fun `photo reencodee sans position, meme deguisee en document`() = runBlocking {
        val photo = photoGps()
        assertTrue(contient(photo, "GPSLatitude"))
        partage.recevoir(intent(uri("a.jpg", "image/jpeg", photo), uri("b.pdf", "application/pdf", photo), uri("c", null, photo)))
        val r = partage.envoyer(moi, ReadMode.MURMURE).getOrThrow()
        assertEquals(r.echecs.map { it.cause.toString() }.toString(), 3, r.envoyes)
        for ((kind, octets, _) in envoyes) {
            assertEquals(Kind.IMAGE, kind)
            assertFalse(contient(octets, "Exif"))
            assertFalse(contient(octets, "GPS"))
        }
    }

    @Test fun `photo illisible jamais envoyee telle quelle`() = runBlocking {
        val cassee = photoGps().copyOf(60)
        partage.recevoir(intent(uri("a.jpg", "image/jpeg", cassee), uri("b.heic", "image/heic", ByteArray(50))))
        assertEquals(2, partage.envoyer(moi, ReadMode.MURMURE).getOrThrow().echecs.size)
        assertTrue(envoyes.isEmpty())
    }

    @Test fun `tailles bornees`() = runBlocking {
        partage.recevoir(intent(uri("gros.bin", "application/zip", ByteArray(Messenger.MAX_MEDIA_BYTES + 1)), uri("vide", "text/plain", ByteArray(0)), uri("ok.bin", "application/zip", ByteArray(100_000) { 3 })))
        val r = partage.envoyer(moi, ReadMode.MURMURE).getOrThrow()
        assertEquals(listOf(0, 1), r.echecs.map { it.index })
        assertArrayEquals(ByteArray(100_000) { 3 }, envoyes.single().second)
        assertEquals("application/zip ok.bin", envoyes.single().third)
        partage.recevoir(intent(*Array(14) { uri("f$it", "text/plain", ByteArray(1)) }))
        val c = partage.contenu().getOrThrow()
        assertEquals(PartageEntrant.MAX_PIECES to 4, c.elements.size to c.refuses)
        partage.recevoir(intent(texte = "x".repeat(4001)))
        assertEquals(1, partage.contenu().getOrThrow().refuses)
        partage.recevoir(intent(texte = "x".repeat(4000)))
        assertEquals(0, partage.contenu().getOrThrow().refuses)
    }

    @Test fun `video transcodee, fichier temporaire efface meme en cas d echec`() = runBlocking {
        val mp4 = ByteArray(4) + "ftypisom".toByteArray() + ByteArray(40)
        for (panne in listOf(false, true)) {
            enPanne = panne
            partage.recevoir(intent(uri("v.mp4", "application/octet-stream", mp4)))
            assertEquals(if (panne) 0 else 1, partage.envoyer(moi, ReadMode.MURMURE).getOrThrow().envoyes)
        }
        assertEquals(2, videos.size)
        assertTrue(videos.none { it.exists() })
        assertTrue(envoyes.isEmpty())
    }

    @Test fun `nature d apres le contenu`() {
        fun n(s: String, mime: String = "") = Nature.de(s.toByteArray(Charsets.ISO_8859_1), mime)
        assertEquals(PartageEntrant.Type.PHOTO, n("0000ftypheic", "video/mp4"))
        assertEquals(PartageEntrant.Type.PHOTO, n("II*\u0000", "application/pdf"))
        assertEquals(PartageEntrant.Type.PHOTO, n("RIFF0000WEBP"))
        assertEquals(PartageEntrant.Type.VIDEO, n("0000ftypqt  ", "application/pdf"))
        assertEquals(PartageEntrant.Type.VIDEO, n("0000ftypisom", "audio/mpeg"))
        assertEquals(PartageEntrant.Type.VIDEO, n("\u001AE\u00DF\u00A3"))
        assertEquals(PartageEntrant.Type.FICHIER, n("0000ftypM4A ", "audio/mp4"))
        assertEquals(PartageEntrant.Type.FICHIER, n("%PDF-1.7", "application/pdf"))
        assertEquals(PartageEntrant.Type.PHOTO, n("inconnu", "image/x-raw"))
        assertEquals(PartageEntrant.Type.FICHIER, n(""))
    }

    @Test fun `plusieurs destinataires, echecs par element et par destinataire`() = runBlocking {
        val lea = Destination.Contact("lea")
        val cercle = Destination.Cercle("batignolles")
        refuse = lea
        val mp4 = ByteArray(4) + "ftypisom".toByteArray() + ByteArray(40)
        partage.recevoir(intent(uri("a.pdf", "application/pdf", ByteArray(5) { 1 }), uri("vide", "text/plain", ByteArray(0)), uri("v.mp4", "video/mp4", mp4), texte = "salut"))
        val pas = mutableListOf<Pair<Int, Int>>()
        val r = partage.envoyer(listOf(moi, lea, cercle, moi), ReadMode.SOUFFLE) { n, t -> pas += n to t }.getOrThrow()
        // Texte : léa échoue. PDF : léa échoue. Fichier vide : échec pour les trois. Vidéo : les trois.
        assertEquals(listOf(0 to lea, 1 to lea, 2 to moi, 2 to lea, 2 to cercle), r.echecs.map { it.index to it.destination })
        assertEquals(12 - 5, r.envoyes)
        assertEquals("doublon retiré", listOf(moi, lea, cercle), vers.take(3))
        assertEquals("transcodée une seule fois", 1, preparations)
        assertTrue(videos.none { it.exists() })
        assertEquals(0 to 12, pas.first())
        assertEquals(11 to 12, pas.last())
        assertTrue(pas.zipWithNext().all { (a, b) -> b.first >= a.first })
        assertFalse(partage.disponible.value)
    }

    @Test fun `nombre de destinataires borne, le partage n est pas perdu`() = runBlocking {
        partage.recevoir(intent(texte = "x"))
        assertTrue(partage.envoyer(emptyList<Destination>(), ReadMode.MURMURE).isFailure)
        assertTrue(partage.envoyer((0..PartageEntrant.MAX_DESTINATIONS).map { Destination.Contact("c$it") }, ReadMode.MURMURE).isFailure)
        assertTrue(textes.isEmpty())
        assertEquals(1, partage.envoyer(moi, ReadMode.MURMURE).getOrThrow().envoyes)
    }

    @Test fun `apercu seulement deverrouille, seulement une vraie photo`() = runBlocking {
        partage.recevoir(intent(uri("a.jpg", "image/jpeg", photoGps()), uri("b.jpg", "image/jpeg", "%PDF-1.7".toByteArray()), texte = "t"))
        verrouille = true
        assertEquals(null, partage.apercu(1))
        verrouille = false
        assertNotNull(partage.apercu(1))
        assertEquals("texte", null, partage.apercu(0))
        assertEquals("hors limites", null, partage.apercu(9))
        uidFichier = Process.myUid()
        assertEquals("fichier de Luzelle", null, partage.apercu(1))
    }

    @Test fun `un nouveau partage remplace le precedent et previent l ecran`() = runBlocking {
        partage.recevoir(intent(texte = "un"))
        val n = partage.numero.value
        partage.recevoir(intent(texte = "deux"))
        assertEquals(n + 1, partage.numero.value)
        assertEquals("deux", partage.contenu().getOrThrow().elements.single().texte)
    }

    @Test fun `entree declaree, sans raccourci de contact expose au systeme`() {
        val m = listOf("src/main/AndroidManifest.xml", "app/src/main/AndroidManifest.xml").map(::File).first { it.exists() }.readText()
        val alias = assertNotNullEt(Regex("<activity-alias[\\s\\S]*?</activity-alias>").find(m)?.value)
        assertTrue(alias.contains("android:name=\".PartageEntrant\""))
        assertTrue(alias.contains("android:enabled=\"true\""))
        assertFalse(m.contains("android.app.shortcuts"))
        assertFalse(m.contains("chooser_target_service"))
    }
    private fun assertNotNullEt(s: String?): String { assertNotNull(s); return s!! }
}
