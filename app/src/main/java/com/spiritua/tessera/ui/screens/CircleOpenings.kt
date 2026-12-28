package com.spiritua.tessera.ui.screens

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.spiritua.tessera.R
import com.spiritua.tessera.audio.VoicePlayer
import com.spiritua.tessera.circles.CircleEngine
import com.spiritua.tessera.circles.CircleMessage
import com.spiritua.tessera.circles.CircleMessageInfo
import com.spiritua.tessera.data.ChatMessage
import com.spiritua.tessera.data.DemoMedia
import com.spiritua.tessera.data.Kind
import com.spiritua.tessera.di.AppContainer
import com.spiritua.tessera.domain.LocalExpiry
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.messaging.ContenuTexte
import com.spiritua.tessera.messaging.SealedContent
import com.spiritua.tessera.puzzle.BitmapLoader
import com.spiritua.tessera.puzzle.PuzzleEngine
import com.spiritua.tessera.security.AccountState
import com.spiritua.tessera.security.BiometricGate
import com.spiritua.tessera.security.InputRules
import com.spiritua.tessera.ui.components.TriLettres
import com.spiritua.tessera.ui.emoji.EmojiOnly
import com.spiritua.tessera.ui.emoji.LucioleEmoji
import com.spiritua.tessera.ui.emoji.rememberEmojiCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Type d'une pièce jointe de Cercle ; null : texte ou sondage. */
internal fun CircleMessage.pieceJointe(): Kind? = when (info.kind) {
    SealedContent.IMAGE -> Kind.IMAGE
    SealedContent.VOICE -> Kind.VOICE
    SealedContent.FILE -> Kind.FILE
    SealedContent.VIDEO -> Kind.VIDEO
    else -> null
}

/** Pièce jointe d'un Cercle pour l'écran d'ouverture des conversations à deux (OpenMessageScreen). */
internal fun sourceCercle(container: AppContainer, messageId: String): SourceOuverture? {
    val engine = container.circles
    val m = engine.store.message(messageId) ?: return null
    val kind = m.pieceJointe() ?: return null
    return SourceOuverture(
        message = ChatMessage(
            m.id, m.circleId, m.from == container.account.state.value.uid, kind, m.mode, m.sentAt,
            LocalExpiry(m.sentAt, m.sentAt, SystemClock.elapsedRealtime()), opened = m.opened, media = m.media, remote = true,
            fileName = m.info.fileName, mime = m.info.mime, size = m.info.size,
        ),
        de = engine.store.circle(m.circleId)?.handleOf(m.from) ?: "?",
        lire = { engine.openMedia(m.id).getOrNull() },
        lireVideo = { engine.openVideo(m.id).getOrNull() },
        noterOuvert = { engine.store.markOpened(m.id) },
        consommer = { engine.store.consumeSingleView(m.id) },
    )
}

/** Ce qui est ouvert à l'écran dans la conversation d'un Cercle. */
internal class OuverturesCercle(
    val textes: Map<String, TexteOuvert>,
    val photos: Map<String, PhotoEnPuzzle>,
    val claires: Map<String, PhotoClaire>,
    val voix: VoixOuverte?,
    val emojis: (CircleMessage) -> List<LucioleEmoji>?,
    /** Vrai si [CircleMessage] peut s'ouvrir maintenant. */
    val peutOuvrir: (CircleMessage) -> Boolean,
    /** Ouvre, met en pause ou rebrouille. */
    val basculer: (String) -> Unit,
    val sauter: (String, Float) -> Unit,
    /** Autocollant montré sans l'ouvrir. */
    val autocollant: (CircleMessage) -> ContenuTexte.Autocollant?,
)

/** Contrôle avant d'ouvrir : la suite reçoit faux si l'empreinte est refusée. */
internal typealias Porte = (suite: (Boolean) -> Unit) -> Unit

/** Empreinte si elle est activée ; jamais en mode simple. */
@Composable
internal fun rememberPorte(account: AccountState): Porte {
    val context = LocalContext.current
    val actuel by rememberUpdatedState(account)
    return remember(context) {
        { suite ->
            val activity = context.fragmentActivity()
            if (!actuel.simpleMode && actuel.biometricEnabled && activity != null && BiometricGate.isAvailable(activity)) BiometricGate.prompt(activity, suite)
            else suite(true)
        }
    }
}

/**
 * Mêmes règles qu'en conversation à deux (rememberTextesOuverts, OpenMessageScreen) : biométrie si elle est activée,
 * « ouvert » noté AVANT l'affichage, durée du mode, clé d'un Éclair détruite après son unique vue ou en quittant
 * l'écran, rebrouillage par le Guetteur. Une photo Éclair, ou « Regarder avec le cercle », s'ouvre en plein écran.
 */
@Composable
internal fun rememberOuverturesCercle(engine: CircleEngine, circleId: String, account: AccountState, listState: LazyListState, porte: Porte, onPleinEcran: (String) -> Unit, onStatus: (String?) -> Unit): OuverturesCercle {
    val store = engine.store
    val me = account.uid
    val simple = account.simpleMode
    val simpleActuel by rememberUpdatedState(simple)
    val scope = rememberCoroutineScope()
    val largeur = with(LocalDensity.current) { 230.dp.toPx() }.toInt().coerceIn(200, 640)
    val textes = remember(circleId) { mutableStateMapOf<String, TexteOuvert>() }
    val photos = remember(circleId) { mutableStateMapOf<String, PhotoEnPuzzle>() }
    val claires = remember(circleId) { mutableStateMapOf<String, PhotoClaire>() }
    var voix by remember(circleId) { mutableStateOf<VoixOuverte?>(null) }
    val lecture = remember(circleId) { arrayOfNulls<Job>(1) }
    val enCours = remember(circleId) { HashSet<String>() }
    /** Éclairs dont l'unique vue est commencée. */
    val uneVue = remember(circleId) { mutableStateMapOf<String, Boolean>() }

    fun ferme(m: CircleMessage): Boolean = m.mode.singleView && (m.from == me || (m.opened && m.id !in uneVue))
    fun finVue(id: String) { if (uneVue.remove(id) != null) store.consumeSingleView(id) }

    fun fermerTexte(id: String) {
        val o = textes[id] ?: return
        if (o.clair == null) return
        textes[id] = TexteOuvert(o.cipher, null, 0, o.revision)
        finVue(id)
        scope.launch { delay(TriLettres.FERMETURE_MS); textes.remove(id) }
    }
    fun fermerPhoto(id: String) { photos.remove(id)?.moteur?.release(); finVue(id) }
    fun fermerVoix() {
        val v = voix ?: return
        voix = null
        lecture[0]?.cancel() // la voix en clair est effacée avec la lecture
        finVue(v.id)
    }

    /** Vérifie, demande l'empreinte, note l'ouverture, puis [lire]. [auto] : ouverture silencieuse du mode simple. */
    fun ouvrir(m: CircleMessage, auto: Boolean = false, lire: suspend () -> Unit) {
        if (ferme(m)) { onStatus(Tr.s(R.string.eclair_ce_message_ne_ouvre)); return }
        if (!enCours.add(m.id)) return
        fun go() {
            if (m.from != me) {
                if (m.mode.singleView) uneVue[m.id] = true
                store.markOpened(m.id)
            }
            scope.launch { try { lire() } finally { enCours.remove(m.id) } }
        }
        if (auto) go() else porte { ok -> if (ok) go() else { enCours.remove(m.id); onStatus(Tr.s(R.string.ouverture_annulee)) } }
    }

    /** Compte à rebours du mode ; [encore] faux l'arrête, [suspendu] le fait repartir du début. */
    suspend fun compter(m: CircleMessage, avance: Long, encore: () -> Boolean, suspendu: () -> Boolean = { false }, afficher: (Int?) -> Unit, fin: () -> Unit) {
        val total = (m.mode.windowMs / 1000).toInt()
        var echeance = SystemClock.elapsedRealtime() + avance + m.mode.windowMs
        while (encore()) {
            if (suspendu()) { echeance = SystemClock.elapsedRealtime() + m.mode.windowMs; afficher(null) } else {
                val reste = ((echeance - SystemClock.elapsedRealtime() + 999) / 1000).toInt().coerceAtMost(total)
                if (reste <= 0) { fin(); break }
                afficher(reste)
            }
            delay(250)
        }
    }

    /** Texte actuel du magasin, avec le chiffré et la version relevés AVANT la lecture : au pire il est relu une fois de trop. */
    suspend fun lireTexte(id: String, secondes: Int): TexteOuvert? {
        val m = store.message(id) ?: return null
        val cipher = m.media?.ciphertext ?: return null
        val clair = withContext(Dispatchers.Default) {
            when (val c = engine.lire(id).getOrNull()) {
                is ContenuTexte.Texte -> InputRules.displayText(c.texte)
                is ContenuTexte.Autocollant -> Tr.s(R.string.autocollant) // Éclair seulement : les autres se montrent sans s'ouvrir
                else -> null
            }
        } ?: return null
        return TexteOuvert(cipher, clair, secondes, m.info.revision)
    }

    /** Modifié pendant qu'il est ouvert : le nouveau texte remplace l'ancien, sans prolonger la lecture. */
    suspend fun actualiser(id: String) {
        while (true) {
            val o = textes[id]?.takeIf { it.clair != null } ?: return
            val m = store.message(id)
            if (m?.info?.revision == o.revision) return
            val neuf = lireTexte(id, 0)
            if (neuf == null) { fermerTexte(id); return } // effacé entre-temps : jamais l'ancienne version
            val encore = textes[id]?.takeIf { it.clair != null } ?: return // refermé entre-temps
            textes[id] = TexteOuvert(neuf.cipher, neuf.clair, encore.secondes, neuf.revision)
        }
    }

    fun ouvrirTexte(m: CircleMessage, auto: Boolean = false) {
        if (m.media == null) return
        ouvrir(m, auto) {
            val o = lireTexte(m.id, if (auto) -1 else (m.mode.windowMs / 1000).toInt())
            if (o == null) { if (!auto) onStatus(Tr.s(R.string.dechiffrement_impossible)); return@ouvrir }
            if (auto && !simpleActuel) return@ouvrir // retour en sécurité entre-temps
            if (!auto) onStatus(null)
            enCours.remove(m.id)
            textes[m.id] = o
            actualiser(m.id)
            if (auto) return@ouvrir
            compter(
                m, TriLettres.DUREE_MS.toLong(), { textes[m.id]?.clair != null },
                afficher = { r -> textes[m.id]?.let { t -> if (r != null && t.clair != null && t.secondes != r) textes[m.id] = TexteOuvert(t.cipher, t.clair, r, t.revision) } },
            ) { fermerTexte(m.id) }
        }
    }

    LaunchedEffect(circleId) {
        store.messages.collect { textes.keys.toList().forEach { actualiser(it) } }
    }

    fun ouvrirPhoto(m: CircleMessage) {
        val cipher = m.media?.ciphertext ?: return
        ouvrir(m) {
            onStatus(Tr.s(R.string.cr_ouverture))
            val plain = engine.openMedia(m.id).getOrNull()
            val marque = "@${account.handle.ifBlank { Tr.s(R.string.watermark_me) }} · ${SimpleDateFormat("dd/MM HH:mm", Locale.FRANCE).format(Date())}"
            val pret = plain?.let { p ->
                withContext(Dispatchers.Default) {
                    try {
                        runCatching {
                            BitmapLoader.decodeRecue(p, maxDim = largeur * 2)?.let { b ->
                                val ratio = (b.width / b.height.toFloat()).coerceIn(0.7f, 1.6f)
                                val h = (largeur / ratio).toInt()
                                val image: Bitmap = rogner(b, largeur, h)
                                b.recycle()
                                PuzzleEngine(largeur, h, 80).let { e ->
                                    e.prepare(cipher)
                                    e.watermark = marque
                                    e.reveal(image, SystemClock.uptimeMillis())
                                    PhotoEnPuzzle(e, ratio)
                                }
                            }
                        }.getOrNull()
                    } finally {
                        p.fill(0)
                    }
                }
            }
            if (pret == null) { onStatus(Tr.s(R.string.dechiffrement_impossible_piece_jointe_ex)); return@ouvrir }
            onStatus(null)
            enCours.remove(m.id)
            photos[m.id] = pret
            compter(m, TriLettres.DUREE_MS.toLong(), { photos[m.id] === pret }, afficher = { r -> if (r != null) pret.secondes = r }) { fermerPhoto(m.id) }
        }
    }

    fun ouvrirVoix(m: CircleMessage) = ouvrir(m) {
        onStatus(Tr.s(R.string.cr_ouverture))
        val plain = engine.openMedia(m.id).getOrNull()
        if (plain == null) { onStatus(Tr.s(R.string.dechiffrement_impossible_piece_jointe_ex)); return@ouvrir }
        val pcm = DemoMedia.bytesToShorts(plain)
        plain.fill(0)
        onStatus(null)
        enCours.remove(m.id)
        fermerVoix() // un seul vocal à la fois
        lateinit var v: VoixOuverte
        v = VoixOuverte(m.id, VoicePlayer.Commande {
            scope.launch {
                v.enPause = true
                v.avance = 0f
                if (m.mode.singleView && voix === v) fermerVoix() // Éclair : une seule écoute
            }
        })
        voix = v
        lecture[0] = scope.launch { try { VoicePlayer.play(pcm, v.commande) { v.avance = it } } finally { pcm.fill(0) } }
        // Une écoute n'est jamais coupée : le compte à rebours ne court qu'en pause ou à la fin.
        compter(m, 0L, { voix === v }, suspendu = { !v.enPause || (simpleActuel && !m.mode.singleView) }, afficher = { v.secondes = it }) { fermerVoix() }
    }

    /** Photo du mode simple, réduite à la taille de la bulle. */
    fun chargerPhoto(m: CircleMessage) {
        PhotosClaires.get(m.id)?.let { claires[m.id] = it; return }
        if (!enCours.add(m.id)) return
        if (m.from != me) store.markOpened(m.id)
        scope.launch {
            val bmp = engine.openMedia(m.id).getOrNull()?.let { p ->
                withContext(Dispatchers.Default) { runCatching { BitmapLoader.decodeRecue(p, maxDim = 720) }.getOrNull() }.also { p.fill(0) }
            }
            // Un échec n'est pas réessayé en boucle : l'identifiant reste dans [enCours] jusqu'au prochain passage.
            if (bmp == null || !simpleActuel) return@launch
            enCours.remove(m.id)
            claires[m.id] = PhotoClaire(bmp).also { PhotosClaires.put(m.id, it) }
        }
    }

    // Messages faits seulement d'emojis : dessinés sans puzzle ; être à l'écran vaut ouverture.
    val catalogue = rememberEmojiCatalog()
    val lus = remember(circleId, catalogue) { HashMap<String, List<LucioleEmoji>?>() }
    val emojis: (CircleMessage) -> List<LucioleEmoji>? = { m ->
        val cle = m.id + "/" + m.info.revision // un message modifié est relu
        if (m.system || !m.info.modifiable || m.media == null) null
        else (if (cle in lus) lus[cle] else EmojiOnly.of(m.media).also { lus[cle] = it })
            ?.takeIf { EmojiOnly.visible(m.from == me, m.mode, m.opened, m.id in uneVue) }
    }

    // Autocollants : même règle que les emojis (le dessin ne dit rien de privé) ; un Éclair reste scellé.
    val colles = remember(circleId) { HashMap<String, ContenuTexte.Autocollant?>() }
    val autocollant: (CircleMessage) -> ContenuTexte.Autocollant? = { m ->
        if (!m.info.autocollant || m.mode.singleView || m.media == null) null
        else if (m.id in colles) colles[m.id]
        else (engine.lire(m.id).getOrNull() as? ContenuTexte.Autocollant).also { colles[m.id] = it }
    }

    LaunchedEffect(circleId, simple, catalogue) {
        if (simple) {
            photos.keys.toList().forEach { fermerPhoto(it) }
        } else {
            claires.clear()
            enCours.clear()
            textes.filterValues { it.secondes < 0 }.keys.toList().forEach { fermerTexte(it) }
        }
        // Éléments réellement à l'écran seulement (LazyColumn en compose d'autres à l'avance).
        combine(
            snapshotFlow { listState.layoutInfo.visibleItemsInfo.map { it.key } },
            store.messages.map { l -> l.filter { it.circleId == circleId }.sumOf { it.info.revision } }.distinctUntilChanged(),
        ) { cles, _ -> cles }.collect { cles ->
            for (k in cles) {
                val m = (k as? String)?.let { store.message(it) } ?: continue
                if (m.system) continue
                if (m.info.kind == CircleMessageInfo.POLL || autocollant(m) != null) { store.markOpened(m.id); continue }
                if (emojis(m) != null) {
                    if (m.from == me || m.opened) continue
                    if (m.mode.singleView) {
                        uneVue[m.id] = true
                        scope.launch {
                            delay(m.mode.windowMs)
                            lus.keys.removeAll { it.startsWith(m.id + "/") }
                            fermerTexte(m.id) // devenu un texte ouvert entre-temps : même fin, pas de seconde vue
                            finVue(m.id)
                        }
                    }
                    store.markOpened(m.id)
                    continue
                }
                if (!simple || m.media == null || m.mode.singleView) continue
                if (m.info.modifiable && m.id !in textes) ouvrirTexte(m, auto = true)
                if (m.info.kind == SealedContent.IMAGE && m.id !in claires) chargerPhoto(m)
            }
        }
    }

    Surveiller(photos.isNotEmpty() || textes.values.any { it.clair != null && it.secondes >= 0 }) {
        photos.keys.toList().forEach { fermerPhoto(it) }
        textes.filterValues { it.clair != null && it.secondes >= 0 }.keys.toList().forEach { fermerTexte(it) }
    }

    DisposableEffect(circleId) {
        // Écran quitté ou appli verrouillée : plus aucun clair, l'unique vue d'un Éclair est terminée.
        onDispose {
            lecture[0]?.cancel()
            voix = null
            photos.values.forEach { it.moteur.release() }
            photos.clear()
            textes.clear()
            claires.clear()
            uneVue.keys.toList().forEach { runCatching { store.consumeSingleView(it) } }
            uneVue.clear()
        }
    }

    return OuverturesCercle(
        textes, photos, claires, voix, emojis,
        peutOuvrir = { m ->
            // Comme à deux : je relis mes textes, pas mes pièces jointes ; un Éclair ne se rouvre pas.
            m.media != null && !m.system && !ferme(m) && autocollant(m) == null && (m.from != me || m.info.kind == CircleMessageInfo.TEXT)
        },
        basculer = basculer@{ id ->
            val m = store.message(id) ?: return@basculer
            when (m.info.kind) {
                CircleMessageInfo.TEXT -> {
                    val o = textes[id]
                    if (o == null) ouvrirTexte(m) else if (o.secondes >= 0) fermerTexte(id)
                }
                SealedContent.IMAGE -> when {
                    id in photos -> fermerPhoto(id)
                    id in claires || m.mode.singleView || account.peekReveal || simple -> onPleinEcran(id)
                    else -> ouvrirPhoto(m)
                }
                SealedContent.VOICE -> {
                    val v = voix?.takeIf { it.id == id }
                    if (v == null) ouvrirVoix(m) else { v.enPause = !v.enPause; v.commande?.enPause = v.enPause }
                }
                SealedContent.VIDEO, SealedContent.FILE -> onPleinEcran(id)
                else -> Unit
            }
        },
        sauter = { id, x -> voix?.takeIf { it.id == id }?.let { v -> v.avance = x.coerceIn(0f, 1f); v.commande?.saut = x } },
        autocollant = autocollant,
    )
}
