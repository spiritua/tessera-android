package com.spiritua.tessera.calls

/**
 * Logique des appels de groupe, sans Android ni WebRTC (tests JVM : LogiqueAppelGroupeTest, avec un réseau simulé).
 *
 * Chaque fonction reçoit un événement et renvoie les actions à faire ([Effet]). Un seul fil. [now] : horloge qui ne
 * recule pas (ms). [at] : heure du serveur, identique sur tous les téléphones ; elle départage les appels croisés.
 */
class LogiqueAppelGroupe(
    private val moi: () -> String,
    private val nouvelId: () -> String,
    /** Membres signés du Cercle, clé inchangée, sans moi ; null si je n'en fais plus partie. */
    private val autorises: (cid: String) -> Set<String>?,
) {
    enum class Phase { REPOS, SONNE, LANCEMENT, CONNEXION, ACTIF, TERMINE }

    enum class Fin { RACCROCHE, REFUSE, MANQUE, PAS_DE_REPONSE, SEUL, PERDU, IMPOSSIBLE, COMPLET, EXCLU }

    enum class Etape {
        /** J'attends l'offre de l'autre. */
        ATTENTE,
        PREPARE_OFFRE, OFFERT, PREPARE_REPONSE, CONNEXION, CONNECTE,
        /** Était connecté ; reprise en cours. */
        PERDU,
        ECHEC,
    }

    enum class Erreur { INJOIGNABLE, RELAIS_ABSENT, ACCORD_REQUIS, REFUS_SECURITE }

    sealed interface Effet {
        data class CreerOffre(val uid: String, val lid: String) : Effet
        data class CreerReponse(val uid: String, val lid: String, val z: String) : Effet
        data class AppliquerReponse(val uid: String, val lid: String, val z: String, val h: String) : Effet
        /** [adieu] : prévenir l'autre par le canal chiffré avant de fermer. */
        data class Fermer(val uid: String, val lid: String, val adieu: Boolean) : Effet
        /** Un seul document pour tout le Cercle ; [liens] : ce que chaque destinataire reçoit en propre. */
        data class Envoyer(val lot: Long, val cid: String, val signal: GroupeWire, val liens: Map<String, LienWire>) : Effet
    }

    class Lien(val uid: String, var lid: String, var etape: Etape, var depuis: Long) {
        var offrant = false
        var essais = 0
        /** Prêt à partir, pas encore déposé. */
        var pret: LienWire? = null
        var pretA = 0L
        var erreur: Erreur? = null
        /** Déjà relié pendant cet appel : une nouvelle connexion est une reprise. */
        var dejaRelie = false
        val vivant: Boolean get() = etape != Etape.ECHEC
        fun suite(avant: Lien?) { essais = avant?.essais ?: 0; dejaRelie = avant?.dejaRelie ?: false }
    }

    /** [rumeur] : annoncée par un autre membre, jamais par la personne elle-même. On tente de la joindre, mais elle ne prend la place de personne. */
    class Presence(var entreeA: Long, var vuA: Long, var rumeur: Boolean)

    class Annonce(val gid: String, val cid: String, val par: String, var video: Boolean, var vuA: Long) {
        /** Heure serveur du premier signal ; inconnue pour mon propre appel tant que le serveur n'a pas répondu. */
        var neA: Long? = null
        val presents = LinkedHashMap<String, Presence>()
        val partis = HashSet<String>()
    }

    class Session(val cid: String, var gid: String, val video: Boolean, var phase: Phase, var debut: Long, var lanceur: Boolean) {
        val liens = LinkedHashMap<String, Lien>()
        var monEntree: Long? = null
        /** Les autres savent-ils que je suis dans cet appel ? */
        var annonce = false
        var connecteUneFois = false
        var actifDepuis = 0L
        var quitte: String? = null
        var fin: Fin? = null
        val engage: Boolean get() = phase == Phase.LANCEMENT || phase == Phase.CONNEXION || phase == Phase.ACTIF
    }

    data class Manque(val cid: String, val gid: String, val par: String, val at: Long, val video: Boolean)
    data class EnCours(val cid: String, val gid: String, val participants: List<String>, val video: Boolean, val complet: Boolean)

    var session: Session? = null
        private set
    private val annonces = LinkedHashMap<String, Annonce>()
    private val _manques = ArrayDeque<Manque>()
    val manques: List<Manque> get() = _manques.toList()

    private val effets = ArrayList<Effet>()
    private var lots = 0L
    private class Lot(val n: Long, val lids: Map<String, String>, val quitte: String?)
    private var lotEnVol: Lot? = null
    private var pasAvant = 0L
    /** Heures de mes dépôts des 10 dernières minutes (quota commun avec les messages). */
    private val depots = ArrayDeque<Long>()

    private fun rendre(): List<Effet> = effets.toList().also { effets.clear() }

    // ======================================================================== Commandes

    /** Démarre un appel, ou rejoint celui qui est déjà en cours dans ce Cercle. */
    fun lancer(cid: String, video: Boolean, now: Long): List<Effet> {
        val s = session
        if (s != null && s.phase == Phase.SONNE && s.cid == cid) return accepter(now)
        if (s != null && s.phase != Phase.TERMINE) return rendre()
        if (meilleure(cid, now) != null) return rejoindre(cid, video, now)
        val gid = nouvelId()
        annonces[gid] = Annonce(gid, cid, moi(), video, now)
        session = Session(cid, gid, video, Phase.LANCEMENT, now, lanceur = true)
        envoyer(GroupeSignal.SONNER, emptyMap(), now)
        return rendre()
    }

    fun rejoindre(cid: String, video: Boolean, now: Long): List<Effet> {
        val s = session
        if (s != null && s.phase != Phase.TERMINE && !(s.phase == Phase.SONNE && s.cid == cid)) return rendre()
        val a = meilleure(cid, now)
        val n = Session(cid, a?.gid ?: s?.gid.orEmpty(), video, Phase.CONNEXION, now, lanceur = false)
        session = n
        if (a == null) finir(Fin.SEUL, now)
        else {
            _manques.removeAll { it.gid == a.gid }
            if (complet(a, now)) finir(Fin.COMPLET, now) else aJoindre(a, now).forEach { offrir(it, now) }
        }
        return rendre()
    }

    fun accepter(now: Long): List<Effet> {
        val s = session?.takeIf { it.phase == Phase.SONNE } ?: return rendre()
        return rejoindre(s.cid, s.video, now)
    }

    fun raccrocher(now: Long): List<Effet> {
        val s = session ?: return rendre()
        if (s.phase == Phase.SONNE) finir(Fin.REFUSE, now) else if (s.engage) finir(Fin.RACCROCHE, now)
        return rendre()
    }

    /** Referme l'écran de fin. */
    fun oublier() {
        if (session?.phase == Phase.TERMINE) session = null
    }

    fun oublierManques() = _manques.clear()

    /** Nouvel essai demandé par l'utilisateur ; [uid] null : toutes les connexions en échec. */
    fun relancer(uid: String?, now: Long): List<Effet> {
        val s = session?.takeIf { it.engage } ?: return rendre()
        s.liens.values.filter { it.etape == Etape.ECHEC && (uid == null || it.uid == uid) }.map { it.uid }.forEach {
            s.liens.remove(it)
            offrir(it, now)
        }
        return rendre()
    }

    // ======================================================================== Signaux reçus

    /**
     * Signal authentifié d'un membre du Cercle [cid]. [age] : ancienneté du dépôt (ms).
     * [peutSonner] : dépôt récent, téléphone libre, personne non bloquée.
     */
    fun recevoir(cid: String, de: String, s: GroupeWire, at: Long, age: Long, now: Long, peutSonner: Boolean): List<Effet> {
        val permis = autorises(cid) ?: return rendre()
        if (de == moi() || de !in permis || !GroupeSignal.valide(s)) return rendre()
        s.q?.let { partir(cid, it, de, now) }
        if (s.op == GroupeSignal.PARTI) {
            partir(cid, s.g, de, now)
            return rendre()
        }
        purger(now)
        val vu = now - age.coerceAtLeast(0)
        val a = annonces.getOrPut(s.g) { Annonce(s.g, cid, de, s.v, vu) }
        if (a.cid != cid) return rendre()
        a.neA = minOf(a.neA ?: at, at)
        a.vuA = maxOf(a.vuA, vu)
        a.partis -= de
        a.presents[de].let { p ->
            if (p == null || p.rumeur) a.presents[de] = Presence(at, vu, false) else p.vuA = maxOf(p.vuA, vu)
        }
        for (u in s.p) {
            if (u == de || u == moi() || u !in permis || u in a.partis) continue
            val p = a.presents.getOrPut(u) { Presence(at, vu, true) }
            p.vuA = maxOf(p.vuA, vu)
        }
        val cours = session
        if (s.op == GroupeSignal.SONNER) {
            if (cours == null || cours.phase == Phase.TERMINE) {
                if (peutSonner) session = Session(cid, s.g, s.v, Phase.SONNE, now, lanceur = false) else manque(a, at)
            } else if (cours.gid != s.g && cours.cid != cid) manque(a, at)
        }
        croiser(now)
        val e = session
        if (e != null && e.gid == s.g && e.engage) {
            traiterLien(e, de, s, now)
            for (u in s.p) if (u != de && u in a.presents && u !in e.liens && e.liens.values.count { it.vivant } < GroupeSignal.MAX - 1) e.liens[u] = Lien(u, "", Etape.ATTENTE, now)
            verifierPlace(e, a, now)
        }
        return rendre()
    }

    private fun traiterLien(s: Session, de: String, w: GroupeWire, now: Long) {
        val l = w.l
        val lien = s.liens[de]
        when (l?.t) {
            GroupeSignal.OFFRE -> {
                if (lien?.lid == l.i) return
                if ((lien == null || !lien.vivant) && !libererPlace(s)) return
                // Offres croisées : celle de l'uid le plus petit l'emporte. Passé un délai, l'autre n'a pas eu la mienne.
                val croisee = lien != null && (lien.etape == Etape.PREPARE_OFFRE || (lien.etape == Etape.OFFERT && now - lien.depuis < CROISEMENT_OFFRE_MS))
                if (croisee && moi() < de) return
                fermer(lien, adieu = false)
                s.liens[de] = Lien(de, l.i, Etape.PREPARE_REPONSE, now).apply { suite(lien) }
                effets += Effet.CreerReponse(de, l.i, l.z)
            }
            GroupeSignal.REPONSE -> {
                if (lien == null || lien.lid != l.i || !lien.offrant || (lien.etape != Etape.PREPARE_OFFRE && lien.etape != Etape.OFFERT)) return
                lien.etape = Etape.CONNEXION
                lien.depuis = now
                lien.pret = null
                effets += Effet.AppliquerReponse(de, l.i, l.z, l.h!!)
            }
            else -> if (lien == null) {
                // Arrivés en même temps sans se connaître : l'uid le plus petit propose.
                if (moi() !in w.p && moi() < de) offrir(de, now) else s.liens[de] = Lien(de, "", Etape.ATTENTE, now)
            }
        }
    }

    /** Reste-t-il une place ? Au besoin, une personne qui ne s'est jamais manifestée cède la sienne. */
    private fun libererPlace(s: Session): Boolean {
        if (s.liens.values.count { it.vivant } < GroupeSignal.MAX - 1) return true
        val presents = annonces[s.gid]?.presents.orEmpty()
        val rumeur = s.liens.values.firstOrNull { it.vivant && it.etape != Etape.CONNECTE && presents[it.uid]?.rumeur != false } ?: return false
        fermer(rumeur, adieu = false)
        s.liens.remove(rumeur.uid)
        return true
    }

    private fun partir(cid: String, gid: String, uid: String, now: Long) {
        val a = annonces[gid]?.takeIf { it.cid == cid } ?: return
        a.presents.remove(uid)
        a.partis += uid
        val s = session?.takeIf { it.gid == gid } ?: return
        if (s.engage) {
            s.liens.remove(uid)?.let { fermer(it, adieu = false) }
            verifierFin(now)
        } else if (s.phase == Phase.SONNE && vivants(a, now).isEmpty()) finir(Fin.MANQUE, now)
    }

    /** L'autre a raccroché (canal chiffré de notre connexion). */
    fun adieu(uid: String, lid: String, now: Long): List<Effet> {
        val s = session
        if (s != null && s.liens[uid]?.lid == lid) partir(s.cid, s.gid, uid, now)
        return rendre()
    }

    /** Heure serveur de mon propre dépôt. */
    fun heureServeur(gid: String, at: Long, now: Long): List<Effet> {
        val a = annonces[gid] ?: return rendre()
        a.neA = minOf(a.neA ?: at, at)
        session?.takeIf { it.gid == gid && it.engage }?.let { s ->
            if (s.monEntree == null) s.monEntree = at
        }
        croiser(now)
        session?.takeIf { it.gid == gid && it.engage }?.let { verifierPlace(it, a, now) }
        return rendre()
    }

    /**
     * Deux appels lancés presque en même temps dans le même Cercle : tout le monde passe sur le premier arrivé au serveur.
     * Un appel ouvert bien après n'emporte personne.
     */
    private fun croiser(now: Long) {
        val s = session ?: return
        if (!s.engage && s.phase != Phase.SONNE) return
        val mien = annonces[s.gid] ?: return
        val n = mien.neA ?: return
        val autre = annonces.values
            .filter { it.cid == s.cid && it.gid != s.gid && it.neA != null && kotlin.math.abs(it.neA!! - n) <= CROISEMENT_APPEL_MS && vivants(it, now).isNotEmpty() }
            .minWithOrNull(ORDRE) ?: return
        if (ORDRE.compare(autre, mien) >= 0) return
        if (s.phase == Phase.SONNE) {
            s.gid = autre.gid
            return
        }
        s.liens.values.forEach { fermer(it, adieu = true) }
        s.liens.clear()
        s.quitte = if (s.annonce) s.gid else null
        s.gid = autre.gid
        s.annonce = false
        s.monEntree = null
        s.lanceur = false
        s.debut = now
        s.phase = Phase.CONNEXION
        aJoindre(autre, now).forEach { offrir(it, now) }
    }

    /** Arrivés ensemble au-delà de la limite : les derniers (heure du serveur) se retirent d'eux-mêmes. */
    private fun verifierPlace(s: Session, a: Annonce, now: Long) {
        val moiA = s.monEntree ?: return
        val avant = a.presents.count { (u, p) -> !p.rumeur && (p.entreeA < moiA || (p.entreeA == moiA && u < moi())) }
        if (avant >= GroupeSignal.MAX) finir(Fin.COMPLET, now)
    }

    /** La composition du Cercle ou une clé a changé : toute personne qui n'est plus autorisée est coupée aussitôt. */
    fun compositionChangee(now: Long): List<Effet> {
        val s = session ?: return rendre()
        val permis = autorises(s.cid)
        if (permis == null) {
            if (s.engage || s.phase == Phase.SONNE) finir(Fin.EXCLU, now)
            return rendre()
        }
        val a = annonces[s.gid]
        a?.presents?.keys?.retainAll(permis)
        s.liens.values.filter { it.uid !in permis }.forEach {
            fermer(it, adieu = false)
            s.liens.remove(it.uid)
        }
        if (s.engage) verifierFin(now)
        else if (s.phase == Phase.SONNE && (a == null || vivants(a, now).isEmpty())) finir(Fin.MANQUE, now)
        return rendre()
    }

    // ======================================================================== Connexions

    private fun offrir(uid: String, now: Long) {
        val s = session ?: return
        val ancien = s.liens[uid]
        fermer(ancien, adieu = false)
        val l = Lien(uid, nouvelId(), Etape.PREPARE_OFFRE, now)
        l.offrant = true
        l.suite(ancien)
        l.essais++
        s.liens[uid] = l
        effets += Effet.CreerOffre(uid, l.lid)
    }

    private fun lien(uid: String, lid: String): Lien? = session?.takeIf { it.engage }?.liens?.get(uid)?.takeIf { it.lid == lid }

    /** Offre ou réponse prête à partir. */
    fun pret(uid: String, w: LienWire, now: Long): List<Effet> {
        val l = lien(uid, w.i) ?: return rendre()
        if (l.etape != Etape.PREPARE_OFFRE && l.etape != Etape.PREPARE_REPONSE) return rendre()
        l.pret = w
        l.pretA = now
        tenterEnvoi(now)
        return rendre()
    }

    fun connecte(uid: String, lid: String, now: Long): List<Effet> {
        val l = lien(uid, lid) ?: return rendre()
        if (l.etape == Etape.ECHEC || l.etape == Etape.CONNECTE) return rendre()
        l.etape = Etape.CONNECTE
        l.depuis = now
        l.essais = 0
        l.dejaRelie = true
        l.pret = null
        val s = session!!
        if (!s.connecteUneFois) s.actifDepuis = now
        s.connecteUneFois = true
        s.phase = Phase.ACTIF
        return rendre()
    }

    /** Connexion perdue ou jamais établie : nouvel essai, puis abandon. */
    fun coupe(uid: String, lid: String, now: Long): List<Effet> {
        val l = lien(uid, lid) ?: return rendre()
        if (l.etape == Etape.PERDU || l.etape == Etape.ECHEC) return rendre()
        reprendre(l, now)
        verifierFin(now)
        return rendre()
    }

    private fun reprendre(l: Lien, now: Long) {
        val s = session ?: return
        val etait = l.etape == Etape.CONNECTE
        when {
            l.essais >= MAX_ESSAIS -> echouer(l, Erreur.INJOIGNABLE, now)
            moi() < l.uid -> offrir(l.uid, now)
            etait -> { l.etape = Etape.PERDU; l.depuis = now }
            else -> {
                fermer(l, adieu = false)
                s.liens[l.uid] = Lien(l.uid, "", Etape.ATTENTE, now).apply { suite(l) }
            }
        }
    }

    /** Connexion refusée ici (relais absent, accord nécessaire, SDP inacceptable) : pas de nouvel essai automatique. */
    fun impossible(uid: String, lid: String, erreur: Erreur, now: Long): List<Effet> {
        lien(uid, lid)?.let { echouer(it, erreur, now) }
        verifierFin(now)
        tenterEnvoi(now)
        return rendre()
    }

    private fun echouer(l: Lien, erreur: Erreur, now: Long) {
        fermer(l, adieu = false)
        l.etape = Etape.ECHEC
        l.erreur = erreur
        l.depuis = now
        l.pret = null
    }

    private fun fermer(l: Lien?, adieu: Boolean) {
        if (l != null && l.vivant && l.lid.isNotEmpty()) effets += Effet.Fermer(l.uid, l.lid, adieu)
    }

    // ======================================================================== Dépôts

    /** Un seul dépôt pour toutes les offres et réponses prêtes ; on attend un peu celles qui sont en préparation. */
    private fun tenterEnvoi(now: Long) {
        val s = session?.takeIf { it.engage } ?: return
        if (lotEnVol != null || now < pasAvant) return
        val prets = s.liens.values.filter { it.pret != null }
        if (prets.isEmpty()) return
        val attendus = s.liens.values.any { it.pret == null && (it.etape == Etape.PREPARE_OFFRE || it.etape == Etape.PREPARE_REPONSE) }
        if (attendus && now - prets.minOf { it.pretA } < REGROUPEMENT_MS) return
        if (depotsRecents(now) >= MAX_DEPOTS) return
        envoyer(GroupeSignal.PRESENT, prets.associate { it.uid to it.pret!! }, now)
    }

    private fun depotsRecents(now: Long): Int {
        while (depots.isNotEmpty() && now - depots.first() >= FENETRE_QUOTA_MS) depots.removeFirst()
        return depots.size
    }

    private fun envoyer(op: String, liens: Map<String, LienWire>, now: Long) {
        val s = session ?: return
        val lot = ++lots
        val connus = s.liens.values.filter { it.vivant && it.etape != Etape.ATTENTE }.map { it.uid }
        val signal = GroupeWire(s.gid, op, s.video, if (op == GroupeSignal.PARTI) emptyList() else listOf(moi()) + connus, s.quitte)
        if (op != GroupeSignal.PARTI) {
            lotEnVol = Lot(lot, liens.mapValues { it.value.i }, s.quitte)
            s.annonce = true
            annonces[s.gid]?.vuA = now
        }
        depots += now
        effets += Effet.Envoyer(lot, s.cid, signal, liens)
    }

    /** Résultat d'un dépôt. */
    fun envoiFini(lot: Long, ok: Boolean, now: Long): List<Effet> {
        val vol = lotEnVol?.takeIf { it.n == lot } ?: return rendre()
        val lids = vol.lids
        lotEnVol = null
        val s = session?.takeIf { it.engage } ?: return rendre()
        if (ok) {
            if (s.quitte == vol.quitte) s.quitte = null
            for ((uid, lid) in lids) {
                val l = s.liens[uid]?.takeIf { it.lid == lid } ?: continue
                l.pret = null
                if (l.etape == Etape.PREPARE_OFFRE) { l.etape = Etape.OFFERT; l.depuis = now }
                if (l.etape == Etape.PREPARE_REPONSE) { l.etape = Etape.CONNEXION; l.depuis = now }
            }
        } else {
            if (lids.isEmpty() && s.phase == Phase.LANCEMENT && s.liens.isEmpty()) {
                // La sonnerie n'est jamais partie : personne ne sait que j'appelle.
                s.annonce = false
                finir(Fin.IMPOSSIBLE, now)
                return rendre()
            }
            pasAvant = now + PAUSE_ECHEC_MS
        }
        tenterEnvoi(now)
        return rendre()
    }

    // ======================================================================== Temps qui passe

    /** À appeler toutes les demi-secondes environ. */
    fun tic(now: Long): List<Effet> {
        val s = session
        if (s != null && s.phase == Phase.SONNE) {
            val a = annonces[s.gid]
            if (now - s.debut >= CallSignal.RING_TIMEOUT_MS || a == null || vivants(a, now).isEmpty()) finir(Fin.MANQUE, now)
        }
        if (s != null && s.engage) {
            for (l in s.liens.values.toList()) {
                val t = now - l.depuis
                when (l.etape) {
                    Etape.ATTENTE -> if (t >= ATTENTE_OFFRE_MS) { if (l.essais >= MAX_ESSAIS) echouer(l, Erreur.INJOIGNABLE, now) else offrir(l.uid, now) }
                    Etape.PREPARE_OFFRE, Etape.PREPARE_REPONSE, Etape.OFFERT -> if (t >= REPONSE_MS) reprendre(l, now)
                    Etape.CONNEXION -> if (t >= CONNEXION_MS) reprendre(l, now)
                    Etape.PERDU -> if (t >= ATTENTE_REPRISE_MS) offrir(l.uid, now)
                    Etape.CONNECTE, Etape.ECHEC -> Unit
                }
            }
            verifierFin(now)
            tenterEnvoi(now)
            baliser(now)
        }
        purger(now)
        return rendre()
    }

    /** Rappel périodique, par un seul participant, que l'appel continue (retardataires, appli relancée). */
    private fun baliser(now: Long) {
        val s = session?.takeIf { it.phase == Phase.ACTIF } ?: return
        val a = annonces[s.gid] ?: return
        val la = s.liens.values.filter { it.etape == Etape.CONNECTE }.map { it.uid }
        if (la.isEmpty() || la.any { it < moi() } || now - a.vuA < BALISE_MS || lotEnVol != null || depotsRecents(now) >= MAX_BALISES) return
        envoyer(GroupeSignal.PRESENT, emptyMap(), now)
    }

    private fun verifierFin(now: Long) {
        val s = session?.takeIf { it.engage } ?: return
        if (s.liens.values.any { it.vivant }) return
        // Celui qui a lancé l'appel laisse sonner jusqu'au bout, même si un premier venu est reparti.
        if (s.lanceur && now - s.debut < CallSignal.RING_TIMEOUT_MS) return
        // Un accord est demandé à l'écran : on laisse le temps de répondre.
        if (s.liens.values.any { it.erreur == Erreur.ACCORD_REQUIS && now - it.depuis < ACCORD_MS }) return
        finir(
            when {
                s.liens.isNotEmpty() -> if (s.connecteUneFois) Fin.PERDU else Fin.IMPOSSIBLE
                s.lanceur && !s.connecteUneFois -> Fin.PAS_DE_REPONSE
                else -> Fin.SEUL
            },
            now,
        )
    }

    private fun finir(fin: Fin, now: Long) {
        val s = session ?: return
        val a = annonces[s.gid]
        if (fin == Fin.MANQUE && a != null) manque(a, a.neA ?: 0L)
        if (s.engage && s.annonce && fin != Fin.EXCLU) {
            s.quitte = null
            envoyer(GroupeSignal.PARTI, emptyMap(), now)
        }
        s.liens.values.forEach { fermer(it, adieu = true) }
        s.liens.clear()
        s.phase = Phase.TERMINE
        s.fin = fin
        lotEnVol = null
        pasAvant = 0L
        if (a != null && fin == Fin.EXCLU) annonces.remove(s.gid)
    }

    // ======================================================================== Appels connus

    private fun manque(a: Annonce, at: Long) {
        if (_manques.any { it.gid == a.gid }) return
        _manques.addFirst(Manque(a.cid, a.gid, a.par, at, a.video))
        while (_manques.size > 20) _manques.removeLast()
    }

    private fun vivants(a: Annonce, now: Long): List<String> {
        val permis = autorises(a.cid) ?: return emptyList()
        return a.presents.filter { (u, p) -> u in permis && now - p.vuA < EXPIRE_MS }.keys.toList()
    }

    /** Seules comptent les personnes qui ont elles-mêmes signalé leur présence : la liste d'un autre membre peut mentir. */
    private fun complet(a: Annonce, now: Long): Boolean = vivants(a, now).count { a.presents[it]?.rumeur == false } >= GroupeSignal.MAX

    /** Présences confirmées d'abord, dans la limite des places. */
    private fun aJoindre(a: Annonce, now: Long): List<String> = vivants(a, now).sortedBy { a.presents[it]?.rumeur == true }.take(GroupeSignal.MAX - 1)

    private fun meilleure(cid: String, now: Long): Annonce? =
        annonces.values.filter { it.cid == cid && it.neA != null && vivants(it, now).isNotEmpty() }.minWithOrNull(ORDRE)

    /** Appels que je peux rejoindre maintenant, hors celui où je suis. */
    fun enCours(now: Long): List<EnCours> = annonces.values
        .filter { a -> a.gid != session?.takeIf { it.phase != Phase.TERMINE }?.gid }
        .mapNotNull { a -> aJoindre(a, now).takeIf { it.isNotEmpty() }?.let { EnCours(a.cid, a.gid, if (complet(a, now)) vivants(a, now) else it, a.video, complet(a, now)) } }

    fun lancePar(gid: String): String = annonces[gid]?.par.orEmpty()
    fun estParti(gid: String, uid: String): Boolean = annonces[gid]?.partis?.contains(uid) == true

    private fun purger(now: Long) {
        annonces.values.removeAll { it.gid != session?.gid && now - it.vuA >= EXPIRE_MS }
        while (annonces.size > MAX_ANNONCES) {
            val vieille = annonces.values.filter { it.gid != session?.gid }.minByOrNull { it.vuA } ?: break
            annonces.remove(vieille.gid)
        }
    }

    companion object {
        /** Offres vers une même personne avant d'abandonner. */
        const val MAX_ESSAIS = 3
        const val CROISEMENT_OFFRE_MS = 8_000L
        const val CROISEMENT_APPEL_MS = 90_000L
        const val REGROUPEMENT_MS = 1_500L
        const val PAUSE_ECHEC_MS = 3_000L
        const val ATTENTE_OFFRE_MS = 12_000L
        /** Collecte des adresses (7 s), attente du relais (10 s) et trajet compris. */
        const val REPONSE_MS = 30_000L
        const val CONNEXION_MS = 20_000L
        const val ATTENTE_REPRISE_MS = 15_000L
        const val ACCORD_MS = 60_000L
        const val BALISE_MS = 240_000L
        /** Deux balises manquées : l'appel n'est plus proposé. */
        const val EXPIRE_MS = 540_000L
        const val FENETRE_QUOTA_MS = 600_000L
        /** Sur les 60 unités par 10 min : au moins 20 restent aux messages. */
        const val MAX_DEPOTS = 38
        const val MAX_BALISES = 25
        private const val MAX_ANNONCES = 32
        private val ORDRE = compareBy<Annonce>({ it.neA ?: Long.MAX_VALUE }, { it.gid })
    }
}
