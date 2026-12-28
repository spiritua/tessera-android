package com.spiritua.tessera.fleurs

import com.spiritua.tessera.circles.Direct
import com.spiritua.tessera.crypto.MediaCipher
import com.spiritua.tessera.crypto.SegmentedCipher
import com.spiritua.tessera.data.Contact
import com.spiritua.tessera.fleurs.ReglesFleurs.Tour
import com.spiritua.tessera.media.SealedVideo
import com.spiritua.tessera.media.VideoPrep
import com.spiritua.tessera.messaging.SealedContent
import com.spiritua.tessera.security.InputRules
import com.spiritua.tessera.transport.Ids
import com.spiritua.tessera.transport.InboxItem
import com.spiritua.tessera.transport.Schema
import com.spiritua.tessera.transport.Transport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/** Ce que le moteur attend de la messagerie (canal scellé à deux). */
interface CanalFleurs {
    fun moi(): String
    fun monNom(): String
    fun monAnimal(): String
    fun contact(uid: String): Contact?
    fun contacts(): List<Contact>
    /** Refuse si le contact n'est plus actif, est bloqué ou a changé de clé ; [retrait] : accepté vers un contact bloqué. */
    suspend fun envoyer(uid: String, content: SealedContent, retrait: Boolean = false): Result<Unit>
}

class CanalDirect(private val d: Direct) : CanalFleurs {
    override fun moi() = d.me()
    override fun monNom() = d.myHandle()
    override fun monAnimal() = d.myAnimal()
    override fun contact(uid: String) = d.vault.contact(uid)
    override fun contacts() = d.vault.contacts.value
    override suspend fun envoyer(uid: String, content: SealedContent, retrait: Boolean): Result<Unit> {
        val c = d.vault.contact(uid)
        if (!retrait || c == null || !c.blocked) return d.send(uid, content).map { }
        return runCatching {
            d.guard()
            check(!c.keyChanged) { "clé changée" }
            d.messages.sendContent(uid, d.b64d.decode(c.ak ?: error("clé d'accès inconnue")), content, d.b64d.decode(c.ik)).getOrThrow()
            Unit
        }
    }
}

/**
 * Anneaux et fleurs (docs/FLEURS.md). Tout passe par le canal scellé à deux déjà en place : le serveur ne voit que des
 * enveloppes et des pièces jointes chiffrées, comme pour un message. Une fleur publique n'est pas publiée : chaque
 * propriétaire l'envoie, scellée, à ses propres contacts.
 */
class FleursMoteur(
    private val canal: CanalFleurs,
    private val transport: Transport,
    /** Magasin scellé ; lève une exception tant que le coffre local est verrouillé. */
    private val charger: () -> String?,
    private val garder: (String) -> Unit,
    private val fichiers: FichiersFleurs,
    private val horloge: () -> Long = System::currentTimeMillis,
    /** Demande un passage même si l'appli se ferme (tâche de fond). */
    private val reveilFond: () -> Unit = {},
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val b64: Base64.Encoder = Base64.getEncoder()
    private val b64d: Base64.Decoder = Base64.getDecoder()
    private val verrou = Any()
    @Volatile private var lu = false

    private val _etat = MutableStateFlow(EtatFleurs())
    val etat: StateFlow<EtatFleurs> = _etat

    private val reveil = Channel<Unit>(Channel.CONFLATED)
    private val travail = Mutex()
    /** Reprises espacées après un échec réseau (en mémoire). */
    private val echecs = ConcurrentHashMap<String, Pair<Int, Long>>()
    /** Première lecture du magasin depuis le lancement. */
    @Volatile private var eveil = Long.MAX_VALUE
    /** Fleurs à l'écran : leurs images sont téléchargées. */
    private val demandees: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val annulations = ConcurrentHashMap<String, () -> Unit>()

    // ================================================================== État

    /** Relit le magasin s'il ne l'a pas encore été (coffre local déverrouillé). Faux : toujours verrouillé. */
    fun ensureLoaded(): Boolean = synchronized(verrou) {
        if (!lu) {
            val s = runCatching(charger).getOrElse { return false }
            _etat.value = s?.let { runCatching { json.decodeFromString(EtatFleurs.serializer(), it) }.getOrNull() } ?: EtatFleurs()
            lu = true
            eveil = horloge()
        }
        true
    }

    private fun changer(f: (EtatFleurs) -> EtatFleurs) {
        synchronized(verrou) {
            if (!ensureLoaded()) return
            val avant = _etat.value
            val apres = ranger(f(avant), horloge())
            if (apres != avant) {
                // Disque plein : l'état vit en mémoire, la prochaine écriture le reprendra.
                runCatching { garder(json.encodeToString(EtatFleurs.serializer(), apres)) }
                _etat.value = apres
            }
        }
    }

    private fun changerFleur(id: String, f: (Fleur) -> Fleur) = changer { e ->
        val x = e.fleurs[id] ?: return@changer e
        e.copy(fleurs = e.fleurs + (id to f(x)))
    }

    /** Fait éclore, faner et disparaître ce qui doit l'être. */
    internal fun ranger(e0: EtatFleurs, now: Long): EtatFleurs {
        val fleurs = LinkedHashMap(e0.fleurs)
        val liens = LinkedHashMap<String, Lien>()
        val avances = LinkedHashMap(e0.avances.filterValues { now - it.le < 3_600_000L })
        for ((uid, lien0) in e0.liens) {
            var lien = lien0
            while (true) {
                val t = ReglesFleurs.classer(lien.petales).firstOrNull() ?: break
                val fini = t.fane(now)
                val perdu = t.perdu(now) && now >= t.finAnneau + ReglesFleurs.SURSIS_MS && now - eveil >= ReglesFleurs.EVEIL_MS
                if (!fini && !perdu) break
                if (fini) fleurs.remove(idFleur(t, uid))
                val ids = t.petales.map { it.id }.toSet()
                lien = Lien(
                    lien.petales.filterNot { it.id in ids },
                    lien.parties + (if (fini) 1 else 0),
                    maxOf(lien.depuis, if (t.plein) t.petales.last().at else t.finAnneau - 1),
                )
            }
            liens[uid] = lien
            var rang = lien.parties
            val vivantes = HashSet<String>()
            for (t in ReglesFleurs.classer(lien.petales)) {
                if (!t.eclos(now)) continue
                rang++
                val id = idFleur(t, uid)
                vivantes += id
                val f = fleurs[id] ?: avances.remove(id).let { Fleur(id, lien = uid, ouiLui = it?.oui, rangLui = it?.rang ?: 0) }
                fleurs[id] = if (f.publique) f else accorder(f.copy(numero = rang, eclosion = t.eclosion()), t, uid)
            }
            // Un pétale arrivé en retard a changé les tours : une fleur jamais montrée se refait autrement.
            fleurs.values.removeAll { it.lien == uid && !it.publique && it.id !in vivantes }
        }
        fleurs.values.removeAll { now >= it.fane || (it.lien != null && it.lien !in liens) }
        val vifs = e0.depots.filter { it.cibles.isNotEmpty() && now - it.creeA < ReglesFleurs.ANNEAU_MS }
        val envois = e0.envois.filter { now - it.creeA < ReglesFleurs.ANNEAU_MS }
        return e0.copy(liens = liens.filterValues { it != Lien() }, fleurs = fleurs, depots = vifs, envois = envois, avances = avances)
    }

    /** Publique dès que tous ceux dont on voit les images ont dit oui ; ce qui est montré est alors figé. */
    private fun accorder(f: Fleur, t: Tour<Petale>, uid: String): Fleur {
        val auteurs = t.petales.map { it.de }.toSet()
        val moi = canal.moi()
        val sur = ReglesFleurs.accordSur(t.petales)
        // Un pétale est arrivé après mon oui : ce ne sont plus les images que j'avais approuvées.
        if (f.ouiMoi != null && f.ouiMoi != sur) return f.copy(ouiMoi = null)
        val ok = f.lien == uid && (moi !in auteurs || f.ouiMoi == sur) && (uid !in auteurs || f.ouiLui == sur)
        if (!ok) return f
        val public = if (moi in auteurs) canal.contacts().filter { actif(it) && it.uid != uid }.map { it.uid } else emptyList()
        return f.copy(publique = true, petales = t.petales, aMontrer = public, audience = emptyList())
    }

    private fun idFleur(t: Tour<Petale>, uid: String) = ReglesFleurs.idFleur(t.tete.id, canal.moi(), uid)

    private fun actif(c: Contact?) = c != null && c.status == Contact.ACTIVE && !c.blocked && !c.keyChanged
    private fun actif(uid: String) = actif(canal.contact(uid))

    private fun petalesDe(e: EtatFleurs, f: Fleur): List<Petale> {
        if (f.petales.isNotEmpty()) return f.petales
        val uid = f.lien ?: return emptyList()
        return ReglesFleurs.classer(e.liens[uid]?.petales.orEmpty()).firstOrNull { idFleur(it, uid) == f.id }?.petales.orEmpty()
    }

    /** Ai-je des images dans cette fleur ? (droit d'effacer les commentaires et de décider) */
    private fun aMesImages(e: EtatFleurs, f: Fleur) = f.aMoi && petalesDe(e, f).any { it.de == canal.moi() }

    // ================================================================== Pour les écrans

    fun anneau(uid: String, e: EtatFleurs = etat.value, now: Long = horloge()): AnneauVu {
        val c = canal.contact(uid)
        val nom = c?.handle?.let { "@$it" }.orEmpty()
        val lien = e.liens[uid] ?: Lien()
        val tours = ReglesFleurs.classer(lien.petales)
        val cours = tours.lastOrNull()?.takeIf { it.ouvert(now) }
        val moi = canal.moi()
        fun vu(p: Petale, attente: Boolean = false) = PetaleVu(
            p, p.de == moi, if (p.de == moi) canal.monNom() else nom, (if (p.de == moi) canal.monAnimal() else c?.animal).orEmpty(), attente,
        )
        val poses = cours?.petales.orEmpty().map { vu(it) }
        val attente = e.depots.mapNotNull { d -> d.cibles.firstOrNull { it.uid == uid }?.let { vu(d.petale.copy(id = it.petale), true) } }
        return AnneauVu(
            uid, nom, c?.animal.orEmpty(), lien.parties + tours.count { it.eclos(now) } + 1,
            (poses + attente).take(ReglesFleurs.PETALES), cours?.finAnneau,
            efface = if (cours == null && attente.isEmpty()) tours.lastOrNull()?.takeIf { it.perdu(now) }?.petales?.size ?: 0 else 0,
        )
    }

    /** Fleurs du Champ : les non vues d'abord, puis les plus récentes. */
    fun champ(e: EtatFleurs = etat.value, now: Long = horloge()): List<FleurVue> =
        e.fleurs.values.filter { now < it.fane && (it.lien?.let { l -> canal.contact(l)?.blocked == false } ?: it.sources.any(::actif)) }
            .sortedWith(compareBy<Fleur> { it.vue }.thenByDescending { it.eclosion })
            .mapNotNull { vue(e, it) }

    fun fleur(id: String, e: EtatFleurs = etat.value): FleurVue? = e.fleurs[id]?.let { vue(e, it) }

    fun nonVues(e: EtatFleurs = etat.value, now: Long = horloge()): Int = champ(e, now).count { !it.vue }

    private fun vue(e: EtatFleurs, f: Fleur): FleurVue? {
        val moi = canal.moi()
        val petales = petalesDe(e, f)
        if (petales.isEmpty()) return null
        val autre = f.lien?.let { canal.contact(it) }
        fun personne(de: String): Personne = when {
            !f.aMoi -> connu(f.id, f.gens.firstOrNull { it.alias == de } ?: Personne(de, ""))
            de == moi -> Personne(moi, canal.monNom(), canal.monAnimal())
            else -> Personne(de, autre?.handle.orEmpty(), autre?.animal.orEmpty())
        }
        val vus = petales.map { p -> personne(p.de).let { PetaleVu(p, f.aMoi && p.de == moi, "@${it.nom}", it.animal) } }
        val auteurs = petales.map { it.de }.distinct()
        val monAlias = ReglesFleurs.alias(moi, f.id)
        val proprietaire = aMesImages(e, f)
        fun com(c: Commentaire) = CommentaireVu(connu(f.id, Personne(c.auteur, c.nom, c.animal)).let { c.copy(nom = it.nom, animal = it.animal) }, c.auteur == monAlias, !c.efface && (c.auteur == monAlias || proprietaire), f.aMoi && c.id in f.signales)
        val visibles = f.commentaires.filter { it.id !in f.masques }
        val fils = visibles.filter { it.parent == null }.sortedBy { it.at }.mapNotNull { t ->
            val rep = visibles.filter { it.parent == t.id && !it.efface }.sortedBy { it.at }
            if (t.efface && rep.isEmpty()) null else FilCommentaires(com(t), rep.map(::com))
        }
        val maLuciole = monAlias in f.lucioles
        return FleurVue(
            id = f.id,
            gens = auteurs.map { a -> personne(a).let { p -> FleurVue.PetalesDe("@${p.nom}", p.animal, f.aMoi && a == moi, petales.count { it.de == a }) } },
            aMoi = f.aMoi,
            contact = f.lien ?: f.sources.firstOrNull(::actif) ?: f.sources.first(),
            petales = vus,
            numero = f.numero,
            fane = f.fane,
            accord = when {
                f.publique || !f.aMoi -> Accord.PUBLIQUE
                f.nonLui -> Accord.REFUS
                f.ouiMoi != null -> Accord.ATTENTE_LUI
                f.ouiLui == ReglesFleurs.accordSur(petales) && moi in auteurs -> Accord.ATTENTE_MOI
                else -> Accord.AUCUN
            },
            seule = f.aMoi && auteurs == listOf(moi),
            decide = proprietaire,
            vue = f.vue,
            lucioles = if (f.aMoi) f.lucioles.size else f.lucioleAutres + (if (maLuciole) 1 else 0),
            maLuciole = maLuciole,
            commentaires = fils,
        )
    }

    /** Le nom d'un de mes contacts vient de mon carnet, jamais de ce qu'annonce l'expéditeur. */
    private fun connu(fleur: String, p: Personne): Personne =
        canal.contacts().firstOrNull { ReglesFleurs.alias(it.uid, fleur) == p.alias }?.let { Personne(p.alias, it.handle, it.animal.orEmpty()) } ?: p

    /** Photo déchiffrée ; null si elle n'est pas encore arrivée. */
    suspend fun photo(p: Petale): ByteArray? = withContext(Dispatchers.IO) {
        if (p.video) return@withContext null
        val ct = fichiers.lire(p.fichier) ?: return@withContext null
        val cle = b64d.decode(p.cle)
        try { runCatching { MediaCipher.decrypt(ct, cle, b64d.decode(p.nonce), p.aad.toByteArray()) }.getOrNull() } finally { cle.fill(0) }
    }

    /** Vidéo à lire en déchiffrant à la volée ; à fermer. Null si elle n'est pas encore arrivée. */
    suspend fun video(p: Petale): SealedVideo? = withContext(Dispatchers.IO) {
        if (!p.video) return@withContext null
        val ct = fichiers.lire(p.fichier) ?: return@withContext null
        val cle = b64d.decode(p.cle)
        try {
            runCatching { SealedVideo(ct, p.taille, cle, b64d.decode(p.nonce), p.aad.toByteArray(), p.dureeMs, p.largeur, p.hauteur) }.getOrNull()
        } finally { cle.fill(0) }
    }

    fun arrivee(p: Petale): Boolean = fichiers.existe(p.fichier)

    /** Fleurs à l'écran ou juste après : leurs images sont téléchargées. */
    fun demander(ids: Collection<String>) {
        if (demandees.addAll(ids)) reveil.trySend(Unit)
    }

    // ================================================================== Gestes

    /** Photo (JPEG déjà nettoyé) ou vidéo (déjà préparée, 10 s au plus) d'un pétale. */
    sealed interface Brut {
        class Photo(val jpeg: ByteArray, val largeur: Int, val hauteur: Int) : Brut
        class Video(val fichier: File, val dureeMs: Long, val largeur: Int, val hauteur: Int) : Brut
    }

    /**
     * Pose le pétale sur l'Anneau de chacun, séparément. Il apparaît tout de suite et part quelques secondes plus tard,
     * le temps de pouvoir l'annuler. Renvoie de quoi l'[annuler].
     */
    suspend fun poser(uids: List<String>, brut: Brut, texte: String): Result<String> = runCatching {
        val cibles = uids.distinct().filter(::actif)
        check(cibles.isNotEmpty() && ensureLoaded()) { "personne à qui envoyer" }
        val nom = Ids.random()
        val aad = Ids.random()
        val now = horloge()
        val base = Petale(nom, canal.moi(), now, InputRules.cleanText(texte, ReglesFleurs.DESCRIPTION_MAX, multiline = false), cle = "", nonce = "", aad = aad, fichier = nom)
        enEcriture += nom
        try {
        val petale = withContext(Dispatchers.IO) {
            when (brut) {
                is Brut.Photo -> {
                    val s = MediaCipher.encrypt(brut.jpeg, aad.toByteArray())
                    fichiers.ecrire(nom, s.ciphertext)
                    base.copy(cle = b64.encodeToString(s.key), nonce = b64.encodeToString(s.nonce), taille = brut.jpeg.size.toLong(), largeur = brut.largeur, hauteur = brut.hauteur)
                        .also { s.wipeKey() }
                }
                is Brut.Video -> {
                    val taille = brut.fichier.length()
                    require(taille in 1..VideoPrep.MAX_BYTES && brut.dureeMs <= ReglesFleurs.VIDEO_MAX_MS + 1_000) { "vidéo trop longue" }
                    val cle = MediaCipher.newKey()
                    val nonce = SegmentedCipher.newNonce()
                    fichiers.ecrire(nom, brut.fichier.inputStream().buffered(SegmentedCipher.SEGMENT).use { SegmentedCipher.encrypt(it, taille, cle, nonce, aad.toByteArray()) })
                    base.copy(video = true, cle = b64.encodeToString(cle), nonce = b64.encodeToString(nonce), taille = taille, dureeMs = brut.dureeMs, largeur = brut.largeur, hauteur = brut.hauteur)
                        .also { cle.fill(0) }
                }
            }
        }
        changer { e -> e.copy(depots = e.depots + Depot(petale, cibles.map { Depot.Cible(it, Ids.random()) }, now)) }
        } finally { enEcriture -= nom }
        reveil.trySend(Unit)
        reveilFond()
        nom
    }

    /** Retire un pétale pas encore parti, ou un commentaire tout juste effacé. Faux : trop tard. */
    fun annuler(id: String): Boolean {
        annulations.remove(id)?.let { it(); return true }
        var fait = false
        changer { e ->
            fait = e.depots.any { d -> d.petale.id == id && d.cibles.none { it.at > 0 } }
            if (!fait) return@changer e
            e.copy(depots = e.depots.filterNot { it.petale.id == id })
        }
        return fait
    }

    fun vue(id: String) = changerFleur(id) { it.copy(vue = true) }

    /** « La montrer » : mon accord. Publique tout de suite si toutes les images sont à moi. */
    fun montrer(id: String) {
        changer { e ->
            val f = e.fleurs[id] ?: return@changer e
            val lien = f.lien ?: return@changer e
            if (!aMesImages(e, f) || f.publique || f.ouiMoi != null) return@changer e
            val sur = ReglesFleurs.accordSur(petalesDe(e, f))
            val g = f.copy(ouiMoi = sur, nonLui = false, rangMoi = f.rangMoi + 1)
            e.copy(fleurs = e.fleurs + (id to g), envois = e.envois + envoi(lien, FleurWire(FleurWire.OUI, fleur = id, sur = sur, rang = g.rangMoi, vu = g.rangLui)))
        }
        bientot()
    }

    /** La garder entre nous : je refuse la demande de l'autre. */
    fun refuser(id: String) {
        if (etat.value.fleurs[id]?.let { it.ouiLui != null && !it.publique } == true) retirer(id, FleurWire.NON)
    }

    fun remettrePrivee(id: String) {
        val f = etat.value.fleurs[id] ?: return
        if (aMesImages(etat.value, f)) retirer(id, FleurWire.PRIVE)
    }

    private fun retirer(id: String, op: String) {
        changer { e ->
            val f = e.fleurs[id] ?: return@changer e
            val lien = f.lien ?: return@changer e
            val rang = f.rangMoi + 1
            cacher(e, f.copy(rangMoi = rang, retraitMoi = rang)).let { it.copy(envois = it.envois + envoi(lien, FleurWire(op, fleur = id, rang = rang, vu = f.rangLui))) }
        }
        bientot()
    }

    /** De nouveau entre nous : plus aucun accord ne tient, et elle disparaît chez tous ceux à qui je l'ai montrée. */
    private fun cacher(e: EtatFleurs, f: Fleur): EtatFleurs {
        val g = f.copy(
            ouiMoi = null, ouiLui = null, nonLui = false, publique = false, petales = emptyList(),
            audience = emptyList(), aMontrer = emptyList(), etatPour = emptyList(), aRaconter = 0L,
        )
        // Un oui pas encore parti ne doit plus partir.
        val reste = e.envois.filterNot { it.wire.op == FleurWire.OUI && it.wire.fleur == f.id }
        return e.copy(fleurs = e.fleurs + (f.id to g), envois = reste + f.audience.map { envoi(it, FleurWire(FleurWire.RETIREE, fleur = f.id)) })
    }

    /**
     * Avant de bloquer [uid] : nos fleurs communes redeviennent privées partout, et celles que je lui ai montrées
     * disparaissent chez lui. Ensuite, plus aucun retrait ne pourrait passer entre nous.
     */
    suspend fun rompre(uid: String) {
        if (!ensureLoaded()) return
        changer { e ->
            var r = e
            for (f in e.fleurs.values) {
                if (f.lien == uid) {
                    val rang = f.rangMoi + 1
                    r = cacher(r, f.copy(rangMoi = rang, retraitMoi = rang)).let { it.copy(envois = it.envois + envoi(uid, FleurWire(FleurWire.PRIVE, fleur = f.id, rang = rang, vu = f.rangLui))) }
                } else if (uid in f.audience || uid in f.aMontrer) {
                    r = r.copy(
                        fleurs = r.fleurs + (f.id to f.copy(audience = f.audience - uid, aMontrer = f.aMontrer - uid, etatPour = f.etatPour - uid)),
                        envois = if (uid in f.audience) r.envois + envoi(uid, FleurWire(FleurWire.RETIREE, fleur = f.id)) else r.envois,
                    )
                }
            }
            r.copy(depots = r.depots.map { d -> d.copy(cibles = d.cibles.filterNot { it.uid == uid }) })
        }
        withTimeoutOrNull(8_000) { travail.withLock { envoyerPetits() } }
        bientot()
    }

    /** Pose ou reprend ma luciole. */
    fun luciole(id: String) {
        val f = etat.value.fleurs[id] ?: return
        val alias = ReglesFleurs.alias(canal.moi(), id)
        val oui = alias !in f.lucioles
        changerFleur(id) { raconterBientot(it.copy(lucioles = if (oui) it.lucioles + alias else it.lucioles - alias)) }
        reagir(f, FleurWire(FleurWire.LUCIOLE, fleur = id, oui = oui))
    }

    fun commenter(id: String, texte: String, parent: String?): Boolean {
        val f = etat.value.fleurs[id] ?: return false
        val t = InputRules.cleanText(texte, ReglesFleurs.COMMENTAIRE_MAX)
        val alias = ReglesFleurs.alias(canal.moi(), id)
        if (t.isBlank() || f.commentaires.count { it.auteur == alias } >= ReglesFleurs.COMMENTAIRES_PAR_PERSONNE) return false
        val tete = parent?.let { p -> f.commentaires.firstOrNull { it.id == p } }
        val prive = f.aMoi && (!f.publique || tete?.prive == true)
        val c = Commentaire(Ids.random(), tete?.let { it.parent ?: it.id }, alias, canal.monNom(), canal.monAnimal(), t, horloge(), prive = prive)
        changerFleur(id) { raconterBientot(it.copy(commentaires = it.commentaires + c)) }
        reagir(f, FleurWire(FleurWire.COMMENTAIRE, fleur = id, com = c.id, parent = c.parent, texte = t, prive = prive))
        return true
    }

    /** Efface un commentaire (le mien, ou n'importe lequel si la fleur porte mes images). Annulable quelques secondes. */
    fun effacer(id: String, com: String): String? {
        val f = etat.value.fleurs[id] ?: return null
        val c = f.commentaires.firstOrNull { it.id == com && !it.efface } ?: return null
        if (c.auteur != ReglesFleurs.alias(canal.moi(), id) && !aMesImages(etat.value, f)) return null
        val partira = horloge() + ReglesFleurs.ANNULER_MS + 500
        changerFleur(id) { raconterBientot(sansCommentaire(it, com), partira) }
        val envoi = reagir(f, FleurWire(FleurWire.EFFACER, fleur = id, com = com), partira)
        val jeton = Ids.random()
        annulations[jeton] = {
            changer { e -> e.copy(envois = e.envois.filterNot { it.id == envoi }) }
            changerFleur(id) { x -> raconterBientot(x.copy(commentaires = x.commentaires.map { if (it.id == com) c else it })) }
        }
        return jeton
    }

    private fun sansCommentaire(f: Fleur, com: String) =
        f.copy(commentaires = f.commentaires.map { if (it.id == com) it.copy(texte = "", efface = true) else it }, signales = f.signales - com)

    /**
     * Cache un commentaire tout de suite et prévient ceux qui peuvent l'effacer. Renvoie son auteur s'il est un de mes
     * contacts : l'écran propose alors le signalement complet.
     */
    fun signaler(id: String, com: String): String? {
        val f = etat.value.fleurs[id] ?: return null
        val c = f.commentaires.firstOrNull { it.id == com } ?: return null
        changerFleur(id) { it.copy(masques = (it.masques + com).distinct()) }
        reagir(f, FleurWire(FleurWire.SIGNALER, fleur = id, com = com))
        return canal.contacts().firstOrNull { ReglesFleurs.alias(it.uid, id) == c.auteur }?.uid
    }

    /** Envoie une réaction à qui de droit : l'autre propriétaire, ou le contact qui m'a montré la fleur. */
    private fun reagir(f: Fleur, w: FleurWire, pasAvant: Long = 0L): String? =
        (f.lien ?: f.sources.firstOrNull(::actif))?.let { envoyer(it, w, pasAvant) }

    private fun envoyer(uid: String, w: FleurWire, pasAvant: Long = 0L): String {
        val x = envoi(uid, w, pasAvant)
        // Luciole posée, reprise, reposée hors ligne : seul le dernier geste part.
        changer { e ->
            val reste = if (w.op != FleurWire.LUCIOLE) e.envois
            else e.envois.filterNot { it.uid == uid && it.wire.op == w.op && it.wire.fleur == w.fleur && it.wire.auteur?.alias == w.auteur?.alias }
            e.copy(envois = reste + x)
        }
        bientot()
        return x.id
    }

    private fun envoi(uid: String, w: FleurWire, pasAvant: Long = 0L) = Envoi(Ids.random(), uid, w, horloge(), pasAvant)

    private fun bientot() {
        reveil.trySend(Unit)
        reveilFond()
    }

    private fun raconterBientot(f: Fleur, quand: Long = horloge()): Fleur =
        if (f.aMoi && f.publique) f.copy(aRaconter = maxOf(1L, if (f.aRaconter == 0L) quand else maxOf(f.aRaconter, quand))) else f

    // ================================================================== Réception

    /** Contenu reçu d'un expéditeur authentifié. Renvoie vrai si cela mérite une notification (nouveau pétale). */
    fun recevoir(item: InboxItem, from: String, content: SealedContent): Boolean {
        if (content.kind != KIND || canal.contact(from)?.status != Contact.ACTIVE) return false
        val w = content.ext?.let { runCatching { json.decodeFromString(FleurWire.serializer(), it) }.getOrNull() } ?: return false
        // D'un contact bloqué ou dont la clé a changé, seul un retrait est accepté : il ne fait que rendre privé.
        if (!actif(from) && w.op !in RETRAITS) return false
        return try { traiter(w, from, item.sentAt) } finally { reveil.trySend(Unit) }
    }

    private fun traiter(w: FleurWire, from: String, recu: Long): Boolean {
        val serveur = if (recu > 0) recu else horloge()
        if (w.op == FleurWire.PETALE) return recevoirPetale(w, from, serveur)
        if (w.op == FleurWire.HEURE) { recevoirHeure(w, from); return false }
        val id = w.fleur?.takeIf { ReglesFleurs.ID.matches(it) } ?: return false
        if (w.op == FleurWire.FLEUR) { recevoirFleur(w, id, from, serveur); return false }
        changer { it } // éclosions en retard
        val f = etat.value.fleurs[id]
        if (f == null) {
            if (w.op in DECISIONS && etat.value.liens[from]?.petales?.any { ReglesFleurs.idFleur(it.id, canal.moi(), from) == id } == true) changer { e ->
                if (w.rang <= (e.avances[id]?.rang ?: 0)) e
                else e.copy(avances = e.avances + (id to Avance(w.sur.takeIf { w.op == FleurWire.OUI }, w.rang, horloge())))
            }
            return false
        }
        if (f.aMoi) recevoirChezMoi(w, f, from) else if (from in f.sources) recevoirDeSource(w, f, from)
        return false
    }

    private fun recevoirPetale(w: FleurWire, from: String, serveur: Long): Boolean {
        val p = w.petale?.let { lire(it, from, ReglesFleurs.heure(it.at, serveur)) } ?: return false
        var neuf = false
        var gardee = 0L
        changer { e ->
            val lien = e.liens[from] ?: Lien()
            lien.petales.firstOrNull { it.id == p.id && it.de == from }?.let { gardee = it.at }
            // Un identifiant déjà pris ailleurs mélangerait deux Anneaux.
            if (e.liens.values.any { l -> l.petales.any { it.id == p.id } } || p.at <= lien.depuis || lien.petales.size >= ReglesFleurs.PETALES_PAR_LIEN ||
                lien.petales.any { it.blob == p.blob } || lien.petales.sumOf { it.taille } + p.taille > ReglesFleurs.OCTETS_PAR_LIEN
            ) return@changer e
            neuf = true
            gardee = p.at
            var l = lien.copy(petales = lien.petales + p)
            // Même numéro des deux côtés, même si un téléphone a été réinstallé ou a manqué un Anneau.
            val rang = ReglesFleurs.classer(l.petales).takeWhile { t -> t.petales.none { it.id == p.id } }.count { it.eclos(p.at) } + l.parties + 1
            if (w.numero in (rang + 1)..NUMERO_MAX) l = l.copy(parties = l.parties + w.numero - rang)
            e.copy(liens = e.liens + (from to l))
        }
        // Son horloge est fausse, ou l'envoi a été refait plus tard : on s'accorde sur l'heure que j'ai retenue.
        if (gardee != 0L && gardee != w.petale.at && (neuf || heuresDites.add(p.id))) envoyer(from, FleurWire(FleurWire.HEURE, com = p.id, at = gardee))
        return neuf
    }

    /** Pétales reçus en double dont l'heure a été redite une fois. */
    private val heuresDites: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val gestesLuciole = ConcurrentHashMap<String, Int>()

    private fun recevoirHeure(w: FleurWire, from: String) = changer { e ->
        val lien = e.liens[from] ?: return@changer e
        e.copy(liens = e.liens + (from to lien.copy(petales = lien.petales.map {
            if (it.id == w.com && it.de == canal.moi() && !it.corrige && w.at in it.at - ReglesFleurs.ANNEAU_MS..it.at + ReglesFleurs.ANNEAU_MS) it.copy(at = w.at, corrige = true) else it
        })))
    }

    private fun recevoirFleur(w: FleurWire, id: String, from: String, serveur: Long) {
        val now = horloge()
        val gens = w.gens.orEmpty().take(2).mapNotNull(::lirePersonne)
        val petales = w.petales.orEmpty().take(ReglesFleurs.PETALES)
            .mapNotNull { x -> x.de.takeIf { d -> gens.any { it.alias == d } }?.let { lire(x, it, x.at) } }
        // Une fleur dure 24 h au plus à partir de maintenant, quoi qu'annonce l'expéditeur.
        val eclosion = minOf(w.eclosion, serveur + ReglesFleurs.HORLOGE_MS)
        // Seul quelqu'un qui a des images dans la fleur peut la montrer, et sous de vrais noms pour ceux que je connais.
        val source = ReglesFleurs.alias(from, id)
        val faux = gens.any { g -> g.alias == ReglesFleurs.alias(canal.moi(), id) || canal.contacts().any { it.handle.equals(g.nom, true) && ReglesFleurs.alias(it.uid, id) != g.alias } }
        if (faux || petales.none { it.de == source } || petales.size < ReglesFleurs.MINIMUM || petales.map { it.id }.toSet().size != petales.size || now >= eclosion + ReglesFleurs.FLEUR_MS) return
        changer { e ->
            val f = e.fleurs[id]
            when {
                f?.aMoi == true -> e
                f != null -> if (from in f.sources || f.gens.none { it.alias == source }) e else e.copy(fleurs = e.fleurs + (id to f.copy(sources = f.sources + from)))
                else -> {
                    val siennes = e.fleurs.values.filter { it.sources == listOf(from) }.sortedByDescending { it.eclosion }
                    val trop = siennes.drop(ReglesFleurs.FLEURS_PAR_SOURCE - 1).map { it.id }.toSet()
                    e.copy(fleurs = e.fleurs - trop + (id to Fleur(id, sources = listOf(from), gens = gens, petales = petales, eclosion = eclosion)))
                }
            }
        }
    }

    /** Nouvelles d'une fleur qu'un contact m'a montrée. */
    private fun recevoirDeSource(w: FleurWire, f: Fleur, from: String) {
        when (w.op) {
            FleurWire.RETIREE -> changer { e ->
                val reste = f.sources - from
                e.copy(fleurs = if (reste.isEmpty()) e.fleurs - f.id else e.fleurs + (f.id to f.copy(sources = reste)))
            }
            FleurWire.ETAT -> {
                val moi = ReglesFleurs.alias(canal.moi(), f.id)
                val recus = w.commentaires.orEmpty().take(ReglesFleurs.COMMENTAIRES_MAX).mapNotNull(::lireCommentaire).distinctBy { it.id }
                    // Personne n'écrit en mon nom : un commentaire de moi, je le connais déjà.
                    .filter { it.auteur != moi || f.commentaires.any { c -> c.id == it.id } }
                changerFleur(f.id) { x ->
                    val ids = recus.map { it.id }.toSet()
                    // Les miens pas encore arrivés chez la source restent affichés ; ce que j'ai effacé le reste.
                    val miens = x.commentaires.filter { it.auteur == moi }
                    val effaces = miens.filter { it.efface }.map { it.id }.toSet()
                    x.copy(
                        lucioleAutres = w.lucioles.coerceIn(0, 100_000),
                        commentaires = recus.map { if (it.id in effaces) it.copy(texte = "", efface = true) else it } + miens.filter { it.id !in ids },
                    )
                }
            }
        }
    }

    /** Réaction à une fleur à moi : de l'autre propriétaire (parfois au nom d'un de ses contacts) ou d'un de mes contacts. */
    private fun recevoirChezMoi(w: FleurWire, f: Fleur, from: String) {
        val autre = from == f.lien
        if (!autre && !(f.publique && from in f.audience)) return
        val sesImages = autre && petalesDe(etat.value, f).any { it.de == from }
        when (w.op) {
            FleurWire.OUI, FleurWire.NON, FleurWire.PRIVE -> if (sesImages) changer { e ->
                val x = e.fleurs[f.id] ?: return@changer e
                if (w.rang <= x.rangLui) return@changer e
                val g = x.copy(rangLui = w.rang)
                when {
                    w.op == FleurWire.PRIVE || (w.op == FleurWire.NON && g.publique) -> cacher(e, g)
                    w.op == FleurWire.NON -> cacher(e, g).let { r -> r.copy(fleurs = r.fleurs + (f.id to r.fleurs.getValue(f.id).copy(nonLui = x.ouiMoi != null))) }
                    // Ce oui est parti avant d'avoir vu mon dernier retrait : il ne compte pas.
                    w.vu < g.retraitMoi || g.publique -> e.copy(fleurs = e.fleurs + (f.id to g))
                    // Une demande me la remontre.
                    else -> e.copy(fleurs = e.fleurs + (f.id to g.copy(ouiLui = w.sur, nonLui = false, vue = g.vue && g.ouiMoi != null)))
                }
            }
            FleurWire.LUCIOLE, FleurWire.COMMENTAIRE, FleurWire.EFFACER, FleurWire.SIGNALER -> {
                val c = canal.contact(from)
                val direct = Personne(ReglesFleurs.alias(from, f.id), InputRules.singleLine(c?.handle.orEmpty(), NOM_MAX), c?.animal.orEmpty())
                val relaye = if (autre) w.auteur?.let { lirePersonne(it) ?: return } else null
                // Personne ne peut écrire en mon nom, ni au nom de l'autre propriétaire.
                if (relaye != null && (relaye.alias == ReglesFleurs.alias(canal.moi(), f.id) || !f.publique)) return
                val qui = relaye ?: direct
                if (w.op == FleurWire.LUCIOLE && gestesLuciole.merge("${f.id}/${qui.alias}", 1, Int::plus)!! > ReglesFleurs.GESTES_LUCIOLE) return
                if (!appliquer(w, f.id, qui, sesImages, prive = autre && relaye == null && w.prive)) return
                if (!autre) f.lien?.let { envoyer(it, w.copy(auteur = qui, prive = false)) }
            }
        }
    }

    private fun appliquer(w: FleurWire, id: String, qui: Personne, proprietaire: Boolean, prive: Boolean): Boolean {
        var fait = false
        changerFleur(id) { f ->
            val apres = when (w.op) {
                FleurWire.LUCIOLE -> f.copy(lucioles = if (w.oui) (f.lucioles + qui.alias).distinct().takeLast(LUCIOLES_MAX) else f.lucioles - qui.alias)
                FleurWire.SIGNALER -> if (f.commentaires.any { it.id == w.com && !it.efface }) f.copy(signales = (f.signales + w.com!!).distinct()) else f
                FleurWire.EFFACER -> {
                    val c = f.commentaires.firstOrNull { it.id == w.com && !it.efface }
                    if (c != null && (c.auteur == qui.alias || proprietaire)) sansCommentaire(f, c.id) else f
                }
                else -> {
                    val texte = InputRules.cleanText(w.texte.orEmpty(), ReglesFleurs.COMMENTAIRE_MAX)
                    val cid = w.com
                    val deLui = f.commentaires.count { it.auteur == qui.alias }
                    if (cid == null || !ReglesFleurs.ID.matches(cid) || texte.isBlank() || f.commentaires.any { it.id == cid } ||
                        deLui >= ReglesFleurs.COMMENTAIRES_PAR_PERSONNE || f.commentaires.size >= ReglesFleurs.COMMENTAIRES_MAX
                    ) f
                    else {
                        val tete = w.parent?.let { p -> f.commentaires.firstOrNull { it.id == p && it.parent == null } }
                        f.copy(commentaires = f.commentaires + Commentaire(cid, tete?.id, qui.alias, qui.nom, qui.animal, texte, horloge(), prive = prive || tete?.prive == true))
                    }
                }
            }
            fait = apres != f
            if (fait && w.op != FleurWire.SIGNALER) raconterBientot(apres) else apres
        }
        return fait
    }

    private fun lirePersonne(p: Personne): Personne? =
        if (!ReglesFleurs.ID.matches(p.alias)) null
        else Personne(p.alias, InputRules.singleLine(p.nom, NOM_MAX).ifBlank { return null }, p.animal.takeIf { ANIMAL.matches(it) }.orEmpty())

    private fun lireCommentaire(c: Commentaire): Commentaire? {
        if (!ReglesFleurs.ID.matches(c.id) || !ReglesFleurs.ID.matches(c.auteur) || c.parent?.let { ReglesFleurs.ID.matches(it) } == false) return null
        val p = lirePersonne(Personne(c.auteur, c.nom, c.animal)) ?: return null
        return Commentaire(c.id, c.parent, c.auteur, p.nom, p.animal, if (c.efface) "" else InputRules.cleanText(c.texte, ReglesFleurs.COMMENTAIRE_MAX), minOf(c.at, horloge()), c.efface)
    }

    private fun lire(x: PetaleWire, de: String, at: Long): Petale? {
        val taille = if (x.video) SegmentedCipher.SEGMENT.toLong() * 256 else TAILLE_PHOTO
        val ok = ReglesFleurs.ID.matches(x.id) && Ids.isValid(x.blob) && Ids.isValid(x.aad) && x.taille in 1..taille &&
            runCatching { b64d.decode(x.cle).size == MediaCipher.KEY_BYTES && b64d.decode(x.nonce).size == MediaCipher.NONCE_BYTES }.getOrDefault(false)
        if (!ok) return null
        return Petale(
            x.id, de, at, InputRules.cleanText(x.texte, ReglesFleurs.DESCRIPTION_MAX, multiline = false), x.video, x.cle, x.nonce, x.aad, x.taille,
            x.dureeMs.coerceIn(0, ReglesFleurs.VIDEO_MAX_MS + 1_000), x.largeur.coerceIn(0, 8_192), x.hauteur.coerceIn(0, 8_192),
            // Nom de fichier tiré ici : jamais choisi par l'expéditeur.
            blob = x.blob, fichier = Ids.random(),
        )
    }

    // ================================================================== Travail (appli ouverte, ou réveil)

    /** Boucle de l'appli ouverte : éclosions, envois, téléchargements. */
    suspend fun run() {
        while (true) {
            // Une erreur (disque plein…) ne doit jamais fermer l'appli : on réessaie plus tard.
            try { travailler() } catch (e: CancellationException) { throw e } catch (e: Exception) { delay(5_000) }
            withTimeoutOrNull(prochain()) { reveil.receive() }
        }
    }

    private fun prochain(): Long {
        val now = horloge()
        val e = etat.value
        val dates = e.depots.map { it.creeA + ReglesFleurs.ANNULER_MS } + e.envois.map { it.pasAvant } + echecs.values.map { it.second }
        return ((dates.filter { it > now }.minOrNull() ?: Long.MAX_VALUE) - now).coerceIn(200L, 20_000L)
    }

    /** Un passage complet. Sans danger si on l'interrompt : ce qui n'est pas parti repartira. */
    suspend fun travailler() = travail.withLock {
        if (!ensureLoaded() || canal.moi().isBlank()) return@withLock
        changer { it }
        annulations.keys.toList().takeIf { it.size > 20 }?.dropLast(20)?.forEach { annulations.remove(it) }
        poserDepots()
        envoyerPetits()
        rapatrier()
        montrerFleurs()
        raconter()
        nettoyer()
    }

    /** Efface les photos et vidéos qui ne servent plus. */
    private fun nettoyer() = synchronized(verrou) {
        val e = _etat.value
        val now = horloge()
        val gardes = e.liens.values.flatMap { l -> ReglesFleurs.classer(l.petales).filterNot { it.fane(now) }.flatMap { it.petales } } +
            e.fleurs.values.flatMap { it.petales } + e.depots.map { it.petale }
        if (enEcriture.isEmpty()) fichiers.garderSeulement(gardes.map { it.fichier }.toSet())
    }

    /** Fichiers écrits dont le pétale n'est pas encore dans l'état. */
    private val enEcriture: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private fun attendre(cle: String): Boolean = (echecs[cle]?.second ?: 0L) > horloge()
    private fun echec(cle: String) {
        val n = (echecs[cle]?.first ?: 0) + 1
        echecs[cle] = n to horloge() + minOf(10 * 60_000L, 5_000L shl minOf(n, 7))
    }

    private suspend fun essayer(cle: String, f: suspend () -> Unit): Boolean {
        if (attendre(cle)) return false
        return try { f(); echecs.remove(cle); true } catch (e: CancellationException) { throw e } catch (e: Exception) { echec(cle); false }
    }

    private suspend fun envoiScelle(uid: String, w: FleurWire, retrait: Boolean = false) {
        canal.envoyer(uid, SealedContent(Ids.random(), KIND, sentAt = horloge(), ext = json.encodeToString(FleurWire.serializer(), w)), retrait).getOrThrow()
    }

    private fun changerDepot(nom: String, f: (List<Depot.Cible>) -> List<Depot.Cible>) =
        changer { e -> e.copy(depots = e.depots.map { x -> if (x.petale.id == nom) x.copy(cibles = f(x.cibles)) else x }) }

    private suspend fun poserDepots() {
        for (d in etat.value.depots) {
            val nom = d.petale.id
            if (horloge() < d.creeA + ReglesFleurs.ANNULER_MS || attendre("d$nom")) continue
            // Contact bloqué ou supprimé entre-temps : son pétale est abandonné.
            changerDepot(nom) { l -> l.filter { actif(it.uid) } }
            fun cibles() = etat.value.depots.firstOrNull { it.petale.id == nom }?.cibles.orEmpty()
            essayer("d$nom") {
                for (groupe in cibles().filter { it.blob == null }.map { it.uid }.chunked(Schema.MAX_BLOB_READERS)) {
                    val ct = withContext(Dispatchers.IO) { fichiers.lire(d.petale.fichier) } ?: throw IllegalStateException("fichier absent")
                    val blob = transport.uploadBlob(ct, { _, _ -> }, groupe).getOrThrow()
                    changerDepot(nom) { l -> l.map { if (it.uid in groupe) it.copy(blob = blob) else it } }
                }
                var erreur: Exception? = null
                for (uid in cibles().map { it.uid }) {
                    // Heure notée AVANT l'envoi : un nouvel essai porte la même, et l'annulation n'est plus possible.
                    changerDepot(nom) { l -> l.map { if (it.uid == uid && it.at == 0L) it.copy(at = horloge()) else it } }
                    val c = cibles().firstOrNull { it.uid == uid } ?: continue
                    val p = d.petale.copy(id = c.petale, at = c.at, blob = c.blob ?: continue)
                    try {
                        envoiScelle(uid, FleurWire(FleurWire.PETALE, petale = enFil(p, ""), numero = anneau(uid).numero))
                        changer { e ->
                            val l = e.liens[uid] ?: Lien()
                            e.copy(
                                liens = e.liens + (uid to l.copy(petales = l.petales + p)),
                                depots = e.depots.map { x -> if (x.petale.id == nom) x.copy(cibles = x.cibles.filterNot { it.uid == uid }) else x },
                            )
                        }
                    } catch (e: CancellationException) { throw e } catch (e: Exception) { erreur = e }
                }
                erreur?.let { throw it }
            }
        }
    }

    private fun enFil(p: Petale, de: String) =
        PetaleWire(p.id, de, p.at, p.texte, p.video, p.blob!!, p.cle, p.nonce, p.aad, p.taille, p.dureeMs, p.largeur, p.hauteur)

    private suspend fun envoyerPetits() {
        val now = horloge()
        // Un échec arrête la file de ce contact : l'ordre (poser, reprendre, effacer) compte.
        val arretes = HashSet<String>()
        for (x in etat.value.envois) {
            if (x.uid in arretes) continue
            if (x.pasAvant > now) { arretes += x.uid; continue }
            // Annulé pendant ce passage.
            if (etat.value.envois.none { it.id == x.id }) continue
            val c = canal.contact(x.uid)
            val retrait = x.wire.op in RETRAITS
            // Clé changée : un retrait attend que la nouvelle clé soit acceptée. Autre envoi vers un contact inactif : abandonné.
            if (retrait && c?.keyChanged == true) { arretes += x.uid; continue }
            if ((actif(c) || (retrait && c != null)) && !essayer("e${x.uid}") { envoiScelle(x.uid, x.wire, retrait) }) { arretes += x.uid; continue }
            changer { e -> e.copy(envois = e.envois.filterNot { it.id == x.id }) }
        }
    }

    private suspend fun rapatrier() {
        val e = etat.value
        val now = horloge()
        val voulus = e.liens.values.flatMap { l -> ReglesFleurs.classer(l.petales).filterNot { it.perdu(now) }.flatMap { it.petales } } +
            e.fleurs.values.filter { !it.aMoi && it.id in demandees }.flatMap { it.petales }
        for (p in voulus) {
            val blob = p.blob ?: continue
            if (fichiers.existe(p.fichier)) continue
            essayer("b$blob") {
                val ct = transport.downloadBlob(blob).getOrThrow()
                val attendu = if (p.video) SegmentedCipher.ciphertextSize(p.taille) else p.taille + ETIQUETTE
                check(ct.size.toLong() == attendu) { "taille inattendue" }
                withContext(Dispatchers.IO) { fichiers.ecrire(p.fichier, ct) }
                _arrivees.value++
            }
        }
    }

    private val _arrivees = MutableStateFlow(0)
    /** Change à chaque photo ou vidéo arrivée : les écrans la relisent. */
    val arrivees: StateFlow<Int> = _arrivees

    private suspend fun aDeLaPlace(cle: String, cout: Int): Boolean {
        if (attendre(cle)) return false
        val ok = runCatching { transport.unitesUtilisees()?.resteAssez(cout) }.getOrNull() ?: true
        // Les messages passent d'abord : une fleur publique n'utilise jamais plus de la moitié du quota d'envoi.
        if (!ok) echecs[cle] = 0 to horloge() + 60_000L
        return ok
    }

    /** Envoie une fleur publique à mes contacts : images rechiffrées avec des clés neuves, sans lien visible avec l'Anneau. */
    private suspend fun montrerFleurs() {
        for (f in etat.value.fleurs.values.filter { it.publique && it.aMontrer.isNotEmpty() }) {
            val cle = "m${f.id}"
            // Un ancien retrait pas encore parti effacerait la fleur montrée de nouveau : il passe d'abord.
            if (etat.value.envois.any { it.wire.op == FleurWire.RETIREE && it.wire.fleur == f.id }) continue
            for (groupe in f.aMontrer.chunked(Schema.MAX_BLOB_READERS)) {
                val prets = f.petales.filter { fichiers.existe(it.fichier) }
                // Une image manque encore : on l'attend un peu avant de montrer la fleur sans elle.
                if (prets.size < f.petales.size && horloge() < f.eclosion + 3_600_000L || prets.size < ReglesFleurs.MINIMUM) break
                val vivants = groupe.filter(::actif)
                if (!aDeLaPlace(cle, prets.size + vivants.size)) break
                val fait = essayer(cle) {
                    if (vivants.isNotEmpty()) {
                        val petales = prets.map { recopier(it, f.id, vivants) }
                        val gens = prets.map { it.de }.distinct().map { de ->
                            val c = canal.contact(de)
                            if (de == canal.moi()) Personne(ReglesFleurs.alias(de, f.id), canal.monNom(), canal.monAnimal())
                            else Personne(ReglesFleurs.alias(de, f.id), c?.handle.orEmpty(), c?.animal.orEmpty())
                        }
                        for (uid in vivants) {
                            // Inscrit AVANT l'envoi : même si l'accusé se perd, un retrait lui parviendra.
                            var encore = false
                            changerFleur(f.id) { x -> encore = x.publique; if (encore) x.copy(audience = (x.audience + uid).distinct()) else x }
                            if (!encore) return@essayer
                            envoiScelle(uid, FleurWire(FleurWire.FLEUR, fleur = f.id, gens = gens, petales = petales, eclosion = f.eclosion))
                            changerFleur(f.id) { x ->
                                if (!x.publique) x else x.copy(aMontrer = x.aMontrer - uid, etatPour = if (rienADire(x)) x.etatPour else (x.etatPour + uid).distinct())
                            }
                        }
                    }
                    changerFleur(f.id) { x -> x.copy(aMontrer = x.aMontrer - groupe.toSet()) }
                }
                if (!fait || etat.value.fleurs[f.id]?.publique != true) break
            }
        }
    }

    private fun rienADire(f: Fleur) = f.lucioles.isEmpty() && f.commentaires.none { !it.prive }

    private suspend fun recopier(p: Petale, fleur: String, lecteurs: List<String>): PetaleWire = withContext(Dispatchers.IO) {
        val ct = fichiers.lire(p.fichier) ?: throw IllegalStateException("fichier absent")
        val ancienne = b64d.decode(p.cle)
        val clair = if (p.video) {
            SegmentedCipherLecture.tout(ct, p.taille, ancienne, b64d.decode(p.nonce), p.aad.toByteArray())
        } else MediaCipher.decrypt(ct, ancienne, b64d.decode(p.nonce), p.aad.toByteArray())
        ancienne.fill(0)
        val aad = Ids.random()
        val s = try {
            if (p.video) {
                val cle = MediaCipher.newKey()
                val nonce = SegmentedCipher.newNonce()
                MediaCipher.Sealed(cle, nonce, SegmentedCipher.encrypt(clair.inputStream(), p.taille, cle, nonce, aad.toByteArray()))
            } else MediaCipher.encrypt(clair, aad.toByteArray())
        } finally { clair.fill(0) }
        val blob = transport.uploadBlob(s.ciphertext, { _, _ -> }, lecteurs).getOrThrow()
        enFil(p.copy(id = ReglesFleurs.alias(p.id, fleur), blob = blob, cle = b64.encodeToString(s.key), nonce = b64.encodeToString(s.nonce), aad = aad), ReglesFleurs.alias(p.de, fleur))
            .also { s.wipeKey() }
    }

    /** Lucioles et commentaires d'une fleur publique, racontés à ceux à qui JE l'ai montrée. */
    private suspend fun raconter() {
        val now = horloge()
        changer { e ->
            val dus = e.fleurs.values.filter { it.publique && it.aRaconter in 1..now && it.etatPour.isEmpty() && now - it.raconteeLe >= ReglesFleurs.ENTRE_NOUVELLES_MS }
            if (dus.isEmpty()) return@changer e
            var jetons = if (e.jetonsLe == 0L) ReglesFleurs.JETONS else minOf(ReglesFleurs.JETONS, e.jetons + (now - e.jetonsLe).coerceAtLeast(0) / ReglesFleurs.JETON_MS)
            val fleurs = LinkedHashMap(e.fleurs)
            for (f in dus) {
                val cout = f.audience.size.toDouble()
                if (jetons < minOf(cout, ReglesFleurs.JETONS)) continue
                jetons -= cout
                fleurs[f.id] = f.copy(aRaconter = 0L, raconteeLe = now, etatPour = f.audience)
            }
            e.copy(fleurs = fleurs, jetons = jetons, jetonsLe = now)
        }
        for (f0 in etat.value.fleurs.values.filter { it.publique && it.etatPour.isNotEmpty() }) for (uid in f0.etatPour) {
            val f = etat.value.fleurs[f0.id]?.takeIf { it.publique } ?: break
            val cle = "r${f.id}$uid"
            if (actif(uid)) {
                if (!aDeLaPlace("q", 1)) return
                if (!essayer(cle) { envoiScelle(uid, nouvelles(f, uid)) }) continue
            }
            changerFleur(f.id) { it.copy(etatPour = it.etatPour - uid) }
        }
    }

    /** État public d'une fleur, réduit aux commentaires les plus récents si l'enveloppe déborde. */
    internal fun nouvelles(f: Fleur, uid: String): FleurWire {
        // Sans compter la sienne : son téléphone la connaît déjà.
        val lucioles = f.lucioles.count { it != ReglesFleurs.alias(uid, f.id) }
        var coms = f.commentaires.filterNot { it.prive }.sortedBy { it.at }
        while (true) {
            val w = FleurWire(FleurWire.ETAT, fleur = f.id, lucioles = lucioles, commentaires = coms)
            // Le JSON voyage dans un autre JSON : on mesure la forme réellement envoyée.
            val dans = json.encodeToString(kotlinx.serialization.serializer<String>(), json.encodeToString(FleurWire.serializer(), w))
            if (coms.isEmpty() || dans.toByteArray().size <= ENVELOPPE_MAX) return w
            coms = coms.drop(maxOf(1, coms.size / 10))
        }
    }

    /** Tâche de fond : un passage si le coffre est lisible, sinon au moins l'effacement de ce qui est trop vieux. */
    suspend fun passerEnFond(lisible: Boolean) {
        if (lisible) withTimeoutOrNull(25_000) { travailler() }
        else withContext(Dispatchers.IO) { fichiers.effacerAvant(horloge() - ReglesFleurs.ANNEAU_MS - ReglesFleurs.FLEUR_MS) }
    }

    /** Compte supprimé ou téléphone vidé. */
    fun wipe() = synchronized(verrou) {
        _etat.value = EtatFleurs()
        lu = false
        fichiers.vider()
    }

    companion object {
        const val KIND = "fleur"
        private val RETRAITS = setOf(FleurWire.PRIVE, FleurWire.NON, FleurWire.RETIREE)
        private val DECISIONS = setOf(FleurWire.OUI, FleurWire.NON, FleurWire.PRIVE)
        private const val NOM_MAX = 40
        private const val NUMERO_MAX = 100_000
        private const val LUCIOLES_MAX = 2_000
        private const val ETIQUETTE = 16L
        private const val TAILLE_PHOTO = 8L shl 20
        private const val ENVELOPPE_MAX = 58_000
        private val ANIMAL = Regex("[a-z]{2,20}-[a-z]{2,12}")
    }
}

private object SegmentedCipherLecture {
    fun tout(ct: ByteArray, taille: Long, cle: ByteArray, nonce: ByteArray, aad: ByteArray): ByteArray {
        val out = ByteArray(taille.toInt())
        com.spiritua.tessera.crypto.SegmentedReader(ct, taille, cle, nonce, aad).use { r ->
            var pos = 0
            while (pos < out.size) pos += r.read(pos.toLong(), out, pos, out.size - pos).also { check(it > 0) }
        }
        return out
    }
}
