package com.spiritua.tessera.partage

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Process
import android.provider.OpenableColumns
import android.system.Os
import androidx.core.content.IntentCompat
import com.spiritua.tessera.R
import com.spiritua.tessera.data.Kind
import com.spiritua.tessera.domain.ReadMode
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.media.MediaPrep
import com.spiritua.tessera.media.VideoPrep
import com.spiritua.tessera.messaging.Messenger
import com.spiritua.tessera.security.InputRules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.FileDescriptor
import java.io.InputStream

/** Où envoyer : une conversation à deux ou un Cercle. */
sealed interface Destination {
    data class Contact(val uid: String) : Destination
    data class Cercle(val id: String) : Destination
}

/** Envois réels (Messenger, CircleEngine), séparés pour les tests. Chaque appel lève une exception en cas d'échec. */
interface EnvoiPartage {
    suspend fun texte(d: Destination, texte: String, mode: ReadMode)
    suspend fun piece(d: Destination, kind: Kind, octets: ByteArray, mime: String, nom: String, mode: ReadMode)
    suspend fun video(d: Destination, video: VideoPrep.Prepared, mode: ReadMode)
}

/**
 * Contenu reçu du menu « Partager » d'Android (docs/SECURITE.md § 22).
 *
 * À l'arrivée, rien n'est lu : seuls le texte et les adresses content:// sont gardés, en mémoire, 10 min au plus.
 * [contenu] et [envoyer] exigent l'appli déverrouillée. Les adresses viennent d'une appli inconnue : tout ce qui
 * pourrait désigner un fichier de Luzelle est refusé, le type annoncé n'est jamais cru.
 */
class PartageEntrant(
    private val context: Context,
    private val verrouille: () -> Boolean,
    private val envoi: EnvoiPartage,
    private val preparerVideo: suspend (Uri) -> VideoPrep.Prepared = { VideoPrep.prepare(context, it) },
    private val proprietaire: (FileDescriptor) -> Int = { Os.fstat(it).st_uid },
    private val horloge: () -> Long = System::currentTimeMillis,
) {
    enum class Type { TEXTE, PHOTO, VIDEO, FICHIER }

    /** Pour l'écran de choix. [type] et [nom] d'une pièce sont ceux annoncés par l'autre appli, à titre indicatif. */
    data class Element(val type: Type, val texte: String? = null, val nom: String? = null)
    data class Contenu(val elements: List<Element>, val refuses: Int)
    class Echec(val index: Int, val destination: Destination, val cause: Throwable)
    /** [envoyes] : envois réussis, un par élément ET par destinataire. */
    class Bilan(val envoyes: Int, val echecs: List<Echec>)

    private class Attente(val texte: String?, val uris: List<Uri>, val refuses: Int, val at: Long) {
        val taille get() = uris.size + if (texte == null) 0 else 1
    }

    @Volatile private var attente: Attente? = null
    private val _disponible = MutableStateFlow(false)
    /** Vrai si un partage attend. Après déverrouillage, l'écran lit [contenu] puis propose les destinataires. */
    val disponible: StateFlow<Boolean> = _disponible.asStateFlow()

    private val _numero = MutableStateFlow(0)
    /** Avance à chaque partage reçu : un nouveau partage remplace celui que l'écran montrait. */
    val numero: StateFlow<Int> = _numero.asStateFlow()

    /** Appelé par MainActivity. Ignore tout ce qui n'est pas passé par l'entrée « Partager » déclarée au manifeste. */
    fun recevoir(intent: Intent?): Boolean {
        if (intent == null || intent.component?.className != ENTREE || intent.action !in ACTIONS) return false
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return false
        // Un Intent hostile peut contenir des objets impossibles à relire : jamais d'arrêt de l'appli.
        val a = runCatching { lire(intent) }.getOrNull() ?: Attente(null, emptyList(), 1, horloge())
        attente = if (a.taille + a.refuses == 0) Attente(null, emptyList(), 1, a.at) else a
        _disponible.value = true
        _numero.value++
        return true
    }

    private fun lire(intent: Intent): Attente {
        val brut = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
        // Un caractère de trop suffit pour savoir que le texte est trop long : il est alors refusé, pas coupé.
        val texte = brut?.let { InputRules.cleanText(it, InputRules.MESSAGE_MAX + 1) }?.takeIf { it.isNotEmpty() }
        val long = texte != null && texte.length > InputRules.MESSAGE_MAX
        val annonces: List<Uri> = if (intent.action == Intent.ACTION_SEND_MULTIPLE) {
            IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        } else {
            listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
        }.distinct()
        val sures = annonces.take(MAX_PIECES).filter { sure(it) }
        return Attente(texte.takeIf { !long }, sures, annonces.size - sures.size + if (long) 1 else 0, horloge())
    }

    /** content:// d'une AUTRE appli seulement (ni file://, ni ressource, ni fournisseur interne de Luzelle). */
    private fun sure(uri: Uri): Boolean {
        if (uri.scheme != "content" || uri.isOpaque) return false
        // « 10@autorité » désigne un autre profil : on juge l'autorité réelle.
        val autorite = uri.encodedAuthority?.let { Uri.decode(it) }?.substringAfterLast('@').orEmpty()
        if (autorite.isEmpty() || autorite.startsWith(context.packageName)) return false
        val chemin = uri.pathSegments
        if (chemin.any { s -> s == ".." || s.contains("../") }) return false
        return context.packageManager.resolveContentProvider(autorite, 0)?.packageName != context.packageName
    }

    private fun exiger(): Attente {
        check(!verrouille()) { Tr.s(R.string.partage_verrouille) }
        return attente?.takeIf { horloge() - it.at in 0..VALIDITE_MS } ?: run {
            oublier()
            throw IllegalStateException(Tr.s(R.string.partage_expire))
        }
    }

    /** Ce qui sera envoyé, pour l'écran de choix. Échoue si l'appli est verrouillée ou si le partage a expiré. */
    suspend fun contenu(): Result<Contenu> = runCatching {
        val a = exiger()
        withContext(Dispatchers.IO) {
            val pieces = a.uris.map { u ->
                val mime = runCatching { context.contentResolver.getType(u) }.getOrNull().orEmpty()
                val type = when { mime.startsWith("image/") -> Type.PHOTO; mime.startsWith("video/") -> Type.VIDEO; else -> Type.FICHIER }
                Element(type, nom = nom(u))
            }
            Contenu(listOfNotNull(a.texte?.let { Element(Type.TEXTE, texte = it) }) + pieces, a.refuses)
        }
    }

    /**
     * Petite image d'une photo partagée, pour l'aperçu : en mémoire seulement, appli déverrouillée. [index] : place dans
     * [Contenu.elements]. Null pour tout le reste (la nature est lue dans le fichier, pas dans le type annoncé).
     */
    suspend fun apercu(index: Int, maxDim: Int = 900): Bitmap? = runCatching {
        val a = exiger()
        val uri = a.uris.getOrNull(index - if (a.texte == null) 0 else 1) ?: return null
        withContext(Dispatchers.IO) {
            val mime = context.contentResolver.getType(uri).orEmpty()
            val octets = ouvrir(uri) { flux ->
                val tete = lireTete(flux)
                if (Nature.de(tete, mime) == Type.PHOTO) lireTout(tete, flux, MAX_PHOTO) else null
            } ?: return@withContext null
            try { MediaPrep.image(octets, maxDim) } finally { octets.fill(0) }
        }
    }.getOrNull()

    suspend fun envoyer(d: Destination, mode: ReadMode, avant: (Int, Int) -> Unit = { _, _ -> }): Result<Bilan> = envoyer(listOf(d), mode, avant)

    /**
     * Envoie tout, dans l'ordre, à chaque destination ([MAX_DESTINATIONS] au plus) ; un échec n'arrête pas les suivants.
     * Chaque élément n'est lu et préparé qu'une fois, puis scellé à part pour chacun. Le partage est oublié ensuite.
     * [avant] : envois déjà traités (à partir de 0) et total.
     */
    suspend fun envoyer(destinations: List<Destination>, mode: ReadMode, avant: (Int, Int) -> Unit = { _, _ -> }): Result<Bilan> = runCatching {
        val cibles = destinations.distinct()
        require(cibles.size in 1..MAX_DESTINATIONS) { Tr.s(R.string.partage_trop_de_destinataires, MAX_DESTINATIONS) }
        val a = exiger()
        oublier() // un seul envoi par partage, même si l'écran appelle deux fois
        val echecs = ArrayList<Echec>()
        val total = a.taille * cibles.size
        var traites = 0
        /** Un envoi par destination ; [i] : élément. */
        suspend fun chacun(i: Int, action: suspend (Destination) -> Unit) {
            for (d in cibles) {
                avant(traites, total)
                try {
                    action(d)
                } catch (e: Throwable) {
                    // Écran quitté : on s'arrête. Un délai réseau dépassé est un échec comme un autre.
                    currentCoroutineContext().ensureActive()
                    echecs += Echec(i, d, e)
                }
                traites++
            }
        }
        /** Lecture ou préparation impossible : rien n'est parti, l'élément échoue pour tous. */
        suspend fun element(i: Int, action: suspend () -> Unit) {
            val debut = traites
            avant(traites, total)
            try {
                action()
            } catch (e: Throwable) {
                currentCoroutineContext().ensureActive()
                if (traites == debut) {
                    cibles.forEach { echecs += Echec(i, it, e) }
                    traites += cibles.size
                }
            }
        }
        val texte = a.texte
        if (texte != null) element(0) { chacun(0) { d -> envoi.texte(d, texte, mode) } }
        a.uris.forEachIndexed { n, uri ->
            val i = n + if (texte == null) 0 else 1
            element(i) { piece(uri, mode) { action -> chacun(i, action) } }
        }
        Bilan(total - echecs.size, echecs)
    }

    /** Annulation, verrouillage, fin d'envoi. */
    fun oublier() {
        attente = null
        _disponible.value = false
    }

    // ------------------------------------------------------------------ Lecture

    private fun nom(uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null
        }
    }.getOrNull().let { InputRules.fileName(it) }

    /** Ouvre la pièce et refuse un descripteur qui appartient à Luzelle (un fournisseur peut mentir sur son adresse). */
    private fun <T> ouvrir(uri: Uri, bloc: (InputStream) -> T): T {
        val fd = context.contentResolver.openAssetFileDescriptor(uri, "r") ?: throw IllegalStateException(Tr.s(R.string.fichier_illisible_2))
        return fd.use {
            check(proprietaire(it.fileDescriptor) != Process.myUid()) { Tr.s(R.string.partage_refuse) }
            it.createInputStream().use(bloc)
        }
    }

    /** Lit et prépare [uri] une fois ; [envoyer] répète l'envoi pour chaque destination. */
    private suspend fun piece(uri: Uri, mode: ReadMode, envoyer: suspend (suspend (Destination) -> Unit) -> Unit) {
        var type = Type.FICHIER
        val octets = withContext(Dispatchers.IO) {
            val mime = context.contentResolver.getType(uri).orEmpty()
            ouvrir(uri) { flux ->
                val tete = lireTete(flux)
                type = Nature.de(tete, mime)
                when (type) {
                    Type.VIDEO -> null // relue en flux par le transcodage, jamais entière en mémoire
                    else -> lireTout(tete, flux, if (type == Type.PHOTO) MAX_PHOTO else Messenger.MAX_MEDIA_BYTES)
                }
            }
        }
        if (octets == null) {
            // Transcodée : ni position, ni date, ni XMP. Le fichier temporaire est réécrit par des zéros puis effacé.
            val v = preparerVideo(uri)
            try {
                envoyer { d -> envoi.video(d, v, mode) }
            } finally {
                withContext(Dispatchers.IO + NonCancellable) { VideoPrep.secureDelete(v.file) }
            }
            return
        }
        var propre: ByteArray? = null
        try {
            check(octets.isNotEmpty()) { Tr.s(R.string.fichier_vide) }
            if (type == Type.PHOTO) {
                // Toujours réencodée (EXIF et GPS disparaissent) ; illisible = refusée, jamais envoyée telle quelle.
                val jpeg = withContext(Dispatchers.Default) { MediaPrep.compressImage(octets) } ?: throw IllegalStateException(Tr.s(R.string.partage_photo_illisible))
                propre = jpeg
                envoyer { d -> envoi.piece(d, Kind.IMAGE, jpeg, "image/jpeg", "photo.jpg", mode) }
            } else {
                val mime = withContext(Dispatchers.IO) { context.contentResolver.getType(uri) } ?: "application/octet-stream"
                val nom = withContext(Dispatchers.IO) { nom(uri) }
                envoyer { d -> envoi.piece(d, Kind.FILE, octets, mime.take(80), nom, mode) }
            }
        } finally {
            octets.fill(0)
            propre?.fill(0)
        }
    }

    private fun lireTete(flux: InputStream): ByteArray {
        val t = ByteArray(Nature.TETE)
        var n = 0
        while (n < t.size) { val k = flux.read(t, n, t.size - n); if (k < 0) break; n += k }
        return t.copyOf(n)
    }

    /** La taille annoncée n'est pas crue : la lecture s'arrête dès que [max] est dépassé. */
    private fun lireTout(tete: ByteArray, flux: InputStream, max: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tete)
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = flux.read(buf)
            if (n < 0) break
            if (out.size() + n > max) throw MediaPrep.TooLargeException()
            out.write(buf, 0, n)
        }
        buf.fill(0)
        return out.toByteArray()
    }

    companion object {
        /** Entrée « Partager » du manifeste (activity-alias) ; écran : ui/screens/PartageScreen. */
        const val ENTREE = "com.spiritua.tessera.PartageEntrant"
        const val MAX_PIECES = 10
        const val MAX_DESTINATIONS = 10
        const val VALIDITE_MS = 10 * 60_000L
        /** Photo d'origine, avant réduction. */
        const val MAX_PHOTO = 40 shl 20
        private val ACTIONS = setOf(Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE)
    }
}

/**
 * Nature réelle d'une pièce, d'après ses premiers octets. Une photo annoncée comme « document » garderait sa position
 * GPS : elle est reconnue et réencodée. Le type annoncé ne sert qu'à être plus prudent, jamais moins.
 */
internal object Nature {
    const val TETE = 32
    private val IMAGES_ISO = setOf("heic", "heix", "heim", "heis", "hevc", "hevx", "mif1", "msf1", "avif", "avis", "crx ")

    fun de(t: ByteArray, mime: String): PartageEntrant.Type {
        fun texte(i: Int, n: Int) = if (t.size >= i + n) String(t, i, n, Charsets.ISO_8859_1) else ""
        fun hex(vararg b: Int) = t.size >= b.size && b.indices.all { (t[it].toInt() and 0xFF) == b[it] }
        val marque = if (texte(4, 4) == "ftyp") texte(8, 4) else null
        val image = hex(0xFF, 0xD8, 0xFF) || hex(0x89, 0x50, 0x4E, 0x47) || texte(0, 4) == "GIF8" || texte(0, 2) == "BM" ||
            (texte(0, 4) == "RIFF" && texte(8, 4) == "WEBP") || marque in IMAGES_ISO ||
            hex(0x49, 0x49, 0x2A, 0x00) || hex(0x4D, 0x4D, 0x00, 0x2A) || hex(0x49, 0x49, 0x2B, 0x00) // TIFF, DNG et autres RAW
        val video = (marque != null && marque !in IMAGES_ISO && !marque.startsWith("M4A") && !marque.startsWith("M4B")) ||
            hex(0x1A, 0x45, 0xDF, 0xA3) || texte(4, 4) in setOf("moov", "mdat", "wide", "free") || (texte(0, 4) == "RIFF" && texte(8, 4) == "AVI ")
        return when {
            image -> PartageEntrant.Type.PHOTO
            mime.startsWith("audio/") && !video -> PartageEntrant.Type.FICHIER
            video || mime.startsWith("video/") -> PartageEntrant.Type.VIDEO
            mime.startsWith("image/") -> PartageEntrant.Type.PHOTO
            else -> PartageEntrant.Type.FICHIER
        }
    }
}
