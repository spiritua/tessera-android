package com.spiritua.tessera.circles

import com.spiritua.tessera.R
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.crypto.MediaCipher
import com.spiritua.tessera.crypto.Shamir
import com.spiritua.tessera.data.Kind
import com.spiritua.tessera.data.SealedMedia
import com.spiritua.tessera.domain.ReadMode
import com.spiritua.tessera.messaging.Autocollants
import com.spiritua.tessera.messaging.ContenuTexte
import com.spiritua.tessera.messaging.Fonctions
import com.spiritua.tessera.messaging.Messenger
import com.spiritua.tessera.messaging.SealedContent
import com.spiritua.tessera.messaging.TexteForme
import com.spiritua.tessera.messaging.UnverifiableException
import com.spiritua.tessera.transport.Ids
import com.spiritua.tessera.transport.InboxItem
import com.spiritua.tessera.transport.Transport
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import java.security.MessageDigest

/**
 * Cercles (groupes de 3 à 13) : création, invitations, messages de groupe chiffrés de bout en bout
 * (protocole Signal, un exemplaire scellé par membre — « fan-out »), départ, exclusion, composition
 * visible ; coffre de Cercle (Shamir k sur n, parts scellées à chaque membre, ouverture à plusieurs
 * dans un délai de 10 min). Relais des contenus « circles » reçus dans la boîte aux lettres.
 */
class CircleEngine(
    private val d: Direct,
    val store: CircleStore,
    private val transport: Transport,
    private val backend: CircleBackend?,
) {
    val challenges = ChallengeService(d, store)
    val shares = ShareService(d, store, transport) { backend }

    /** Fonctions réelles seulement avec le serveur (pas en mode démo hors ligne). */
    val available: Boolean get() = backend != null

    private val edits = CircleEdits(this, d, store)
    private val processMutex = Mutex()
    private val sendMutex = Mutex()

    private fun be(): CircleBackend {
        d.guard()
        return backend ?: throw IllegalStateException(Tr.s(R.string.disponible_avec_compte_luciole_mode))
    }
    private fun me() = d.me()

    // ================================================================== Relais de la boîte aux lettres

    /** Appelé par Messenger pour les types qu'il ne connaît pas (l'élément est supprimé ensuite). */
    suspend fun onDirect(item: InboxItem, from: String, c: SealedContent) {
        when (c.kind) {
            Kinds.CHALLENGE -> challenges.receive(item, from, c)
            Kinds.CHALLENGE_RESULT -> if (d.isActiveContact(from)) challenges.result(from, c)
            Kinds.CIRCLE_INVITE -> receiveInvite(from, c)
            Kinds.SHARE_ASK -> shares.onAsk(from, c)
            Kinds.SHARE_OK -> if (d.isActiveContact(from)) shares.onGranted(from, c)
            Kinds.SHARE_NO -> if (d.isActiveContact(from)) shares.onRefused(from, c)
            Kinds.FORWARD -> shares.onForward(item, from, c)
        }
    }

    // ================================================================== Boucle (appli ouverte)

    /** Écoute la composition et les messages de chacun de mes Cercles ; purge 24 h. Suspend. */
    suspend fun run() {
        val b = backend ?: return
        coroutineScope {
            launch {
                while (true) {
                    store.purgeExpired(System.currentTimeMillis())
                    store.circles.value.filter { it.status == Circle.ACTIVE }.forEach { runCatching { b.purgeMessages(it.id) } }
                    delay(60L * 60 * 1000)
                }
            }
            store.circles
                .map { list -> list.filter { it.status != Circle.GONE }.map { it.id to it.status }.toSet() }
                .distinctUntilChanged()
                .collectLatest { keys ->
                    coroutineScope {
                        for ((cid, status) in keys) {
                            launch { b.watchCircle(cid).collect { sc -> onCircleDoc(cid, sc) } }
                            if (status == Circle.ACTIVE) launch { b.messages(cid, store.curseur(cid)).collect { list -> process(cid, list, suivi = true) } }
                        }
                    }
                }
        }
    }

    private fun onCircleDoc(cid: String, sc: ServerCircle?) {
        val local = store.circle(cid) ?: return
        if (sc == null || (local.status == Circle.ACTIVE && me() !in sc.members) || (local.status == Circle.INVITED && me() !in sc.invited && me() !in sc.members)) {
            if (local.status == Circle.ACTIVE) store.log(Tr.s(R.string.tu_ne_fais_plus_partie, local.name), Tr.s(R.string.exclu_ou_cercle_dissous_messages), 0xFFA4ABA7)
            store.removeCircle(cid)
            return
        }
        store.updateCircle(cid) { it.copy(owner = sc.owner, members = sc.members, invited = sc.invited) }
        // Responsable : la composition signée suit le serveur (acceptation, départ, refus), sans jamais
        // y faire entrer quelqu'un qu'il n'a pas lui-même invité (AUD-03).
        if (sc.owner == me() && local.status == Circle.ACTIVE) runCatching { ownerSign(cid, sc) }
        refreshUnsigned(cid, sc.members)
    }

    // ================================================================== Composition signée (AUD-03)

    private fun myIk(): ByteArray = d.crypto.publicBundle().identityKey

    /** Composition signée DÉJÀ vérifiée (relue du magasin chiffré), ou null. */
    fun accepted(c: Circle): CircleRoster.Accepted? =
        if (c.sr.isBlank()) null else runCatching { CircleRoster.structure(c.id, d.b64d.decode(c.sr)) }.getOrNull()

    /** Clé épinglée qui doit avoir signé : responsable de la liste acceptée, sinon responsable/inviteur contact. */
    private fun signerKey(c: Circle, cur: CircleRoster.Accepted?): ByteArray? {
        CircleRoster.signerFor(cur)?.let { return it }
        if (c.owner == me()) return myIk()
        val who = c.invitedBy.ifBlank { c.owner }
        return d.vault.contact(who)?.takeIf { !it.keyChanged && it.uid == c.owner }?.ik?.let { d.b64d.decode(it) }
    }

    /**
     * Vérifie une composition signée reçue (invitation ou message de Cercle) et la retient si elle est
     * plus récente. Faux si elle est refusée (signature, rejeu, ma clé absente ou fausse).
     */
    private fun acceptRoster(cid: String, srB64: String?, ssB64: String?, fromMessage: Boolean = false): Boolean {
        val c = store.circle(cid) ?: return false
        val bytes = srB64?.let { runCatching { d.b64d.decode(it) }.getOrNull() } ?: return false
        val sig = ssB64?.let { runCatching { d.b64d.decode(it) }.getOrNull() } ?: return false
        if (c.sr.isNotBlank() && c.sr == srB64) return true // déjà acceptée, rien à vérifier
        val cur = accepted(c)
        val key = signerKey(c, cur) ?: return false
        val prev = if (c.sr.isBlank()) null else d.b64d.decode(c.sr)
        return when (val v = CircleRoster.verify(cid, bytes, sig, key, cur?.version ?: 0L, prev) { k, m, sg -> d.crypto.verify(k, m, sg) }) {
            is CircleRoster.Verdict.Valid -> {
                val mine = v.roster.authorized[me()]
                if (mine != null && !MessageDigest.isEqual(mine, myIk())) {
                    store.log(Tr.s(R.string.composition_refusee, c.name), Tr.s(R.string.composition_ma_cle_fausse), 0xFFD8BE7A)
                    false
                } else {
                    applyRoster(cid, v.roster, srB64, ssB64)
                    true
                }
            }
            is CircleRoster.Verdict.Rollback -> {
                // Un membre peut légitimement joindre une version plus ancienne que la mienne : on garde la mienne.
                if (!fromMessage) store.log(Tr.s(R.string.composition_refusee, c.name), Tr.s(R.string.composition_ancienne_rejouee), 0xFFD8BE7A)
                false
            }
            else -> {
                store.log(Tr.s(R.string.composition_refusee, c.name), Tr.s(R.string.composition_signature_invalide), 0xFFD8BE7A)
                false
            }
        }
    }

    /** Retient une composition vérifiée : clés signées des membres non-contacts, alerte si une clé change. */
    private fun applyRoster(cid: String, r: CircleRoster.Accepted, srB64: String, ssB64: String) {
        val changed = mutableListOf<String>()
        store.updateCircle(cid) { c ->
            val roster = c.roster.toMutableMap()
            for ((uid, k) in r.authorized) {
                val signed = d.b64.encodeToString(k)
                val cur = roster[uid] ?: CircleMember(uid)
                roster[uid] = when {
                    cur.ik.isBlank() -> cur.copy(ik = signed)
                    cur.ik != signed -> { changed += uid; cur.copy(ik = signed, keyChanged = false, verified = false, fonctions = 0) }
                    else -> cur
                }
            }
            c.copy(sr = srB64, ss = ssB64, sv = r.version)
        }
        val c = store.circle(cid) ?: return
        changed.filter { it != me() && d.vault.contact(it) == null }.forEach { uid ->
            systemNote(cid, Tr.s(R.string.cle_membre_changee_signee, c.handleOf(uid)))
        }
        refreshUnsigned(cid, c.members)
    }

    /** uid du serveur absents de la composition signée : alerte visible (une fois par uid). */
    private fun refreshUnsigned(cid: String, serverMembers: List<String>) {
        val c = store.circle(cid) ?: return
        val r = accepted(c) ?: return
        val unsigned = CircleRoster.split(serverMembers, r, me()).unsigned
        val fresh = unsigned - c.unsigned.toSet()
        if (unsigned != c.unsigned) store.updateCircle(cid) { it.copy(unsigned = unsigned) }
        fresh.forEach { uid ->
            store.log(Tr.s(R.string.membre_non_signe_titre, c.name), Tr.s(R.string.membre_non_signe_detail, c.handleOf(uid)), 0xFFD8BE7A)
        }
    }

    /**
     * Responsable : signe une nouvelle version si la composition du serveur a changé. N'y entrent que
     * des personnes déjà signées (ou, pour une première liste, des contacts) et les [extraInvited] que
     * je viens d'inviter : un uid ajouté par le serveur n'est jamais signé.
     */
    private fun ownerSign(cid: String, sc: ServerCircle, extraInvited: Collection<String> = emptyList()): CircleRoster.Accepted? {
        val c = store.circle(cid) ?: return null
        if (sc.owner != me()) return accepted(c)
        val prev = accepted(c)
        fun contactKey(uid: String): ByteArray? =
            d.vault.contact(uid)?.takeIf { it.status == com.spiritua.tessera.data.Contact.ACTIVE && !it.keyChanged }?.ik?.let { d.b64d.decode(it) }
        fun keyOf(uid: String): ByteArray? = if (uid == me()) myIk() else contactKey(uid) ?: prev?.authorized?.get(uid)
        fun allowed(uid: String): Boolean = uid == me() || uid in extraInvited ||
            (prev?.authorized?.containsKey(uid) ?: (contactKey(uid) != null))
        val members = LinkedHashMap<String, ByteArray>()
        for (uid in sc.members.distinct()) if (allowed(uid)) keyOf(uid)?.let { members[uid] = it }
        val invited = LinkedHashMap<String, ByteArray>()
        for (uid in (sc.invited + extraInvited).distinct()) if (uid !in members && allowed(uid)) keyOf(uid)?.let { invited[uid] = it }
        if (me() !in members) return prev
        if (prev != null && prev.owner == me() && sameKeys(prev.members, members) && sameKeys(prev.invited, invited)) return prev
        val bytes = CircleRoster.encode(cid, me(), (prev?.version ?: 0L) + 1, System.currentTimeMillis(), members, invited)
        val sig = d.crypto.sign(CircleRoster.signedMessage(bytes))
        val r = CircleRoster.structure(cid, bytes) ?: return prev
        applyRoster(cid, r, d.b64.encodeToString(bytes), d.b64.encodeToString(sig))
        return r
    }

    private fun sameKeys(a: Map<String, ByteArray>, b: Map<String, ByteArray>): Boolean =
        a.keys == b.keys && a.all { (k, v) -> MessageDigest.isEqual(v, b[k]) }

    /** Joint la composition signée actuelle à un contenu de Cercle (chaque message la transporte). */
    private fun withRoster(cid: String, content: SealedContent): SealedContent {
        val c = store.circle(cid) ?: return content
        if (c.sr.isBlank()) return content
        val e = d.ext(content) ?: Ext()
        return d.content(content.kind, e.copy(cid = cid, sr = c.sr, ss = c.ss, animal = d.myAnimal()), content)
    }

    /** Numéro de sécurité avec un membre (clé signée par le responsable, ou clé épinglée du contact). */
    fun memberSafetyNumber(cid: String, uid: String): String? {
        val c = store.circle(cid) ?: return null
        val ik = d.vault.contact(uid)?.ik ?: c.roster[uid]?.ik?.takeIf { it.isNotBlank() } ?: return null
        return runCatching { d.crypto.safetyNumber(me(), uid, d.b64d.decode(ik)) }.getOrNull()
    }

    /** « Vérifier ce membre » : numéros comparés, la clé actuelle est marquée vérifiée. */
    fun markMemberVerified(cid: String, uid: String) {
        store.updateCircle(cid) { c ->
            val m = c.roster[uid] ?: return@updateCircle c
            if (m.ik.isBlank() || m.keyChanged) c else c.copy(roster = c.roster + (uid to m.copy(verified = true)))
        }
    }

    // ================================================================== Création, invitations

    /** Crée un Cercle avec [invited] (2 à 12 liens actifs) ; chaque invité reçoit une invitation scellée. */
    suspend fun create(name: String, invited: List<String>): Result<String> = runCatching {
        val clean = com.spiritua.tessera.security.InputRules.singleLine(name, com.spiritua.tessera.security.InputRules.CIRCLE_NAME_MAX)
        require(clean.isNotEmpty()) { Tr.s(R.string.donne_nom_au_cercle) }
        require(CircleRules.canCreate(invited, me())) { Tr.s(R.string.cercle_reunit_3_8_personnes) }
        invited.forEach { require(d.isActiveContact(it)) { Tr.s(R.string.seuls_liens_actifs_peuvent_etre) } }
        val cid = Ids.random()
        be().createCircle(cid, invited).getOrThrow()
        val roster = (listOf(me()) + invited).associateWith { uid ->
            if (uid == me()) CircleMember(uid, d.myHandle()) else d.vault.contact(uid)!!.let { CircleMember(uid, it.handle, it.ik) }
        }
        store.upsertCircle(Circle(cid, clean, me(), listOf(me()), invited, roster, System.currentTimeMillis()))
        ownerSign(cid, ServerCircle(cid, me(), listOf(me()), invited))
        sendInvites(cid, invited)
        cid
    }

    private suspend fun sendInvites(cid: String, uids: List<String>) {
        val c = store.circle(cid) ?: return
        val roster = c.roster.values.filter { it.handle.isNotBlank() }.map { RosterEntry(it.uid, it.handle) }
        for (uid in uids) {
            d.send(uid, Kinds.CIRCLE_INVITE, Ext(cid = cid, name = c.name, roster = roster, sr = c.sr.ifBlank { null }, ss = c.ss.ifBlank { null })).onFailure {
                store.log(Tr.s(R.string.invitation_non_remise, d.handleOf(uid)), com.spiritua.tessera.transport.firebase.FirebaseErrors.safe(it, Tr.s(R.string.reseau_ou_quota)), 0xFFA4ABA7)
            }
        }
    }

    /** Invitation reçue : vérifiée sur le serveur (je suis invité, l'expéditeur est le responsable). */
    private suspend fun receiveInvite(from: String, c: SealedContent) {
        if (!d.isActiveContact(from)) return
        val e = d.ext(c) ?: return
        val cid = e.cid?.takeIf { Ids.isValid(it) } ?: return
        if (store.circle(cid) != null) return
        val sc = be().fetchCircle(cid).getOrNull() ?: return
        if (sc.owner != from || me() !in sc.invited) return
        val roster = mutableMapOf<String, CircleMember>()
        for (r in e.roster.orEmpty().take(CircleRules.MAX)) {
            if (r.uid !in sc.members && r.uid !in sc.invited) continue
            // Anti-usurpation : chaque pseudo annoncé doit appartenir à ce compte.
            if (transport.lookupHandle(r.handle) == r.uid) roster[r.uid] = CircleMember(r.uid, r.handle)
        }
        d.vault.contact(from)?.let { roster[from] = CircleMember(from, it.handle, it.ik) }
        store.upsertCircle(
            Circle(cid, com.spiritua.tessera.security.InputRules.singleLine(e.name ?: Tr.s(R.string.cercle), com.spiritua.tessera.security.InputRules.CIRCLE_NAME_MAX).ifEmpty { Tr.s(R.string.cercle) }, sc.owner, sc.members, sc.invited, roster, System.currentTimeMillis(), Circle.INVITED, from),
        )
        // Composition signée par le responsable (AUD-03) : obligatoire, et je dois y figurer avec MA clé.
        if (!acceptRoster(cid, e.sr, e.ss) || store.circle(cid)?.let { c -> accepted(c)?.authorized?.containsKey(me()) } != true) {
            store.removeCircle(cid)
            store.log(Tr.s(R.string.composition_refusee, com.spiritua.tessera.security.InputRules.singleLine(e.name ?: Tr.s(R.string.cercle), com.spiritua.tessera.security.InputRules.CIRCLE_NAME_MAX).ifEmpty { Tr.s(R.string.cercle) }), Tr.s(R.string.invitation_sans_composition_signee), 0xFFD8BE7A)
            return
        }
        store.log(Tr.s(R.string.circle_invite_log, d.handleOf(from), com.spiritua.tessera.security.InputRules.singleLine(e.name ?: Tr.s(R.string.cercle), com.spiritua.tessera.security.InputRules.CIRCLE_NAME_MAX).ifEmpty { Tr.s(R.string.cercle) }), Tr.s(R.string.personnes_accepter_dans_demandes, sc.members.size + sc.invited.size), 0xFF9C8CE0)
    }

    suspend fun accept(cid: String): Result<Unit> = runCatching {
        be().acceptInvite(cid).getOrThrow()
        val sc = be().fetchCircle(cid).getOrThrow() ?: throw IllegalStateException(Tr.s(R.string.cercle_introuvable))
        store.updateCircle(cid) { it.copy(status = Circle.ACTIVE, members = sc.members, invited = sc.invited, owner = sc.owner) }
        // Je me présente aux autres membres (pseudo vérifiable par handles/{h}).
        runCatching { fanOut(cid) { d.content(Kinds.C_JOIN, Ext(name = d.myHandle())) } }
    }

    suspend fun decline(cid: String): Result<Unit> = runCatching {
        be().declineInvite(cid)
        store.removeCircle(cid)
    }

    suspend fun invite(cid: String, uids: List<String>): Result<Unit> = runCatching {
        val c = store.circle(cid) ?: throw IllegalStateException(Tr.s(R.string.cercle_introuvable))
        require(c.owner == me()) { Tr.s(R.string.seul_responsable_cercle_invite) }
        val sc = be().fetchCircle(cid).getOrThrow() ?: throw IllegalStateException(Tr.s(R.string.cercle_introuvable))
        val fresh = uids.filter { it !in sc.members && it !in sc.invited }
        require(fresh.isNotEmpty()) { Tr.s(R.string.personne_nouveau_inviter) }
        require(CircleRules.canInvite(sc.members.size, sc.invited.size, fresh.size)) { Tr.s(R.string.n8_personnes_au_plus_dans, CircleRules.MAX) }
        fresh.forEach { require(d.isActiveContact(it)) { Tr.s(R.string.seuls_liens_actifs_peuvent_etre) } }
        be().invite(cid, fresh).getOrThrow()
        store.updateCircle(cid) { cur ->
            cur.copy(
                invited = sc.invited + fresh,
                roster = cur.roster + fresh.associateWith { uid -> d.vault.contact(uid)!!.let { CircleMember(uid, it.handle, it.ik) } },
            )
        }
        ownerSign(cid, sc.copy(invited = sc.invited + fresh), extraInvited = fresh)
        sendInvites(cid, fresh)
        // Les membres apprennent la nouvelle composition (ils accepteront les nouveaux venus).
        runCatching { fanOut(cid) { d.content(Kinds.C_ROSTER, Ext(roster = emptyList())) } }
    }

    suspend fun exclude(cid: String, uid: String): Result<Unit> = runCatching {
        val c = store.circle(cid) ?: throw IllegalStateException(Tr.s(R.string.cercle_introuvable))
        require(c.owner == me() && uid != me()) { Tr.s(R.string.seul_responsable_exclut) }
        be().exclude(cid, uid).getOrThrow()
        store.updateCircle(cid) { it.copy(members = it.members - uid) }
        be().fetchCircle(cid).getOrNull()?.let { sc -> ownerSign(cid, sc) }
        systemNote(cid, Tr.s(R.string.ete_exclu_cercle_il_ne, c.handleOf(uid)))
        runCatching { fanOut(cid) { d.content(Kinds.C_ROSTER, Ext(roster = emptyList())) } }
    }

    suspend fun leave(cid: String): Result<Unit> = runCatching {
        be().leave(cid, null).getOrThrow()
        val name = store.circle(cid)?.name ?: ""
        store.removeCircle(cid)
        store.log(Tr.s(R.string.tu_as_quitte_cercle, name), Tr.s(R.string.messages_cercle_effaces_ce_telephone), 0xFFA4ABA7)
    }

    suspend fun dissolve(cid: String): Result<Unit> = runCatching {
        val c = store.circle(cid) ?: throw IllegalStateException(Tr.s(R.string.cercle_introuvable))
        require(c.owner == me()) { Tr.s(R.string.seul_responsable_dissout_cercle) }
        be().dissolve(cid).getOrThrow()
        store.removeCircle(cid)
        store.log(Tr.s(R.string.cercle_dissous, c.name), Tr.s(R.string.messages_effaces_serveur), 0xFFA4ABA7)
    }

    /**
     * Suppression du compte : je dissous les Cercles dont je suis responsable, je quitte les autres et
     * décline les invitations, pour ne pas laisser mon uid dans leur composition. Au mieux (hors ligne,
     * appareil lié : on continue). Renvoie le nombre de Cercles traités.
     */
    suspend fun leaveAllForAccountDeletion(): Int {
        var done = 0
        for (c in store.circles.value) {
            val r = when {
                c.status == Circle.INVITED -> decline(c.id)
                c.status == Circle.ACTIVE && c.owner == me() -> dissolve(c.id)
                c.status == Circle.ACTIVE -> leave(c.id)
                else -> Result.success(Unit)
            }
            if (r.isSuccess) done++
        }
        return done
    }

    private fun systemNote(cid: String, text: String) {
        val id = Ids.random()
        store.addMessage(CircleMessage(id, cid, me(), System.currentTimeMillis(), SealedMedia.seal(text.toByteArray(), id), system = true))
    }

    // ================================================================== Envoi (fan-out Signal)

    /**
     * Clé d'identité d'un membre : celle du contact (épinglée) ou, pour un membre qui n'est pas un
     * contact, celle SIGNÉE par le responsable dans la composition (AUD-03). Jamais celle du serveur.
     */
    private fun ikFor(cid: String, uid: String): ByteArray {
        d.vault.contact(uid)?.let { if (!it.keyChanged) return d.b64d.decode(it.ik) else throw IllegalStateException(Tr.s(R.string.cle_change_verifie_avant_ecrire, it.handle)) }
        val c = store.circle(cid) ?: throw IllegalStateException(Tr.s(R.string.cercle_introuvable))
        val member = c.roster[uid]
        if (member?.keyChanged == true) throw IllegalStateException(Tr.s(R.string.cle_change_ecriture_bloquee, c.handleOf(uid)))
        return accepted(c)?.authorized?.get(uid) ?: throw IllegalStateException(Tr.s(R.string.membre_non_signe_detail, c.handleOf(uid)))
    }

    /** Composition actuelle du serveur et destinataires d'un message : membres SIGNÉS par le responsable, sans moi. */
    private suspend fun audience(cid: String): Pair<ServerCircle, CircleRoster.Split> {
        val sc = be().fetchCircle(cid).getOrThrow() ?: throw IllegalStateException(Tr.s(R.string.tu_ne_fais_plus_partie_2))
        if (me() !in sc.members) throw IllegalStateException(Tr.s(R.string.tu_ne_fais_plus_partie_2))
        // Composition signée (AUD-03) : le responsable la met à jour, les autres l'exigent.
        val roster = (if (sc.owner == me()) ownerSign(cid, sc) else store.circle(cid)?.let { accepted(it) })
            ?: throw IllegalStateException(Tr.s(R.string.attente_composition_signee))
        val split = CircleRoster.split(sc.members, roster, me())
        refreshUnsigned(cid, sc.members)
        require(split.recipients.isNotEmpty()) { Tr.s(R.string.tu_es_seul_dans_ce) }
        return sc to split
    }

    /**
     * Scelle un contenu par membre (même palier pour tous) et dépose UN document : r = composition
     * actuelle (vérifiée par les règles), mon propre emplacement rempli d'aléa.
     * @param expected composition attendue (coffre) : refus si elle a changé entre-temps.
     * @param readers destinataires attendus (lecteurs déclarés d'une pièce jointe) : refus s'ils ont changé.
     */
    private suspend fun fanOut(cid: String, expected: List<String>? = null, readers: Set<String>? = null, roster: Boolean = true, contentFor: (String) -> SealedContent): String = sendMutex.withLock {
        var last: Throwable? = null
        repeat(2) {
            try {
                val (sc, split) = audience(cid)
                if (expected != null && expected != sc.members) throw IllegalStateException(Tr.s(R.string.composition_cercle_change_recommence))
                if (readers != null && readers != split.recipients.toSet()) throw IllegalStateException(Tr.s(R.string.composition_cercle_change_recommence))
                if (expected != null && split.unsigned.isNotEmpty()) throw IllegalStateException(Tr.s(R.string.composition_cercle_change_recommence))
                val others = split.recipients
                val contents = others.associateWith { uid -> contentFor(uid).let { if (roster) withRoster(cid, it) else it } }
                val iks = others.associateWith { ikFor(cid, it) }
                val first = others.associateWith { d.messages.seal(it, contents.getValue(it), iks.getValue(it), GroupEnvelope.SLOT_SIZES) }
                val s = first.values.maxOf { it.size }
                val slots = first.mapValues { (uid, env) ->
                    if (env.size == s) env else d.messages.seal(uid, contents.getValue(uid), iks.getValue(uid), intArrayOf(s))
                }
                val env = GroupEnvelope.pack(sc.members, slots, me(), s, fillers = split.unsigned.toSet())
                val mid = Ids.random()
                be().postMessage(cid, mid, env, sc.members, s).getOrThrow()
                store.markSeen(mid)
                return@withLock mid
            } catch (e: Exception) {
                last = e
                if (expected != null) throw e
            }
        }
        throw last ?: IllegalStateException(Tr.s(R.string.envoi_impossible_2))
    }

    suspend fun sendText(cid: String, text: String, mode: ReadMode = ReadMode.MURMURE): Result<Unit> = runCatching {
        val t = com.spiritua.tessera.security.InputRules.cleanText(text, com.spiritua.tessera.security.InputRules.MESSAGE_MAX)
        require(t.isNotEmpty() && t.length <= 4000) { Tr.s(R.string.message_vide_ou_trop_long) }
        val mentions = MentionRules.find(t, mentionable(cid) - me())
        val base = SealedContent(Ids.random(), Kinds.C_TEXT, mode = mode.name, sentAt = System.currentTimeMillis())
        val content = d.content(Kinds.C_TEXT, Ext(text = t, mentions = mentions.ifEmpty { null }), base)
        val mid = fanOut(cid) { content }
        store.addMessage(CircleMessage(mid, cid, me(), System.currentTimeMillis(), SealedMedia.seal(t.toByteArray(), mid), info = CircleMessageInfo(mode = mode.name, mentions = mentions)))
    }

    /** Autocollant du catalogue : seul son code part, dans l'exemplaire scellé de chacun. */
    suspend fun envoyerAutocollant(cid: String, code: String): Result<Unit> = runCatching {
        require(Autocollants.connu(code)) { Tr.s(R.string.autocollant_inconnu) }
        val t = TexteForme.autocollant(code)
        val mid = fanOut(cid) { d.content(Kinds.C_TEXT, Ext(text = t, stk = code)) }
        store.addMessage(CircleMessage(mid, cid, me(), System.currentTimeMillis(), SealedMedia.seal(t.toByteArray(), mid), info = CircleMessageInfo(autocollant = true)))
    }

    /** Remplace chez tous le texte d'un de mes messages (mêmes limites que Messenger.modifier). */
    suspend fun modifier(messageId: String, texte: String): Result<Unit> = edits.modifier(messageId, texte) { cid, ext ->
        fanOut(cid) { d.content(Kinds.C_EDIT, ext) }
    }

    /** Texte ou autocollant (après déverrouillage), toujours dans sa version actuelle. */
    fun lire(messageId: String): Result<ContenuTexte> = edits.lire(messageId)

    // ================================================================== Mentions

    /** uid → pseudo vérifié des membres SIGNÉS du Cercle, moi compris (liste de choix, surlignage : [MentionRules.spans]). */
    fun mentionable(cid: String): Map<String, String> {
        val c = store.circle(cid) ?: return emptyMap()
        val signed = accepted(c)?.authorized?.keys ?: return emptyMap()
        return c.members.filter { it in signed }
            .associateWith { if (it == me()) d.myHandle() else c.roster[it]?.handle.orEmpty() }
            .filterValues { it.isNotBlank() }
    }

    fun mentionsMe(m: CircleMessage): Boolean = m.from != me() && me() in m.info.mentions

    // ================================================================== Pièces jointes

    /**
     * Photo, vocal ou fichier : chiffré UNE fois (clé neuve), déposé avec pour seuls lecteurs les membres signés ;
     * la clé voyage dans l'exemplaire scellé de chacun. [onProgress] : (morceaux, total), -1 = pause quota.
     */
    suspend fun sendMedia(
        cid: String, kind: Kind, bytes: ByteArray, mime: String?, name: String?, mode: ReadMode,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
    ): Result<Unit> = runCatching {
        val type = when (kind) {
            Kind.IMAGE -> SealedContent.IMAGE
            Kind.VOICE -> SealedContent.VOICE
            Kind.FILE -> SealedContent.FILE
            else -> throw IllegalArgumentException("Type de pièce jointe : $kind")
        }
        require(bytes.isNotEmpty()) { Tr.s(R.string.fichier_vide) }
        require(bytes.size <= Messenger.MAX_MEDIA_BYTES) { Tr.s(R.string.fichier_trop_gros_16_mio) }
        val base = SealedContent(Ids.random(), type, mime = mime, mode = mode.name, sentAt = System.currentTimeMillis(), name = name?.take(120))
        postMedia(cid, base) { readers -> d.messages.attachMedia(base, bytes, readers, onProgress) }
    }

    /** Vidéo déjà transcodée (fichier temporaire privé, effacé par l'appelant), chiffrée par segments. */
    suspend fun sendVideo(
        cid: String, video: com.spiritua.tessera.media.VideoPrep.Prepared, mode: ReadMode,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
    ): Result<Unit> = runCatching {
        val base = SealedContent(
            Ids.random(), SealedContent.VIDEO, mime = "video/mp4", mode = mode.name, sentAt = System.currentTimeMillis(),
            durationMs = video.meta.durationMs, width = video.meta.displayWidth, height = video.meta.displayHeight,
        )
        postMedia(cid, base) { readers -> d.messages.attachVideo(base, video.file, readers, onProgress) }
    }

    private suspend fun postMedia(cid: String, base: SealedContent, attach: suspend (List<String>) -> SealedContent) {
        val readers = audience(cid).second.recipients
        readers.forEach { ikFor(cid, it) } // clé changée : refus AVANT d'envoyer la pièce jointe
        val content = attach(readers)
        val wire = d.content(Kinds.C_MEDIA, Ext(media = base.kind), content)
        val mid = fanOut(cid, readers = readers.toSet()) { wire }
        val desc = CircleMedia.descriptor(content, base.kind) ?: throw IllegalStateException(Tr.s(R.string.contenu_illisible))
        store.addMessage(mediaMessage(mid, cid, me(), System.currentTimeMillis(), desc))
    }

    private fun mediaMessage(mid: String, cid: String, from: String, at: Long, desc: SealedContent): CircleMessage {
        val bytes = d.messages.encodeContent(desc)
        val media = try { SealedMedia.seal(bytes, mid) } finally { bytes.fill(0) }
        val info = CircleMessageInfo(desc.kind, mode = desc.mode, mime = desc.mime, fileName = desc.name, size = desc.size, durationMs = desc.durationMs)
        return CircleMessage(mid, cid, from, at, media, info = info)
    }

    private fun descriptorOf(messageId: String): SealedContent {
        val m = store.messages.value.firstOrNull { it.id == messageId } ?: throw IllegalStateException(Tr.s(R.string.message_introuvable))
        require(m.info.isMedia) { Tr.s(R.string.message_introuvable) }
        val plain = m.media?.open() ?: throw IllegalStateException(Tr.s(R.string.message_efface))
        return try { d.messages.decodeContent(plain) } finally { plain.fill(0) }
    }

    /** Photo, vocal ou fichier en clair, en mémoire seulement (après déverrouillage). */
    suspend fun openMedia(messageId: String): Result<ByteArray> = runCatching {
        be()
        d.messages.fetchMedia(descriptorOf(messageId)).getOrThrow()
    }

    /** Vidéo : chiffré téléchargé, déchiffré à la volée pendant la lecture. */
    suspend fun openVideo(messageId: String): Result<com.spiritua.tessera.media.SealedVideo> = runCatching {
        be()
        d.messages.fetchVideo(descriptorOf(messageId)).getOrThrow()
    }

    // ================================================================== Sondages

    /** Heures serveur des messages de la dernière liste reçue, par Cercle (heure officielle de mes votes). */
    private val serverTimes = java.util.concurrent.ConcurrentHashMap<String, Map<String, Long>>()

    /** Crée un sondage (2 à 6 choix différents) ; renvoie l'identifiant du message. */
    suspend fun createPoll(cid: String, question: String, options: List<String>): Result<String> = runCatching {
        val body = requireNotNull(PollRules.clean(question, options)) { Tr.s(R.string.sondage_invalide, PollRules.MIN_OPTIONS, PollRules.MAX_OPTIONS) }
        val content = d.content(Kinds.C_POLL, Ext(text = body.q, options = body.o))
        val mid = fanOut(cid) { content }
        store.addMessage(pollMessage(mid, cid, me(), System.currentTimeMillis(), content.id, body))
        mid
    }

    private fun pollMessage(mid: String, cid: String, from: String, at: Long, contentId: String, body: PollBody): CircleMessage {
        val bytes = d.json.encodeToString(PollBody.serializer(), body).toByteArray()
        val media = try { SealedMedia.seal(bytes, mid) } finally { bytes.fill(0) }
        return CircleMessage(mid, cid, from, at, media, info = CircleMessageInfo(CircleMessageInfo.POLL, poll = PollRules.ref(from, contentId)))
    }

    /** Question et choix d'un message de sondage (null : autre type, ou effacé). */
    fun poll(m: CircleMessage): PollBody? {
        if (m.info.kind != CircleMessageInfo.POLL) return null
        val plain = runCatching { m.media?.open() }.getOrNull() ?: return null
        return try {
            runCatching { d.json.decodeFromString(PollBody.serializer(), String(plain, Charsets.UTF_8)) }.getOrNull()
        } finally {
            plain.fill(0)
        }
    }

    /** Résultat actuel d'un sondage ; à recalculer quand [CircleStore.pollEvents] change. */
    fun tally(m: CircleMessage, body: PollBody): PollRules.Tally =
        PollRules.tally(m.info.poll.orEmpty(), m.circleId, body.o.size, store.pollEvents.value)

    /** Vote, ou change mon vote, pour le choix [choice] (à partir de 0). */
    suspend fun vote(messageId: String, choice: Int): Result<Unit> = runCatching {
        val (m, body) = openPoll(messageId)
        require(choice in body.o.indices) { Tr.s(R.string.choix_inconnu) }
        if (tally(m, body).votes[me()] != choice) sendPollEvent(m, choice)
    }

    /** Retire mon vote ; sans effet si je n'ai pas voté. */
    suspend fun unvote(messageId: String): Result<Unit> = runCatching {
        val (m, body) = openPoll(messageId)
        if (me() in tally(m, body).votes) sendPollEvent(m, PollRules.WITHDRAW)
    }

    /** Clôture par l'auteur : les votes déposés ensuite ne comptent plus. */
    suspend fun closePoll(messageId: String): Result<Unit> = runCatching {
        val (m, _) = openPoll(messageId)
        require(m.from == me()) { Tr.s(R.string.seul_auteur_clot_sondage) }
        sendPollEvent(m, PollRules.CLOSE)
    }

    private fun openPoll(messageId: String): Pair<CircleMessage, PollBody> {
        val m = store.messages.value.firstOrNull { it.id == messageId } ?: throw IllegalStateException(Tr.s(R.string.message_introuvable))
        val body = poll(m) ?: throw IllegalStateException(Tr.s(R.string.message_introuvable))
        if (tally(m, body).closedAt != null) throw IllegalStateException(Tr.s(R.string.sondage_clos))
        return m to body
    }

    private suspend fun sendPollEvent(m: CircleMessage, choice: Int) {
        val ref = m.info.poll ?: throw IllegalStateException(Tr.s(R.string.message_introuvable))
        val content = if (choice == PollRules.CLOSE) d.content(Kinds.C_CLOSE, Ext(poll = ref)) else d.content(Kinds.C_VOTE, Ext(poll = ref, choice = choice))
        val mid = fanOut(m.circleId) { content }
        store.addPollEvent(PollEvent(mid, m.circleId, ref, me(), choice, System.currentTimeMillis(), pending = true))
        serverTimes[m.circleId]?.get(mid)?.let { store.settlePollEvent(mid, it) }
    }

    // ================================================================== Appels de groupe (calls/AppelsGroupe.kt)

    /** Signal d'appel authentifié : Cercle, expéditeur, signal, heure du serveur. Branché par AppContainer. */
    @Volatile var onAppel: ((String, String, com.spiritua.tessera.calls.GroupeWire, Long) -> Unit)? = null

    /**
     * Qui peut appeler ou rejoindre : membres actuels, présents dans la composition SIGNÉE, clé épinglée inchangée ;
     * sans moi. null si je n'en fais plus partie.
     */
    fun autorisesAppel(cid: String): Set<String>? {
        val c = store.circle(cid)?.takeIf { it.status == Circle.ACTIVE && me() in it.members } ?: return null
        val signes = accepted(c)?.authorized?.keys ?: return emptySet()
        return c.members.filter { it != me() && it in signes && d.vault.contact(it)?.keyChanged != true && c.roster[it]?.keyChanged != true }.toSet()
    }

    /** Change dès qu'une composition ou une clé de contact change. */
    fun compositionsAppel(): kotlinx.coroutines.flow.Flow<Any> =
        kotlinx.coroutines.flow.combine(store.circles, d.vault.contacts) { cercles, contacts ->
            cercles to contacts.map { Triple(it.uid, it.keyChanged, it.ik) }
        }

    fun contactAppel(uid: String): Boolean = d.isActiveContact(uid) && d.vault.contact(uid)?.keyChanged != true
    fun bloqueAppel(uid: String): Boolean = d.vault.contact(uid)?.blocked == true
    fun nomAppel(cid: String, uid: String): String =
        d.vault.contact(uid)?.handle?.takeIf { it.isNotBlank() }?.let { "@$it" } ?: store.circle(cid)?.handleOf(uid) ?: Tr.s(R.string.membre)

    /** Image de profil : celle du contact, sinon celle que le membre a jointe à ses messages de Cercle. */
    fun animalAppel(cid: String, uid: String): String? =
        d.vault.contact(uid)?.animal?.takeIf { it.isNotBlank() } ?: store.circle(cid)?.roster?.get(uid)?.animal?.takeIf { it.isNotBlank() }

    /** Heure serveur d'un dépôt récent (le mien compris), si elle est connue. */
    fun heureServeur(cid: String, mid: String): Long? = serverTimes[cid]?.get(mid)

    /** Un seul document : [signal] pour tous, et à chacun sa propre offre ou réponse de [liens]. Renvoie l'identifiant. */
    suspend fun envoyerAppel(
        cid: String, signal: com.spiritua.tessera.calls.GroupeWire, liens: Map<String, com.spiritua.tessera.calls.LienWire>,
    ): Result<String> = runCatching {
        val sonne = signal.op == com.spiritua.tessera.calls.GroupeSignal.SONNER
        // La composition signée n'accompagne que la sonnerie : un SDP reste ainsi dans un petit palier.
        fanOut(cid, roster = sonne) { uid -> d.content(Kinds.C_APPEL, Ext(cid = cid, appel = signal.copy(l = liens[uid]))) }
    }

    /** Écoute ce Cercle pendant un appel, même quand l'écran principal n'écoute plus (appli verrouillée). Suspend. */
    suspend fun ecouterAppel(cid: String) {
        val b = backend ?: return
        coroutineScope {
            launch { b.watchCircle(cid).collect { sc -> onCircleDoc(cid, sc) } }
            launch { b.messages(cid, System.currentTimeMillis() - 10 * 60_000L).collect { process(cid, it, suivi = false) } }
        }
    }

    // ================================================================== Réception

    /** Expéditeurs pas encore vérifiables (réseau) : réessayés à chaque arrivée. Le repère de lecture les attend. */
    private val aReessayer = HashMap<String, Map<String, ServerCircleMsg>>()

    /** [suivi] : l'écoute principale, sans trou, dont la place atteinte est gardée ; l'autre ne couvre que les 10 dernières minutes. */
    private suspend fun process(cid: String, list: List<ServerCircleMsg>, suivi: Boolean) = processMutex.withLock {
        // Deux écoutes possibles pendant un appel, dont une partielle : on complète au lieu de remplacer.
        val limite = System.currentTimeMillis() - 25L * 3_600_000
        serverTimes[cid] = serverTimes[cid].orEmpty().filterValues { it > limite } + list.associate { it.id to it.at }
        val attente = LinkedHashMap<String, ServerCircleMsg>()
        for (m in (aReessayer[cid].orEmpty().filterValues { it.at > limite } + list.associateBy { it.id }).values.sortedBy { it.at }) {
            if (store.isSeen(m.id)) {
                store.settlePollEvent(m.id, m.at)
                continue
            }
            val slot = GroupEnvelope.slotFor(m.env, m.order, m.slot, me())
            if (slot == null) { store.markSeen(m.id); continue }
            val opened = d.messages.open(InboxItem(m.id, slot, m.at, "s")).getOrElse { e ->
                if (e !is UnverifiableException) store.markSeen(m.id) else attente[m.id] = m
                null
            } ?: continue
            store.markSeen(m.id)
            // Exemplaire scellé pour un autre Cercle, recopié ici (cid absent : ancienne version).
            if (d.ext(opened.content)?.cid?.let { it != cid } == true) continue
            val from = opened.senderUid
            if (from !in m.order || from == me()) continue
            if (store.circle(cid) == null) return@withLock
            // Composition signée jointe au message : vérifiée avec la clé épinglée du responsable.
            d.ext(opened.content)?.let { e -> if (e.sr != null) acceptRoster(cid, e.sr, e.ss, fromMessage = true) }
            val circle = store.circle(cid) ?: return@withLock
            val roster = accepted(circle)
            // Expéditeur hors composition signée (fantôme ajouté par le serveur) : message refusé (AUD-03).
            val signedIk = roster?.authorized?.get(from)
            if (signedIk == null) {
                if (from !in circle.unsigned) refreshUnsigned(cid, (circle.members + from).distinct())
                continue
            }
            // La clé de session doit être la clé épinglée (contact) ou la clé signée par le responsable.
            val expectedIk = d.vault.contact(from)?.ik?.let { d.b64d.decode(it) } ?: signedIk
            val ik = opened.senderIdentity
            if (ik == null || !MessageDigest.isEqual(ik, expectedIk)) {
                val known = circle.roster[from] ?: CircleMember(from)
                if (!known.keyChanged) store.updateCircle(cid) { it.copy(roster = it.roster + (from to known.copy(keyChanged = true, verified = false))) }
                continue
            }
            runCatching { d.ext(opened.content)?.animal?.let { noteAnimal(cid, from, it) } }
            runCatching { noterFonctions(cid, from, Fonctions.lue(opened.content)) }
            runCatching { handleCircle(cid, m, from, opened.content) }
        }
        aReessayer[cid] = attente.entries.toList().takeLast(50).associate { it.key to it.value }
        if (suivi) {
            val lu = attente.values.minOfOrNull { it.at - 1 } ?: list.maxOfOrNull { it.at }
            if (lu != null) store.avancerCurseur(cid, lu)
        }
    }

    /** Image de profil jointe par l'expéditeur (déjà authentifié) : un code de portrait de l'appli, ou vide. */
    private fun noteAnimal(cid: String, from: String, code: String) {
        if (code.isNotEmpty() && !ANIMAL.matches(code)) return
        val known = store.circle(cid)?.roster?.get(from) ?: CircleMember(from)
        if (known.animal != code) store.updateCircle(cid) { it.copy(roster = it.roster + (from to (it.roster[from] ?: known).copy(animal = code))) }
    }

    private fun noterFonctions(cid: String, from: String, v: Int) {
        if (v > (store.circle(cid)?.roster?.get(from)?.fonctions ?: 0)) {
            store.updateCircle(cid) { it.copy(roster = it.roster + (from to (it.roster[from] ?: CircleMember(from)).copy(fonctions = v))) }
        }
    }

    /**
     * Pseudos des membres dont le téléphone n'a pas encore montré, ici ou en conversation à deux, qu'il sait afficher
     * [minimum] : à dire avant l'envoi, sans le bloquer.
     */
    fun pasAJour(cid: String, minimum: Int): List<String> {
        val c = store.circle(cid) ?: return emptyList()
        val signes = accepted(c)?.authorized?.keys ?: return emptyList()
        return c.members.filter { it != me() && it in signes && maxOf(c.roster[it]?.fonctions ?: 0, d.vault.contact(it)?.fonctions ?: 0) < minimum }
            .map { nomAppel(cid, it) }
    }

    /** Dernière arrivée annoncée par membre : une seule réponse automatique toutes les 10 min. */
    private val arrivees = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private suspend fun handleCircle(cid: String, m: ServerCircleMsg, from: String, c: SealedContent) {
        val e = d.ext(c) ?: return
        when (c.kind) {
            Kinds.C_TEXT -> {
                val recu = e.text?.take(4000) ?: return
                val autocollant = TexteForme.de(recu, e.stk, null) == com.spiritua.tessera.data.Forme.AUTOCOLLANT
                val modif = edits.enAttente(cid, m, from, ordinaire = !autocollant)
                val t = modif?.texte ?: recu
                val mentions = MentionRules.accept(t, e.mentions, mentionable(cid))
                store.addMessage(CircleMessage(m.id, cid, from, m.at, SealedMedia.seal(t.toByteArray(), m.id), info = CircleMessageInfo(mode = ReadMode.fromKey(c.mode).name, mentions = mentions, autocollant = autocollant, revision = modif?.rev ?: 0)))
            }
            Kinds.C_EDIT -> edits.recevoir(cid, m, from, e)
            Kinds.C_MEDIA -> CircleMedia.descriptor(c, e.media)?.let { store.addMessage(mediaMessage(m.id, cid, from, m.at, it)) }
            Kinds.C_POLL -> {
                val body = PollRules.clean(e.text ?: return, e.options ?: return) ?: return
                // Même référence deux fois : le premier sondage reste (les votes déjà reçus portent sur lui).
                if (!Ids.isValid(c.id) || store.messages.value.any { it.info.poll == PollRules.ref(from, c.id) }) return
                store.addMessage(pollMessage(m.id, cid, from, m.at, c.id, body))
            }
            Kinds.C_VOTE -> {
                val ref = e.poll?.takeIf { PollRules.isRef(it) } ?: return
                val choice = e.choice?.takeIf { PollRules.isVote(it) } ?: return
                store.addPollEvent(PollEvent(m.id, cid, ref, from, choice, m.at))
            }
            Kinds.C_CLOSE -> {
                val ref = e.poll?.takeIf { PollRules.isRef(it) && PollRules.authorOf(it) == from } ?: return
                store.addPollEvent(PollEvent(m.id, cid, ref, from, PollRules.CLOSE, m.at))
            }
            Kinds.C_JOIN -> {
                val handle = e.name ?: return
                if (transport.lookupHandle(handle) != from) return
                store.updateCircle(cid) { it.copy(roster = it.roster + (from to (it.roster[from] ?: CircleMember(from)).copy(handle = handle))) }
                val avant = arrivees.put("$cid/$from", m.at)
                if (avant != null && m.at - avant < 600_000L) return
                systemNote(cid, Tr.s(R.string.rejoint_cercle, handle))
                // Le responsable partage les pseudos connus avec le nouveau venu (et les autres).
                val circle = store.circle(cid) ?: return
                if (circle.owner == me()) {
                    val roster = circle.roster.values.filter { it.handle.isNotBlank() && it.uid in circle.members }.map { RosterEntry(it.uid, it.handle) }
                    runCatching { fanOut(cid) { d.content(Kinds.C_ROSTER, Ext(roster = roster)) } }
                }
            }
            Kinds.C_ROSTER -> {
                val circle = store.circle(cid) ?: return
                if (from != circle.owner) return
                for (r in e.roster.orEmpty().take(CircleRules.MAX)) {
                    val cur = circle.roster[r.uid]
                    if (cur != null && cur.handle.isNotBlank()) continue
                    if (transport.lookupHandle(r.handle) == r.uid) {
                        store.updateCircle(cid) { it.copy(roster = it.roster + (r.uid to (cur ?: CircleMember(r.uid)).copy(handle = r.handle))) }
                    }
                }
            }
            Kinds.C_APPEL -> {
                // Le serveur pourrait recopier un exemplaire d'un Cercle dans un autre : le Cercle scellé fait foi.
                val s = e.appel?.takeIf { e.cid == cid && com.spiritua.tessera.calls.GroupeSignal.valide(it) } ?: return
                if (from in autorisesAppel(cid).orEmpty()) onAppel?.invoke(cid, from, s, m.at)
            }
            Kinds.V_SHARE -> receiveShare(cid, from, e)
            Kinds.V_ASK -> receiveAsk(from, e)
        }
    }

    // ================================================================== Coffre de Cercle (Shamir)

    /**
     * Crée un coffre : clé AES-256 aléatoire, contenu chiffré sur le serveur (vaults/{vid}),
     * clé découpée en n parts (n = membres actuels, seuil [k]) ; chaque membre reçoit SA part scellée
     * et les engagements de toutes les parts. Aucune part n'est stockée sur le serveur.
     */
    suspend fun createVault(cid: String, title: String, secret: String, k: Int): Result<String> = runCatching {
        val t = com.spiritua.tessera.security.InputRules.singleLine(title, com.spiritua.tessera.security.InputRules.VAULT_TITLE_MAX)
        require(t.isNotEmpty() && secret.isNotBlank()) { Tr.s(R.string.titre_contenu_requis) }
        val sc = be().fetchCircle(cid).getOrThrow() ?: throw IllegalStateException(Tr.s(R.string.cercle_introuvable))
        val members = sc.members
        require(members.size >= 3) { Tr.s(R.string.il_faut_au_moins_3) }
        require(members.size <= VaultRules.MAX_MEMBERS) { Tr.s(R.string.coffre_membres_au_plus, VaultRules.MAX_MEMBERS) }
        val signed = store.circle(cid)?.let { accepted(it) } ?: (if (sc.owner == me()) ownerSign(cid, sc) else null)
            ?: throw IllegalStateException(Tr.s(R.string.attente_composition_signee))
        require(members.all { it in signed.authorized }) { Tr.s(R.string.composition_cercle_change_recommence) }
        require(k in 2..members.size) { Tr.s(R.string.seuil_entre_2, members.size) }
        val vid = Ids.random()
        val key = MediaCipher.newKey()
        val shares: List<Shamir.Share> = try {
            val plain = d.json.encodeToString(VaultPlain.serializer(), VaultPlain(t, secret.take(3000))).toByteArray()
            val env = try { VaultCrypto.seal(key, plain, VaultCrypto.aad(vid, 1)) } finally { plain.fill(0) }
            be().createVault(vid, members, k, env).getOrThrow()
            Shamir.split(key, members.size, k)
        } finally {
            key.fill(0)
        }
        try {
            val commits = shares.map { d.b64.encodeToString(VaultCrypto.commitment(it)) }
            fanOut(cid, expected = members) { uid ->
                val i = members.indexOf(uid)
                d.content(
                    Kinds.V_SHARE,
                    Ext(vid = vid, cid = cid, k = k, x = i + 1, share = d.b64.encodeToString(shares[i].encode()), commits = commits, members = members, title = t),
                )
            }
            val mine = members.indexOf(me())
            store.upsertVault(VaultEntry(vid, cid, t, members, k, 1, d.b64.encodeToString(shares[mine].encode()), commits, me(), System.currentTimeMillis()))
        } finally {
            shares.forEach { it.y.fill(0) }
        }
        systemNote(cid, Tr.s(R.string.coffre_cree_cles_sur_pour, t, k, members.size))
        vid
    }

    /** Part reçue à la création d'un coffre : vérifiée contre le serveur et les engagements. */
    private suspend fun receiveShare(cid: String, from: String, e: Ext) {
        val vid = e.vid ?: return
        // Ma part ne se remplace jamais : un membre détruirait le coffre à lui seul.
        if (store.vault(vid) != null) return
        val sv = be().fetchVault(vid) ?: return
        if (sv.owner.isNotEmpty() && sv.owner != from) return
        val members = e.members ?: return
        val commits = e.commits ?: return
        val k = e.k ?: return
        if (sv.members != members || sv.k != k || from !in members || me() !in members || commits.size != members.size) return
        val signed = store.circle(cid)?.let { accepted(it) } ?: return
        if (!members.all { it in signed.authorized }) return
        val x = e.x ?: return
        if (x != members.indexOf(me()) + 1) return
        val shareB64 = e.share ?: return
        val share = runCatching { Shamir.Share.decode(d.b64d.decode(shareB64)) }.getOrNull() ?: return
        if (share.x != x || !MessageDigest.isEqual(VaultCrypto.commitment(share), d.b64d.decode(commits[x - 1]))) return
        store.upsertVault(VaultEntry(vid, cid, com.spiritua.tessera.security.InputRules.singleLine(e.title ?: Tr.s(R.string.coffre), com.spiritua.tessera.security.InputRules.VAULT_TITLE_MAX).ifEmpty { Tr.s(R.string.coffre) }, members, k, sv.version, shareB64, commits, from, System.currentTimeMillis()))
        systemNote(cid, Tr.s(R.string.vault_created_note, store.circle(cid)?.handleOf(from) ?: Tr.s(R.string.un_membre_cap), com.spiritua.tessera.security.InputRules.singleLine(e.title ?: Tr.s(R.string.coffre), com.spiritua.tessera.security.InputRules.VAULT_TITLE_MAX).ifEmpty { Tr.s(R.string.coffre) }))
    }

    /** Je demande l'ouverture : délai de 10 min, les autres membres sont prévenus (scellé). */
    suspend fun requestOpen(vid: String): Result<OpenRequest> = runCatching {
        val v = store.vault(vid) ?: throw IllegalStateException(Tr.s(R.string.coffre_inconnu))
        val oid = Ids.random()
        val exp = be().requestOpening(vid, oid).getOrThrow()
        val o = OpenRequest(vid, oid, me(), exp, given = true)
        store.upsertOpen(o)
        runCatching { fanOut(v.circleId) { d.content(Kinds.V_ASK, Ext(vid = vid, oid = oid)) } }
            .onFailure { store.log(Tr.s(R.string.membres_non_prevenus), com.spiritua.tessera.transport.firebase.FirebaseErrors.safe(it, Tr.s(R.string.reseau)), 0xFFA4ABA7) }
        o
    }

    private suspend fun receiveAsk(from: String, e: Ext) {
        val vid = e.vid ?: return
        val oid = e.oid?.takeIf { Ids.isValid(it) } ?: return
        val v = store.vault(vid) ?: return
        if (from !in v.members) return
        val (by, exp) = be().openingBy(vid, oid) ?: return
        if (by != from || System.currentTimeMillis() >= exp) return
        store.upsertOpen(OpenRequest(vid, oid, from, exp))
        store.log(Tr.s(R.string.vault_open_log, store.circle(v.circleId)?.handleOf(from) ?: Tr.s(R.string.un_membre_cap), v.title), Tr.s(R.string.donne_part_dans_10_min), 0xFFD8BE7A)
    }

    /** J'accorde ma part (après déverrouillage) : scellée pour le seul demandeur, une fois. */
    suspend fun givePart(openId: String): Result<Unit> = runCatching {
        val o = store.opens.value.firstOrNull { it.openId == openId } ?: throw IllegalStateException(Tr.s(R.string.demande_expiree))
        require(o.by != me() && !o.given) { Tr.s(R.string.deja_donnee) }
        require(System.currentTimeMillis() < o.expiresAt) { Tr.s(R.string.delai_depasse) }
        val v = store.vault(o.vaultId) ?: throw IllegalStateException(Tr.s(R.string.coffre_inconnu))
        val x = v.members.indexOf(me()) + 1
        val ik = ikFor(v.circleId, o.by)
        val content = d.content(Kinds.V_PART, Ext(vid = v.id, oid = o.openId, x = x, share = v.myShare))
        val env = d.messages.seal(o.by, content, ik)
        be().postPart(v.id, o.openId, env).getOrThrow()
        store.upsertOpen(o.copy(given = true))
    }

    fun refusePart(openId: String) {
        store.opens.value.firstOrNull { it.openId == openId }?.let { store.upsertOpen(it.copy(refused = true)) }
    }

    /**
     * Attend les parts jusqu'au seuil (ou la fin du délai), les vérifie une à une
     * ([VaultRules.checkPart] : bonne ouverture, bon membre, pas de doublon, engagement), puis
     * reconstitue la clé EN MÉMOIRE, déchiffre et efface la clé. [onProgress] (parts valides, seuil).
     */
    suspend fun awaitOpening(openId: String, onProgress: (Int, Int, String?) -> Unit): Result<VaultPlain> = runCatching {
        val o = store.opens.value.firstOrNull { it.openId == openId && it.by == me() } ?: throw IllegalStateException(Tr.s(R.string.demande_inconnue))
        val v = store.vault(o.vaultId) ?: throw IllegalStateException(Tr.s(R.string.coffre_inconnu))
        val commits = v.commitments.map { d.b64d.decode(it) }
        val mine = Shamir.Share.decode(d.b64d.decode(v.myShare))
        val received = linkedMapOf(mine.x to mine)
        val seen = mutableSetOf<String>()
        onProgress(received.size, v.k, null)
        try {
            try {
                withTimeout((o.expiresAt - System.currentTimeMillis()).coerceAtLeast(1L)) {
                be().parts(v.id, o.openId).first { list ->
                    for ((uid, env) in list) {
                        if (!seen.add(uid)) continue
                        val opened = d.messages.open(InboxItem("${o.openId}/$uid", env, System.currentTimeMillis(), "s")).getOrNull() ?: continue
                        val e = d.ext(opened.content)
                        if (opened.senderUid != uid || opened.content.kind != Kinds.V_PART || e == null) continue
                        val part = VaultRules.Part(e.vid ?: "", e.oid ?: "", e.x ?: -1, runCatching { d.b64d.decode(e.share ?: "") }.getOrDefault(ByteArray(0)))
                        val verdict = VaultRules.checkPart(part, uid, v.id, o.openId, v.members, commits, received.keys)
                        if (verdict == VaultRules.Verdict.OK) {
                            received[part.x] = Shamir.Share.decode(part.share)
                            onProgress(received.size, v.k, null)
                        } else {
                            onProgress(received.size, v.k, Tr.s(R.string.vault_part_rejected, store.circle(v.circleId)?.handleOf(uid) ?: Tr.s(R.string.membre_lower), verdict))
                        }
                    }
                    received.size >= v.k
                }
                }
            } catch (e: TimeoutCancellationException) {
                throw IllegalStateException(Tr.s(R.string.delai_10_min_depasse_cle, received.size, v.k))
            }
            val sv = be().fetchVault(v.id) ?: throw IllegalStateException(Tr.s(R.string.coffre_supprime))
            val key = Shamir.combine(received.values.take(v.k))
            try {
                val plain = VaultCrypto.open(key, sv.env, VaultCrypto.aad(v.id, sv.version))
                try {
                    d.json.decodeFromString(VaultPlain.serializer(), String(plain, Charsets.UTF_8))
                } finally {
                    plain.fill(0)
                }
            } finally {
                key.fill(0)
            }
        } finally {
            received.values.forEach { it.y.fill(0) }
            be().closeOpening(v.id, o.openId, seen.toList())
            store.removeOpen(o.openId)
        }
    }

    suspend fun deleteVault(vid: String): Result<Unit> = runCatching {
        be().deleteVault(vid)
        store.removeVault(vid)
    }

    fun wipe() = store.wipe()

    private companion object {
        /** Même forme que ui/components/Portraits.CODE. */
        val ANIMAL = Regex("[a-z]{2,20}-[a-z]{2,12}")
    }
}
