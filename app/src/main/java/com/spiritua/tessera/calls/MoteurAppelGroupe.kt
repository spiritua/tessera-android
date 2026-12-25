package com.spiritua.tessera.calls

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.spiritua.tessera.R
import com.spiritua.tessera.calls.AppelsGroupe.EnCours
import com.spiritua.tessera.calls.AppelsGroupe.Etat
import com.spiritua.tessera.calls.AppelsGroupe.Manque
import com.spiritua.tessera.calls.AppelsGroupe.Participant
import com.spiritua.tessera.calls.AppelsGroupe.Phase
import com.spiritua.tessera.calls.AppelsGroupe.PhaseParticipant
import com.spiritua.tessera.calls.LogiqueAppelGroupe.Effet
import com.spiritua.tessera.calls.LogiqueAppelGroupe.Etape
import com.spiritua.tessera.calls.LogiqueAppelGroupe.Fin
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.transport.Ids
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.CandidatePairChangeEvent
import org.webrtc.DataChannel
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RTCStatsReport
import org.webrtc.RtpReceiver
import org.webrtc.RtpSender
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SoftwareVideoDecoderFactory
import org.webrtc.SoftwareVideoEncoderFactory
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoCodecInfo
import org.webrtc.VideoDecoder
import org.webrtc.VideoDecoderFactory
import org.webrtc.VideoEncoder
import org.webrtc.VideoEncoderFactory
import org.webrtc.VideoFrame
import org.webrtc.VideoProcessor
import org.webrtc.VideoSink
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Appels de groupe WebRTC. Les décisions sont prises par [LogiqueAppelGroupe] (pure, testée) ; ici on les exécute :
 * connexions, micro, caméra, son, dépôts scellés, état pour l'écran. Tout tourne sur un seul fil ([scope]).
 *
 * Sécurité, comme pour l'appel à deux ([WebRtcCallEngine]) : l'offre et la réponse de chaque paire, empreinte DTLS
 * comprise, sont scellées par la session Signal de cette paire, et WebRTC refuse tout autre certificat. En plus, une
 * réponse cite l'empreinte de l'offre à laquelle elle répond. Fabrique WebRTC distincte de celle de l'appel à deux.
 */
class MoteurAppelGroupe(
    context: Context,
    private val canal: CanalGroupe,
    private val moi: () -> String,
    /** Raison de refuser tout appel sur ce téléphone (appareil lié) ; null = autorisé. */
    private val bloque: () -> String? = { null },
) : AppelsGroupe {
    private val app = context.applicationContext
    private val dispatcher = Executors.newSingleThreadExecutor { r -> Thread(r, "luzelle-appel-groupe") }.asCoroutineDispatcher()
    /** Une erreur imprévue termine l'appel avec un message : elle ne ferme jamais l'appli. */
    private val filet = CoroutineExceptionHandler { _, _ ->
        secours { runCatching { faire(logique.raccrocher(maintenant())) } }
    }
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + dispatcher + filet)
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, _ -> })
    private fun secours(bloc: () -> Unit) { CoroutineScope(dispatcher + CoroutineExceptionHandler { _, _ -> }).launch { bloc() } }

    private val _etat = MutableStateFlow(Etat())
    override val etat: StateFlow<Etat> = _etat.asStateFlow()
    private val _enCours = MutableStateFlow<List<EnCours>>(emptyList())
    override val enCours: StateFlow<List<EnCours>> = _enCours.asStateFlow()
    private val _manques = MutableStateFlow<List<Manque>>(emptyList())
    override val manques: StateFlow<List<Manque>> = _manques.asStateFlow()

    /** Branchés par AppContainer, comme pour l'appel à deux. */
    @Volatile var relayOnly: () -> Boolean = { false }
    @Volatile var relais: suspend (Long) -> List<ServeurIce> = { emptyList() }
    /** Un appel à deux est-il en cours ? */
    @Volatile var occupeAilleurs: () -> Boolean = { false }

    /**
     * Les écrans existent-ils ? Faux : cette version se comporte comme une ancienne, elle ignore les signaux
     * (sinon le téléphone sonnerait sans rien pour répondre).
     */
    @Volatile var ecransPrets = false

    /** Appel de groupe en cours ou qui sonne (l'appel à deux répond alors « occupé »). */
    val occupe: Boolean get() = _etat.value.occupe

    private val logique = LogiqueAppelGroupe(moi, { Ids.random() }, { canal.autorises(it) })
    private val audio = CallAudio(app)
    private fun maintenant() = SystemClock.elapsedRealtime()
    private fun permis(p: String) = ContextCompat.checkSelfPermission(app, p) == PackageManager.PERMISSION_GRANTED

    // ---- Appel courant (fil [scope]) ----
    private class Rtc(val uid: String, val lid: String) {
        var pc: PeerConnection? = null
        var dc: DataChannel? = null
        var travail: Job? = null
        var coupure: Job? = null
        val collecte = MutableStateFlow(PeerConnection.IceGatheringState.NEW)
        var offre: String? = null
        var emojis: List<CallSignal.SasEmoji> = emptyList()
        var envoiAudio: RtpSender? = null
        var envoiVideo: RtpSender? = null
        var recoitAudio: RtpReceiver? = null
        var image: VideoTrack? = null
        var camera = false
        var muet = false
        var relaye: Boolean? = null
        var ouvert = false
        var detruit = false
        val parole = DetecteurParole()
    }

    /** Préparation avant d'annoncer quoi que ce soit (relais demandé, micro ouvert). */
    private class Preparation(val cid: String, val video: Boolean, val phase: Phase)

    private val rtcs = LinkedHashMap<String, Rtc>()
    /** Connexions quittées, le temps que l'adieu parte. */
    private val mourants = ArrayList<Rtc>()
    private var preparation: Preparation? = null
    private var mediaOuvert = false
    private var liberation: Job? = null
    private var battement: Job? = null
    private var ecoute: Job? = null
    private var ecouteCid = ""
    private var retour: Job? = null
    /** Personnes hors de mes contacts à qui j'accepte de montrer mon adresse IP, pour cet appel. */
    private val directAcceptes = HashSet<String>()
    private var relaisSeulement = false
    private var microCoupe = false
    private var cameraAllumee = false
    private var cameraAvant = true
    private var hautParleur = false
    private var dejaAffichee = LogiqueAppelGroupe.Phase.REPOS
    private var messageFin: String? = null
    private val maParole = DetecteurParole()

    // ---- WebRTC ----
    private var fabrique: PeerConnectionFactory? = null
    @Volatile private var egl: EglBase? = null
    override val eglContext: EglBase.Context? get() = egl?.eglBaseContext
    private var sourceAudio: AudioSource? = null
    private var pisteAudio: AudioTrack? = null
    private var sourceVideo: VideoSource? = null
    private var capteur: CameraVideoCapturer? = null
    private var texture: SurfaceTextureHelper? = null
    private var reglage = QualiteGroupe.pour(1)

    private val verrouImages = Any()
    private var pisteVideo: VideoTrack? = null
    private var sinkLocal: VideoSink? = null
    private val sinks = HashMap<String, VideoSink>()
    private val images = HashMap<String, VideoTrack>()

    private val depots = Channel<Effet.Envoyer>(Channel.UNLIMITED)

    init {
        io.launch { for (e in depots) deposer(e) }
        io.launch { canal.compositions.collect { scope.launch { faire(logique.compositionChangee(maintenant())) } } }
    }

    // ======================================================================== Commandes

    override fun lancer(cid: String, video: Boolean) { scope.launch { entrer(cid, video, Phase.LANCEMENT) { logique.lancer(cid, video, maintenant()) } } }

    override fun rejoindre(cid: String, camera: Boolean) { scope.launch { entrer(cid, camera, Phase.CONNEXION) { logique.rejoindre(cid, camera, maintenant()) } } }

    override fun accepter(camera: Boolean) {
        scope.launch {
            val s = logique.session?.takeIf { it.phase == LogiqueAppelGroupe.Phase.SONNE } ?: return@launch
            entrer(s.cid, camera, Phase.CONNEXION) { logique.accepter(maintenant()) }
        }
    }

    private suspend fun entrer(cid: String, video: Boolean, phase: Phase, commencer: () -> List<Effet>) {
        val s = logique.session
        if (preparation != null || s?.engage == true) return
        val sonne = s?.phase == LogiqueAppelGroupe.Phase.SONNE
        if (sonne && s?.cid != cid) return refuser(cid, Tr.s(R.string.appel_groupe_deja))
        if (!canal.enLigne) return refuser(cid, Tr.s(R.string.appels_indisponibles_mode_demo_hors))
        bloque()?.let { return refuser(cid, it) }
        if (occupeAilleurs()) return refuser(cid, Tr.s(R.string.appel_groupe_deja))
        if (canal.autorises(cid).isNullOrEmpty()) return refuser(cid, Tr.s(R.string.appel_groupe_exclu))
        if (!permis(Manifest.permission.RECORD_AUDIO)) return refuser(cid, Tr.s(R.string.autorise_micro_pour_appeler))
        val p = Preparation(cid, video, phase)
        preparation = p
        retour?.cancel()
        messageFin = null
        directAcceptes.clear()
        relaisSeulement = relayOnly()
        microCoupe = false
        hautParleur = video
        audio.stopRinging()
        try {
            publier()
            liberation?.join()
            ouvrirMedia(video)
            // Les signaux des autres doivent arriver même si l'appli se verrouille.
            ecouter(cid)
            val serveurs = relais(if (relaisSeulement) RelaisAppel.ATTENTE_RELAIS_SEUL_MS else RelaisAppel.ATTENTE_MS)
            if (preparation !== p) return
            preparation = null
            if (relaisSeulement && serveurs.isEmpty()) {
                if (sonne) faire(logique.raccrocher(maintenant()))
                return refuser(cid, Tr.s(R.string.relais_indisponible_appel_refuse))
            }
            faire(commencer())
            // La sonnerie a pu s'arrêter pendant la préparation.
            if (logique.session?.engage != true) { fermerMedia(); publier() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            preparation = null
            faire(logique.raccrocher(maintenant()))
            refuser(cid, Tr.s(R.string.call_failed_reason, Tr.s(R.string.reason_webrtc_error)))
        }
    }

    /** Appel non commencé : phase TERMINE avec la raison. */
    private fun refuser(cid: String, raison: String) {
        preparation = null
        if (logique.session?.phase != LogiqueAppelGroupe.Phase.SONNE) logique.oublier()
        fermerMedia()
        messageFin = raison
        _etat.value = Etat(Phase.TERMINE, cid, canal.nomCercle(cid), message = raison)
        programmerRetour()
    }

    override fun raccrocher() {
        scope.launch {
            val p = preparation
            if (p != null) {
                preparation = null
                faire(logique.raccrocher(maintenant()))
                refuser(p.cid, Tr.s(R.string.appel_termine_2))
            } else faire(logique.raccrocher(maintenant()))
        }
    }

    override fun fermer() { scope.launch { if (_etat.value.phase == Phase.TERMINE) reposer() } }
    override fun oublierManques() { scope.launch { logique.oublierManques(); publier() } }
    override fun relancer(uid: String?) { scope.launch { faire(logique.relancer(uid, maintenant())) } }

    override fun accepterConnexionDirecte(uid: String) {
        scope.launch {
            val s = logique.session?.takeIf { it.engage } ?: return@launch
            directAcceptes += uid
            if (s.liens[uid]?.erreur == LogiqueAppelGroupe.Erreur.ACCORD_REQUIS) faire(logique.relancer(uid, maintenant()))
        }
    }

    override fun basculerMicro() {
        scope.launch {
            if (!mediaOuvert) return@launch
            microCoupe = !microCoupe
            runCatching { pisteAudio?.setEnabled(!microCoupe) }
            diffuser(if (microCoupe) "mic:0" else "mic:1")
            publier()
        }
    }

    override fun basculerHautParleur() {
        scope.launch {
            if (!mediaOuvert) return@launch
            hautParleur = !hautParleur
            audio.setSpeaker(hautParleur)
            publier()
        }
    }

    override fun basculerCamera() {
        scope.launch {
            if (!mediaOuvert) return@launch
            if (cameraAllumee) {
                eteindreCamera()
            } else {
                if (!permis(Manifest.permission.CAMERA)) return@launch
                CallService.start(app, camera = true)
                cameraAllumee = allumerCamera()
            }
            diffuser(if (cameraAllumee) "cam:1" else "cam:0")
            publier()
        }
    }

    override fun retournerCamera() {
        scope.launch {
            capteur?.switchCamera(object : CameraVideoCapturer.CameraSwitchHandler {
                override fun onCameraSwitchDone(isFrontCamera: Boolean) { scope.launch { cameraAvant = isFrontCamera; publier() } }
                override fun onCameraSwitchError(errorDescription: String?) {}
            })
        }
    }

    override fun imageLocale(sink: VideoSink?) {
        synchronized(verrouImages) {
            sinkLocal?.let { s -> runCatching { pisteVideo?.removeSink(s) } }
            sinkLocal = sink
            sink?.let { s -> runCatching { pisteVideo?.addSink(s) } }
        }
    }

    override fun imageDistante(uid: String, sink: VideoSink?) {
        synchronized(verrouImages) {
            sinks.remove(uid)?.let { s -> runCatching { images[uid]?.removeSink(s) } }
            if (sink != null) {
                sinks[uid] = sink
                runCatching { images[uid]?.addSink(sink) }
            }
        }
    }

    // ======================================================================== Signaux

    /** Signal scellé d'un membre signé (CircleEngine.onAppel). */
    fun recevoir(cid: String, de: String, signal: GroupeWire, at: Long) {
        if (!ecransPrets || bloque() != null) return
        scope.launch {
            val mur = System.currentTimeMillis()
            val peut = CallSignal.canRing(at, mur) && preparation == null && !occupeAilleurs()
            // Personne bloquée : elle ne me fait pas sonner et ne laisse pas d'appel manqué.
            val s = if (signal.op == GroupeSignal.SONNER && canal.bloque(de)) signal.copy(op = GroupeSignal.PRESENT) else signal
            faire(logique.recevoir(cid, de, s, at, mur - at, maintenant(), peut))
            // Relais demandé pendant la sonnerie : prêt quand on décroche.
            if (logique.session?.phase == LogiqueAppelGroupe.Phase.SONNE) io.launch { relais(RelaisAppel.ATTENTE_MS) }
        }
    }

    /** Un dépôt à la fois, dans l'ordre. */
    private suspend fun deposer(e: Effet.Envoyer) {
        val mid = withTimeoutOrNull(ENVOI_MS) { canal.envoyer(e.cid, e.signal, e.liens).getOrNull() }
        scope.launch { faire(logique.envoiFini(e.lot, mid != null, maintenant())) }
        if (mid == null || e.signal.op == GroupeSignal.PARTI) return
        io.launch {
            repeat(50) {
                canal.heureServeur(e.cid, mid)?.let { at ->
                    scope.launch { faire(logique.heureServeur(e.signal.g, at, maintenant())) }
                    return@launch
                }
                delay(200)
            }
        }
    }

    private fun ecouter(cid: String) {
        if (ecoute?.isActive == true && ecouteCid == cid) return
        ecoute?.cancel()
        ecouteCid = cid
        ecoute = io.launch { runCatching { canal.ecouter(cid) } }
    }

    // ======================================================================== Exécution des décisions

    private fun faire(effets: List<Effet>) {
        for (e in effets) when (e) {
            is Effet.CreerOffre -> travailler(e.uid, e.lid) { offrir(it) }
            is Effet.CreerReponse -> travailler(e.uid, e.lid) { repondre(it, e.z) }
            is Effet.AppliquerReponse -> rtcs[e.lid]?.let { r -> r.travail = scope.launch { proteger(r) { appliquer(r, e.z, e.h) } } }
            is Effet.Fermer -> rtcs.remove(e.lid)?.let { couper(it, e.adieu) }
            is Effet.Envoyer -> depots.trySend(e)
        }
        battre()
        adapter()
        publier()
    }

    private fun travailler(uid: String, lid: String, bloc: suspend (Rtc) -> Unit) {
        val r = Rtc(uid, lid)
        rtcs[lid] = r
        r.travail = scope.launch { proteger(r) { bloc(r) } }
    }

    private suspend fun proteger(r: Rtc, bloc: suspend () -> Unit) {
        try {
            bloc()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            if (!r.detruit) faire(logique.coupe(r.uid, r.lid, maintenant()))
        }
    }

    private fun impossible(r: Rtc, erreur: LogiqueAppelGroupe.Erreur) = faire(logique.impossible(r.uid, r.lid, erreur, maintenant()))

    /** Ouvre la connexion avec [r], ou signale pourquoi elle est refusée (null). */
    private suspend fun ouvrir(r: Rtc): PlanIce? {
        val toujours = relaisSeulement || relayOnly()
        val serveurs = relais(if (toujours) RelaisAppel.ATTENTE_RELAIS_SEUL_MS else RelaisAppel.ATTENTE_MS)
        encoreLa(r)
        val plan = when (val p = PlanLien.pour(serveurs, toujours, canal.contact(r.uid), r.uid in directAcceptes)) {
            is PlanLien.Ouvert -> p.plan
            PlanLien.SansRelais -> { impossible(r, LogiqueAppelGroupe.Erreur.RELAIS_ABSENT); return null }
            PlanLien.AccordRequis -> { impossible(r, LogiqueAppelGroupe.Erreur.ACCORD_REQUIS); return null }
        }
        val config = PeerConnection.RTCConfiguration(CallConfig.iceServers(plan)).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_ONCE
            keyType = PeerConnection.KeyType.ECDSA
            if (plan.relaisSeulement) iceTransportsType = PeerConnection.IceTransportsType.RELAY
        }
        val pc = checkNotNull(fabrique).createPeerConnection(config, observateur(r)) ?: throw IllegalStateException("connexion refusée par WebRTC")
        r.pc = pc
        val init = DataChannel.Init().apply { negotiated = true; id = 0; ordered = true }
        r.dc = pc.createDataChannel("luzelle", init)?.also { it.registerObserver(observateurCanal(r, it)) }
        return plan
    }

    private fun ajouterPistes(r: Rtc) {
        val pc = r.pc ?: return
        pisteAudio?.let { r.envoiAudio = pc.addTrack(it, listOf("luzelle")) }
        // Image toujours négociée : la caméra peut s'allumer en cours d'appel sans nouveau dépôt.
        synchronized(verrouImages) { pisteVideo }?.let { r.envoiVideo = pc.addTrack(it, listOf("luzelle")) }
    }

    private suspend fun offrir(r: Rtc) {
        val plan = ouvrir(r) ?: return
        ajouterPistes(r)
        val sdp = decrire(r, plan, offre = true) ?: return
        r.offre = sdp
        faire(logique.pret(r.uid, LienWire(r.lid, GroupeSignal.OFFRE, GroupeSignal.serrer(sdp)), maintenant()))
    }

    private suspend fun repondre(r: Rtc, z: String) {
        val offre = GroupeSignal.desserrer(z)?.takeIf { GroupeSignal.sdpSur(it) } ?: return impossible(r, LogiqueAppelGroupe.Erreur.REFUS_SECURITE)
        val plan = ouvrir(r) ?: return
        r.offre = offre
        poser(r, SessionDescription(SessionDescription.Type.OFFER, offre), locale = false)
        ajouterPistes(r)
        val sdp = decrire(r, plan, offre = false) ?: return
        verifier(r, sdp)
        faire(logique.pret(r.uid, LienWire(r.lid, GroupeSignal.REPONSE, GroupeSignal.serrer(sdp), CallSignal.dtlsFingerprint(offre)), maintenant()))
    }

    private suspend fun appliquer(r: Rtc, z: String, h: String) {
        val sdp = GroupeSignal.desserrer(z)?.takeIf { GroupeSignal.sdpSur(it) }
        // La réponse doit viser MON offre : même identifiant (déjà vérifié) et même empreinte.
        if (sdp == null || h != r.offre?.let { CallSignal.dtlsFingerprint(it) }) return impossible(r, LogiqueAppelGroupe.Erreur.REFUS_SECURITE)
        verifier(r, sdp)
        poser(r, SessionDescription(SessionDescription.Type.ANSWER, sdp), locale = false)
        publier()
    }

    private fun verifier(r: Rtc, reponse: String) {
        val o = r.offre?.let { CallSignal.dtlsFingerprint(it) } ?: return
        val a = CallSignal.dtlsFingerprint(reponse) ?: return
        r.emojis = CallSignal.verificationEmojis(r.lid, o, a)
    }

    /** Crée et pose la description locale, attend les adresses, puis contrôle ce qui va partir. */
    private suspend fun decrire(r: Rtc, plan: PlanIce, offre: Boolean): String? {
        val desc = borner(r) {
            suspendCancellableCoroutine<SessionDescription> { cont ->
                val obs = object : SdpObserver {
                    override fun onCreateSuccess(sdp: SessionDescription?) {
                        if (cont.isActive) { if (sdp != null) cont.resume(sdp) else cont.resumeWithException(IllegalStateException("SDP vide")) }
                    }
                    override fun onCreateFailure(error: String?) { if (cont.isActive) cont.resumeWithException(IllegalStateException(error ?: "création SDP")) }
                    override fun onSetSuccess() {}
                    override fun onSetFailure(error: String?) {}
                }
                val pc = checkNotNull(r.pc)
                if (offre) pc.createOffer(obs, MediaConstraints()) else pc.createAnswer(obs, MediaConstraints())
            }
        }
        poser(r, desc, locale = true)
        // Même attente que l'appel à deux : on part dès qu'une adresse joignable d'Internet est connue.
        val utile = if (plan.avecRelais) "typ relay" else "typ srflx"
        val debut = maintenant()
        while (r.collecte.value != PeerConnection.IceGatheringState.COMPLETE) {
            val t = maintenant() - debut
            if (t > 7_000 || (t > 1_200 && r.pc?.localDescription?.description?.contains(utile) == true)) break
            delay(100)
            encoreLa(r)
        }
        val sdp = r.pc?.localDescription?.description ?: throw IllegalStateException("description locale absente")
        if (!GroupeSignal.sdpSur(sdp)) { impossible(r, LogiqueAppelGroupe.Erreur.REFUS_SECURITE); return null }
        if (plan.relaisSeulement && !RelaisAppel.relayeSeulement(sdp)) { impossible(r, LogiqueAppelGroupe.Erreur.RELAIS_ABSENT); return null }
        return sdp
    }

    private suspend fun poser(r: Rtc, sdp: SessionDescription, locale: Boolean) {
        borner(r) {
            suspendCancellableCoroutine { cont ->
                val obs = object : SdpObserver {
                    override fun onCreateSuccess(sdp: SessionDescription?) {}
                    override fun onCreateFailure(error: String?) {}
                    override fun onSetSuccess() { if (cont.isActive) cont.resume(Unit) }
                    override fun onSetFailure(error: String?) { if (cont.isActive) cont.resumeWithException(IllegalStateException(error ?: "SDP refusé")) }
                }
                val pc = checkNotNull(r.pc)
                if (locale) pc.setLocalDescription(obs, sdp) else pc.setRemoteDescription(obs, sdp)
            }
        }
    }

    /** À appeler après chaque attente : toucher une connexion détruite ferait fermer l'appli (mémoire native libérée). */
    private fun encoreLa(r: Rtc) {
        if (r.detruit || rtcs[r.lid] !== r) throw CancellationException("connexion fermée")
    }

    private suspend fun <T : Any> borner(r: Rtc, bloc: suspend () -> T): T {
        encoreLa(r)
        val v = withTimeoutOrNull(10_000) { bloc() } ?: throw IllegalStateException("WebRTC ne répond pas")
        encoreLa(r)
        return v
    }

    // ======================================================================== Rappels WebRTC

    private fun observateur(r: Rtc) = object : PeerConnection.Observer {
        override fun onSignalingChange(newState: PeerConnection.SignalingState?) {}
        override fun onIceConnectionChange(newState: PeerConnection.IceConnectionState?) {}
        override fun onIceConnectionReceivingChange(receiving: Boolean) {}
        override fun onIceGatheringChange(newState: PeerConnection.IceGatheringState?) { if (newState != null) r.collecte.value = newState }
        override fun onIceCandidate(candidate: IceCandidate?) {}
        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}
        override fun onAddStream(stream: MediaStream?) {}
        override fun onRemoveStream(stream: MediaStream?) {}
        override fun onDataChannel(dataChannel: DataChannel?) {}
        override fun onRenegotiationNeeded() {}

        /** État global : « connecté » veut dire ICE ET poignée de main DTLS réussis, donc certificat conforme à l'empreinte scellée. */
        override fun onConnectionChange(newState: PeerConnection.PeerConnectionState?) {
            if (newState != null) scope.launch { if (!r.detruit) surConnexion(r, newState) }
        }

        override fun onSelectedCandidatePairChanged(event: CandidatePairChangeEvent?) {
            val paire = event ?: return
            val relaye = listOf(paire.local, paire.remote).any { it?.sdp?.contains(" typ relay") == true }
            scope.launch { if (!r.detruit) { r.relaye = relaye; publier() } }
        }

        override fun onTrack(transceiver: RtpTransceiver?) {
            val recepteur = transceiver?.receiver ?: return
            val piste = runCatching { recepteur.track() }.getOrNull()
            scope.launch {
                if (r.detruit) return@launch
                if (piste is AudioTrack) r.recoitAudio = recepteur
                if (piste is VideoTrack) {
                    r.image = piste
                    synchronized(verrouImages) {
                        images.put(r.uid, piste)?.let { vieille -> sinks[r.uid]?.let { s -> runCatching { vieille.removeSink(s) } } }
                        sinks[r.uid]?.let { s -> runCatching { piste.addSink(s) } }
                    }
                }
            }
        }
    }

    private fun surConnexion(r: Rtc, e: PeerConnection.PeerConnectionState) {
        when (e) {
            PeerConnection.PeerConnectionState.CONNECTED -> {
                r.coupure?.cancel()
                r.ouvert = true
                faire(logique.connecte(r.uid, r.lid, maintenant()))
                regler(r)
            }
            PeerConnection.PeerConnectionState.DISCONNECTED -> {
                r.coupure?.cancel()
                r.coupure = scope.launch {
                    delay(COUPURE_MS)
                    if (!r.detruit) faire(logique.coupe(r.uid, r.lid, maintenant()))
                }
            }
            PeerConnection.PeerConnectionState.FAILED -> {
                r.coupure?.cancel()
                faire(logique.coupe(r.uid, r.lid, maintenant()))
            }
            else -> Unit
        }
    }

    private fun observateurCanal(r: Rtc, canalDonnees: DataChannel) = object : DataChannel.Observer {
        override fun onBufferedAmountChange(previousAmount: Long) {}
        override fun onStateChange() {
            if (runCatching { canalDonnees.state() == DataChannel.State.OPEN }.getOrDefault(false)) scope.launch {
                if (r.detruit) return@launch
                dire(r, if (cameraAllumee) "cam:1" else "cam:0")
                dire(r, if (microCoupe) "mic:0" else "mic:1")
            }
        }
        override fun onMessage(buffer: DataChannel.Buffer?) {
            val data = buffer?.data ?: return
            if (data.remaining() > 64) return
            val texte = ByteArray(data.remaining()).also { data.get(it) }.toString(Charsets.UTF_8)
            scope.launch {
                if (r.detruit) return@launch
                when (texte) {
                    "bye" -> faire(logique.adieu(r.uid, r.lid, maintenant()))
                    "cam:1" -> r.camera = true
                    "cam:0" -> r.camera = false
                    "mic:1" -> r.muet = false
                    "mic:0" -> r.muet = true
                }
                publier()
            }
        }
    }

    private fun dire(r: Rtc, texte: String): Boolean {
        val c = r.dc ?: return false
        return runCatching {
            c.state() == DataChannel.State.OPEN && c.send(DataChannel.Buffer(ByteBuffer.wrap(texte.toByteArray()), false))
        }.getOrDefault(false)
    }

    private fun diffuser(texte: String) = rtcs.values.forEach { dire(it, texte) }

    // ======================================================================== Fermeture

    private fun couper(r: Rtc, adieu: Boolean) {
        r.travail?.cancel()
        r.coupure?.cancel()
        if (adieu && dire(r, "bye")) {
            // Le temps que l'adieu parte sur le canal chiffré.
            mourants += r
            scope.launch { delay(ADIEU_MS); detruire(r) }
        } else detruire(r)
    }

    private fun detruire(r: Rtc) {
        if (r.detruit) return
        r.detruit = true
        mourants -= r
        synchronized(verrouImages) {
            if (r.image != null && images[r.uid] === r.image) {
                sinks[r.uid]?.let { s -> runCatching { r.image?.removeSink(s) } }
                images.remove(r.uid)
            }
        }
        r.dc?.let { c ->
            runCatching { c.unregisterObserver() }
            runCatching { c.close() }
            runCatching { c.dispose() }
        }
        runCatching { r.pc?.dispose() }
        r.dc = null
        r.pc = null
        r.recoitAudio = null
        r.envoiAudio = null
        r.envoiVideo = null
    }

    // ======================================================================== Micro, caméra, qualité

    private fun creerFabrique(): PeerConnectionFactory {
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(app).createInitializationOptions())
        val base = EglBase.create()
        egl = base
        val son = JavaAudioDeviceModule.builder(app)
            .setUseHardwareAcousticEchoCanceler(JavaAudioDeviceModule.isBuiltInAcousticEchoCancelerSupported())
            .setUseHardwareNoiseSuppressor(JavaAudioDeviceModule.isBuiltInNoiseSuppressorSupported())
            .setAudioAttributes(audio.playbackAttributes)
            .createAudioDeviceModule()
        val f = PeerConnectionFactory.builder()
            .setAudioDeviceModule(son)
            .setVideoEncoderFactory(EncodeurGroupe)
            .setVideoDecoderFactory(DecodeurGroupe)
            .createPeerConnectionFactory()
        son.release()
        return f
    }

    private fun ouvrirMedia(video: Boolean) {
        if (mediaOuvert) return
        mediaOuvert = true
        audio.onSortie = { parleur -> scope.launch { if (mediaOuvert && hautParleur != parleur) { hautParleur = parleur; publier() } } }
        audio.start(video)
        val camera = video && permis(Manifest.permission.CAMERA)
        CallService.start(app, camera)
        val f = fabrique ?: creerFabrique().also { fabrique = it }
        val a = f.createAudioSource(MediaConstraints()).also { sourceAudio = it }
        pisteAudio = f.createAudioTrack("luzelle-a", a).also { it.setEnabled(true) }
        val v = f.createVideoSource(false).also { it.setVideoProcessor(ImageUnique()); sourceVideo = it }
        val piste = f.createVideoTrack("luzelle-v", v).also { it.setEnabled(false) }
        synchronized(verrouImages) {
            pisteVideo = piste
            sinkLocal?.let { s -> runCatching { piste.addSink(s) } }
        }
        reglage = QualiteGroupe.pour(1)
        cameraAllumee = camera && allumerCamera()
        maParole.silence()
    }

    private fun fermerMedia() {
        if (!mediaOuvert) return
        mediaOuvert = false
        audio.stop()
        eteindreCamera()
        battement?.cancel()
        battement = null
        CallService.stop(app)
        rtcs.values.toList().forEach { couper(it, adieu = true) }
        rtcs.clear()
        val piste = synchronized(verrouImages) {
            sinkLocal?.let { s -> runCatching { pisteVideo?.removeSink(s) } }
            pisteVideo.also { pisteVideo = null }
        }
        val pa = pisteAudio; val sv = sourceVideo; val sa = sourceAudio
        pisteAudio = null; sourceVideo = null; sourceAudio = null
        // Les pistes sont partagées par toutes les connexions : elles partent après la dernière.
        liberation = scope.launch {
            if (mourants.isNotEmpty()) delay(ADIEU_MS + 50)
            mourants.toList().forEach { detruire(it) }
            runCatching { piste?.dispose() }
            runCatching { pa?.dispose() }
            runCatching { sv?.dispose() }
            runCatching { sa?.dispose() }
        }
    }

    private fun allumerCamera(): Boolean {
        if (capteur != null) return true
        val source = sourceVideo ?: return false
        val ctx = eglContext ?: return false
        return runCatching {
            val en = Camera2Enumerator(app)
            val noms = en.deviceNames
            val nom = noms.firstOrNull { en.isFrontFacing(it) } ?: noms.firstOrNull() ?: return false
            val cap = en.createCapturer(nom, null) ?: return false
            val aide = SurfaceTextureHelper.create("luzelle-camera", ctx)
            cap.initialize(aide, app, source.capturerObserver)
            cap.startCapture(CAPTURE_L, CAPTURE_H, CAPTURE_IPS)
            source.adaptOutputFormat(reglage.largeur, reglage.hauteur, reglage.ips)
            capteur = cap
            texture = aide
            cameraAvant = en.isFrontFacing(nom)
            pisteVideo?.setEnabled(true)
            true
        }.getOrDefault(false)
    }

    private fun eteindreCamera() {
        runCatching { pisteVideo?.setEnabled(false) }
        runCatching { capteur?.stopCapture() }
        runCatching { capteur?.dispose() }
        runCatching { texture?.dispose() }
        capteur = null
        texture = null
        cameraAllumee = false
    }

    /** Image et débit suivent le nombre de personnes reliées ou en cours de liaison. */
    private fun adapter() {
        val s = logique.session?.takeIf { it.engage } ?: return
        val nouveau = QualiteGroupe.pour(s.liens.values.count { it.vivant }.coerceAtLeast(1))
        if (nouveau == reglage) return
        reglage = nouveau
        runCatching { sourceVideo?.adaptOutputFormat(nouveau.largeur, nouveau.hauteur, nouveau.ips) }
        rtcs.values.filter { it.ouvert }.forEach { regler(it) }
    }

    private fun regler(r: Rtc) {
        fun plafonner(s: RtpSender?, kbps: Int, ips: Int?) {
            runCatching {
                val p = s?.parameters ?: return
                p.encodings.forEach { it.maxBitrateBps = kbps * 1000; if (ips != null) it.maxFramerate = ips }
                s.parameters = p
            }
        }
        plafonner(r.envoiVideo, reglage.videoKbps, reglage.ips)
        plafonner(r.envoiAudio, reglage.audioKbps, null)
    }

    // ======================================================================== Battement : délais et niveaux sonores

    private fun battre() {
        if (battement?.isActive == true || logique.session.let { it == null || it.phase == LogiqueAppelGroupe.Phase.TERMINE }) return
        battement = scope.launch {
            var tic = maintenant()
            while (true) {
                // Chaque mesure interroge toutes les connexions : on espace quand elles sont nombreuses.
                delay(if (rtcs.size <= 3) NIVEAU_MS else NIVEAU_LENT_MS)
                val phase = logique.session?.phase
                if (phase == null || phase == LogiqueAppelGroupe.Phase.TERMINE) break
                if (mediaOuvert) mesurer()
                if (maintenant() - tic >= TIC_MS) { tic = maintenant(); faire(logique.tic(tic)) } else publier()
            }
        }
    }

    /** ESSAI SEULEMENT. */
    fun diag(dire: (String) -> Unit) { scope.launch { for (r in rtcs.values) r.pc?.getStats { rap ->
        val v = rap.statsMap.values.filter { (it.type == "outbound-rtp" || it.type == "inbound-rtp") && it.members["kind"] == "video" }
        dire("  STAT ${moi()}-${r.uid} " + v.joinToString { st -> st.type.take(3) + " " + listOf("framesEncoded", "framesSent", "keyFramesEncoded", "packetsSent", "packetsReceived", "framesReceived", "framesDecoded", "keyFramesDecoded", "framesDropped", "pliCount", "frameWidth", "targetBitrate", "active", "qualityLimitationReason", "encoderImplementation", "decoderImplementation", "totalEncodeTime", "totalDecodeTime").mapNotNull { k -> st.members[k]?.let { k + "=" + it } } })
    } } }

    private fun mesurer() {
        var moiMesure = false
        for (r in rtcs.values) {
            val pc = r.pc?.takeIf { r.ouvert } ?: continue
            r.recoitAudio?.let { rec ->
                runCatching { pc.getStats(rec) { rapport -> lireNiveau(rapport, "inbound-rtp") { e, d -> if (!r.detruit) r.parole.mesurer(e, d, maintenant()) } } }
            }
            // Mon propre niveau : la même source partout, une seule connexion suffit.
            if (!moiMesure && !microCoupe) r.envoiAudio?.let { env ->
                moiMesure = true
                runCatching { pc.getStats(env) { rapport -> lireNiveau(rapport, "media-source") { e, d -> maParole.mesurer(e, d, maintenant()) } } }
            }
        }
        if (!moiMesure) maParole.silence()
    }

    private fun lireNiveau(rapport: RTCStatsReport, type: String, suite: (Double, Double) -> Unit) {
        val m = rapport.statsMap.values.firstOrNull { it.type == type && it.members["totalAudioEnergy"] is Number }?.members ?: return
        val e = (m["totalAudioEnergy"] as Number).toDouble()
        val d = (m["totalSamplesDuration"] as? Number)?.toDouble() ?: return
        scope.launch { suite(e, d) }
    }

    // ======================================================================== État pour l'écran

    private fun publier() {
        _enCours.value = logique.enCours(maintenant()).map { EnCours(it.cid, it.gid, it.participants, it.video, it.complet) }
        _manques.value = logique.manques.map { Manque(it.cid, canal.nomCercle(it.cid), it.par, canal.nom(it.cid, it.par), it.at, it.video) }
        preparation?.let { p ->
            _etat.value = Etat(
                p.phase, p.cid, canal.nomCercle(p.cid), logique.session?.gid.orEmpty(), video = p.video, microCoupe = microCoupe,
                cameraAllumee = cameraAllumee, cameraAvant = cameraAvant, hautParleur = hautParleur, relaisSeulement = relaisSeulement,
            )
            return
        }
        val s = logique.session ?: return
        val avant = dejaAffichee
        dejaAffichee = s.phase
        if (avant != s.phase) {
            if (s.phase == LogiqueAppelGroupe.Phase.SONNE) { messageFin = null; retour?.cancel(); hautParleur = s.video; audio.startRinging() }
            if (avant == LogiqueAppelGroupe.Phase.SONNE) audio.stopRinging()
            if (s.phase == LogiqueAppelGroupe.Phase.LANCEMENT) audio.startRingback()
            if (avant == LogiqueAppelGroupe.Phase.LANCEMENT) audio.stopRingback()
            if (s.phase == LogiqueAppelGroupe.Phase.TERMINE) {
                fermerMedia()
                messageFin = messageDeFin(s.fin)
                programmerRetour()
            }
        }
        val participants = s.liens.values.map { participant(s.cid, it) } + invites(s)
        _etat.value = Etat(
            phase = when (s.phase) {
                LogiqueAppelGroupe.Phase.REPOS -> Phase.REPOS
                LogiqueAppelGroupe.Phase.SONNE -> Phase.SONNE
                LogiqueAppelGroupe.Phase.LANCEMENT -> Phase.LANCEMENT
                LogiqueAppelGroupe.Phase.CONNEXION -> Phase.CONNEXION
                LogiqueAppelGroupe.Phase.ACTIF -> Phase.ACTIF
                LogiqueAppelGroupe.Phase.TERMINE -> Phase.TERMINE
            },
            cid = s.cid, nomCercle = canal.nomCercle(s.cid), appelId = s.gid, lancePar = logique.lancePar(s.gid), video = s.video,
            participants = participants.sortedBy { it.uid }, actifDepuis = s.actifDepuis,
            microCoupe = microCoupe, cameraAllumee = cameraAllumee, cameraAvant = cameraAvant, hautParleur = hautParleur,
            jeParle = maParole.parle && !microCoupe, monNiveau = if (microCoupe) 0f else maParole.niveau,
            relaisSeulement = relaisSeulement && s.engage, message = if (s.phase == LogiqueAppelGroupe.Phase.TERMINE) messageFin else null,
        )
    }

    private fun participant(cid: String, l: LogiqueAppelGroupe.Lien): Participant {
        val r = rtcs[l.lid]
        val relie = l.etape == Etape.CONNECTE
        return Participant(
            l.uid, canal.nom(cid, l.uid), canal.contact(l.uid),
            when (l.etape) {
                Etape.CONNECTE -> PhaseParticipant.CONNECTE
                Etape.ECHEC -> PhaseParticipant.ECHEC
                Etape.PERDU -> PhaseParticipant.RECONNEXION
                else -> if (l.dejaRelie) PhaseParticipant.RECONNEXION else PhaseParticipant.CONNEXION
            },
            parle = relie && r?.parole?.parle == true && !r.muet, niveau = if (relie && r?.muet == false) r.parole.niveau else 0f,
            cameraAllumee = relie && r?.camera == true, microCoupe = r?.muet == true,
            verification = r?.emojis.orEmpty(), relaye = r?.relaye, animal = canal.animal(cid, l.uid),
            erreur = l.erreur?.let {
                when (it) {
                    LogiqueAppelGroupe.Erreur.INJOIGNABLE -> AppelsGroupe.Erreur.INJOIGNABLE
                    LogiqueAppelGroupe.Erreur.RELAIS_ABSENT -> AppelsGroupe.Erreur.RELAIS_ABSENT
                    LogiqueAppelGroupe.Erreur.ACCORD_REQUIS -> AppelsGroupe.Erreur.ACCORD_REQUIS
                    LogiqueAppelGroupe.Erreur.REFUS_SECURITE -> AppelsGroupe.Erreur.REFUS_SECURITE
                }
            },
        )
    }

    /** Celui qui appelle voit aussi les membres chez qui ça sonne. */
    private fun invites(s: LogiqueAppelGroupe.Session): List<Participant> {
        if (!s.engage || !s.lanceur || maintenant() - s.debut >= CallSignal.RING_TIMEOUT_MS) return emptyList()
        return canal.autorises(s.cid).orEmpty().filter { it !in s.liens && !logique.estParti(s.gid, it) }
            .map { Participant(it, canal.nom(s.cid, it), canal.contact(it), PhaseParticipant.SONNE, animal = canal.animal(s.cid, it)) }
    }

    private fun messageDeFin(f: Fin?): String = when (f) {
        Fin.REFUSE -> Tr.s(R.string.appel_refuse)
        Fin.MANQUE -> Tr.s(R.string.appel_manque_2)
        Fin.PAS_DE_REPONSE -> Tr.s(R.string.pas_reponse)
        Fin.SEUL -> Tr.s(R.string.appel_groupe_seul)
        Fin.PERDU -> Tr.s(R.string.connexion_perdue)
        Fin.IMPOSSIBLE -> Tr.s(R.string.connexion_impossible)
        Fin.COMPLET -> Tr.s(R.string.appel_groupe_complet, GroupeSignal.MAX)
        Fin.EXCLU -> Tr.s(R.string.appel_groupe_exclu)
        Fin.RACCROCHE, null -> Tr.s(R.string.appel_termine_2)
    }

    private fun programmerRetour() {
        retour?.cancel()
        retour = scope.launch { delay(2_500); reposer() }
    }

    private fun reposer() {
        if (preparation != null) return
        logique.oublier()
        if (logique.session != null) return publier()
        dejaAffichee = LogiqueAppelGroupe.Phase.REPOS
        messageFin = null
        // Si l'appli est ouverte, l'écran principal continue d'écouter les Cercles.
        ecoute?.cancel()
        ecoute = null
        _etat.value = Etat()
        publier()
    }

    /**
     * Lit l'image de la caméra une seule fois, déjà réduite, pour tous les encodeurs : sinon chacun des encodeurs
     * logiciels la relirait depuis la puce graphique, jusqu'à 7 fois par image.
     */
    private class ImageUnique : VideoProcessor {
        @Volatile private var sortie: VideoSink? = null
        override fun setSink(sink: VideoSink?) { sortie = sink }
        override fun onCapturerStarted(success: Boolean) {}
        override fun onCapturerStopped() {}
        override fun onFrameCaptured(frame: VideoFrame?) {
            val s = sortie ?: return
            val f = frame ?: return
            val copie = f.buffer.toI420() ?: return
            val image = VideoFrame(copie, f.rotation, f.timestampNs)
            try { s.onFrame(image) } finally { image.release() }
        }
    }

    /**
     * VP8 logiciel seulement : jusqu'à 7 encodeurs et 7 décodeurs à la fois, plus que les puces n'en ouvrent, sur de
     * petites images ([QualiteGroupe]). Un seul codec raccourcit aussi le SDP.
     */
    private object EncodeurGroupe : VideoEncoderFactory {
        private val base = SoftwareVideoEncoderFactory()
        override fun createEncoder(info: VideoCodecInfo): VideoEncoder? = base.createEncoder(info)
        override fun getSupportedCodecs(): Array<VideoCodecInfo> = base.supportedCodecs.filter { it.name == "VP8" }.toTypedArray()
    }

    private object DecodeurGroupe : VideoDecoderFactory {
        private val base = SoftwareVideoDecoderFactory()
        override fun createDecoder(info: VideoCodecInfo): VideoDecoder? = base.createDecoder(info)
        override fun getSupportedCodecs(): Array<VideoCodecInfo> = base.supportedCodecs.filter { it.name == "VP8" }.toTypedArray()
    }

    private companion object {
        const val ENVOI_MS = 12_000L
        const val COUPURE_MS = 8_000L
        const val ADIEU_MS = 300L
        const val NIVEAU_MS = 300L
        const val NIVEAU_LENT_MS = 500L
        const val TIC_MS = 500L
        const val CAPTURE_L = 1280
        const val CAPTURE_H = 720
        const val CAPTURE_IPS = 30
    }
}
