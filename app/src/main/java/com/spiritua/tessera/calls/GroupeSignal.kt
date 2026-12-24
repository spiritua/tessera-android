package com.spiritua.tessera.calls

import kotlinx.serialization.Serializable
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.Deflater
import java.util.zip.Inflater
import kotlin.math.sqrt

/*
 * Appels de groupe : format des signaux, compression du SDP, réglages selon le nombre, détection de la parole.
 * Code pur (tests JVM : GroupeSignalTest). Protocole complet : docs/CERCLES.md § 1 ter.
 */

/**
 * Signal d'appel de groupe, transporté dans l'exemplaire scellé de chaque membre (Ext.appel, type « c_appel »).
 * [l] est propre au destinataire ; tout le reste est identique pour tous.
 */
@Serializable
data class GroupeWire(
    /** Identifiant de l'appel (aléatoire). */
    val g: String,
    /** [GroupeSignal.SONNER], [GroupeSignal.PRESENT] ou [GroupeSignal.PARTI]. */
    val op: String,
    val v: Boolean = false,
    /** Participants que l'expéditeur connaît, lui compris. */
    val p: List<String> = emptyList(),
    /** Appel que l'expéditeur quitte en rejoignant celui-ci (deux appels lancés en même temps). */
    val q: String? = null,
    val l: LienWire? = null,
)

/** Offre ou réponse WebRTC destinée à une seule personne. */
@Serializable
data class LienWire(
    /** Identifiant de la connexion : une réponse ne vaut que pour l'offre qui porte le même. */
    val i: String,
    /** [GroupeSignal.OFFRE] ou [GroupeSignal.REPONSE]. */
    val t: String,
    /** SDP complet (candidats et empreinte DTLS), compressé. */
    val z: String,
    /** Réponse : empreinte DTLS de l'offre à laquelle elle répond. */
    val h: String? = null,
)

object GroupeSignal {
    const val SONNER = "ring"
    const val PRESENT = "in"
    const val PARTI = "out"
    const val OFFRE = "o"
    const val REPONSE = "a"

    /** Personnes par appel, moi compris. Calcul : docs/CERCLES.md § 1 ter et [QualiteGroupe]. */
    const val MAX = 8

    private const val MAX_Z = 32_000
    private const val MAX_LISTE = 13
    private val EMPREINTE = Regex("^[0-9a-f]{64}$")

    fun valide(s: GroupeWire): Boolean {
        if (!CallSignal.validCallId(s.g) || s.op !in setOf(SONNER, PRESENT, PARTI)) return false
        if (s.q != null && (!CallSignal.validCallId(s.q) || s.q == s.g)) return false
        if (s.p.size > MAX_LISTE || s.p.any { it.isBlank() || it.length > 128 }) return false
        val l = s.l ?: return true
        if (s.op != PRESENT || !CallSignal.validCallId(l.i) || l.z.length > MAX_Z) return false
        return when (l.t) {
            OFFRE -> l.h == null
            REPONSE -> l.h != null && EMPREINTE.matches(l.h)
            else -> false
        }
    }

    fun serrer(sdp: String): String {
        val d = Deflater(Deflater.BEST_COMPRESSION, true)
        try {
            d.setInput(sdp.toByteArray())
            d.finish()
            val out = ByteArrayOutputStream()
            val buf = ByteArray(4096)
            while (!d.finished()) out.write(buf, 0, d.deflate(buf))
            return Base64.getEncoder().encodeToString(out.toByteArray())
        } finally {
            d.end()
        }
    }

    /** SDP d'origine ; null si les données sont abîmées ou dépassent [CallSignal.MAX_SDP_CHARS] une fois ouvertes. */
    fun desserrer(z: String): String? {
        if (z.length > MAX_Z) return null
        val octets = runCatching { Base64.getDecoder().decode(z) }.getOrNull() ?: return null
        val i = Inflater(true)
        try {
            // Octet de fin demandé par zlib pour le format brut.
            i.setInput(octets + 0)
            val out = ByteArrayOutputStream()
            val buf = ByteArray(4096)
            while (!i.finished()) {
                val n = i.inflate(buf)
                if (n == 0 && !i.finished()) return null
                out.write(buf, 0, n)
                if (out.size() > CallSignal.MAX_SDP_CHARS) return null
            }
            return out.toString("UTF-8")
        } catch (_: java.util.zip.DataFormatException) {
            return null
        } finally {
            i.end()
        }
    }

    /** SDP reçu acceptable : chiffrement DTLS-SRTP exigé, une seule empreinte. */
    fun sdpSur(sdp: String): Boolean = CallSignal.requiresDtlsSrtp(sdp) && CallSignal.dtlsFingerprint(sdp) != null
}

/** Serveurs d'une connexion entre deux participants, ou la raison de ne pas l'ouvrir. */
sealed interface PlanLien {
    class Ouvert(val plan: PlanIce) : PlanLien
    /** « Toujours relayer » sans relais disponible. */
    data object SansRelais : PlanLien
    /** Personne hors de mes contacts, sans relais : elle verrait mon adresse IP. Il faut mon accord. */
    data object AccordRequis : PlanLien

    companion object {
        /**
         * Un Cercle réunit des personnes qui ne sont pas forcément des contacts : avec elles, on passe par le relais
         * sans rien demander. Sans relais, la connexion directe attend [directAccepte]. « Toujours relayer » l'emporte sur tout.
         */
        fun pour(relais: List<ServeurIce>, toujours: Boolean, contact: Boolean, directAccepte: Boolean): PlanLien {
            if (toujours) return RelaisAppel.plan(relais, true)?.let { Ouvert(it) } ?: SansRelais
            if (contact || (relais.isEmpty() && directAccepte)) return Ouvert(RelaisAppel.plan(relais, false)!!)
            return RelaisAppel.plan(relais, true)?.let { Ouvert(it) } ?: AccordRequis
        }
    }
}

/**
 * Qualité selon le nombre d'AUTRES participants. En maillage, chaque téléphone envoie son image à chacun :
 * le total montant reste sous [BUDGET_MONTANT_KBPS] à partir de trois personnes.
 */
object QualiteGroupe {
    data class Reglage(val largeur: Int, val hauteur: Int, val ips: Int, val videoKbps: Int, val audioKbps: Int)

    /** Débit montant visé, tenu par la plupart des 4G et des box ADSL récentes. */
    const val BUDGET_MONTANT_KBPS = 1_400
    /** En-têtes IP, UDP et SRTP du son : 50 paquets par seconde de 58 octets environ. */
    const val ENTETES_AUDIO_KBPS = 24

    fun pour(autres: Int): Reglage = when {
        autres <= 1 -> Reglage(1280, 720, 30, 1_500, 32)
        autres == 2 -> Reglage(640, 360, 24, 600, 32)
        autres == 3 -> Reglage(640, 360, 20, 400, 32)
        autres == 4 -> Reglage(480, 270, 18, 280, 32)
        autres == 5 -> Reglage(320, 180, 15, 200, 24)
        else -> Reglage(320, 180, 12, 140, 24)
    }

    fun montantKbps(autres: Int): Int = pour(autres).let { autres * (it.videoKbps + it.audioKbps + ENTETES_AUDIO_KBPS) }
}

/** Niveau sonore d'une personne à partir des compteurs WebRTC, avec un léger maintien pour ne pas clignoter. */
class DetecteurParole {
    private var energie = -1.0
    private var duree = 0.0
    private var dernierSon = Long.MIN_VALUE / 2
    var niveau = 0f
        private set
    var parle = false
        private set

    /** [totalEnergie] et [totalDuree] : totalAudioEnergy et totalSamplesDuration, cumulés depuis le début. */
    fun mesurer(totalEnergie: Double, totalDuree: Double, now: Long) {
        val dE = totalEnergie - energie
        val dT = totalDuree - duree
        val premiere = energie < 0
        energie = totalEnergie
        duree = totalDuree
        niveau = if (premiere || dT <= 0.0 || dE <= 0.0) 0f else sqrt(dE / dT).toFloat().coerceIn(0f, 1f)
        if (niveau >= SEUIL_DEBUT || (parle && niveau >= SEUIL_FIN)) dernierSon = now
        parle = now - dernierSon < MAINTIEN_MS
    }

    fun silence() {
        niveau = 0f
        parle = false
        dernierSon = Long.MIN_VALUE / 2
    }

    companion object {
        const val SEUIL_DEBUT = 0.02f
        const val SEUIL_FIN = 0.01f
        const val MAINTIEN_MS = 700L
    }
}
