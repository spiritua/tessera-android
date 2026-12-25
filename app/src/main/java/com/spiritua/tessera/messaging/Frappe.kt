package com.spiritua.tessera.messaging

import com.spiritua.tessera.crypto.MediaCipher
import com.spiritua.tessera.data.Contact
import com.spiritua.tessera.data.VaultRepository
import com.spiritua.tessera.security.AccountStore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.transformLatest
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/** Dépôt et écoute des signaux (frappe/{f}) : ni réveil, ni notification, ni unité du quota des messages. */
interface SignauxFrappe {
    /** Le serveur accepte-t-il ces signaux ? Échec avec un message lisible sinon (règles pas encore publiées, hors ligne). */
    suspend fun disponible(): Result<Unit>
    suspend fun poser(emplacement: String, signal: ByteArray): Result<Unit>
    fun suivre(emplacement: String): Flow<ByteArray>
}

/** Clé d'un contact → emplacement secret et signal chiffré de taille fixe (code pur). */
object SignalFrappe {
    const val TAILLE = 64
    private const val CLAIR = TAILLE - MediaCipher.NONCE_BYTES - 16

    private fun derive(usage: String, cle: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest("luzelle/frappe/v1/$usage|".toByteArray() + cle)

    fun emplacement(cle: ByteArray): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(derive("emplacement", cle).copyOf(16))

    fun sceller(cle: ByteArray, at: Long): ByteArray {
        val clair = ByteBuffer.allocate(CLAIR).putLong(at).array()
        val s = MediaCipher.encrypt(clair, emplacement(cle).toByteArray(), derive("chiffrement", cle))
        return s.nonce + s.ciphertext
    }

    /** Heure de frappe annoncée par l'expéditeur, ou null si le signal n'a pas été fait avec cette clé. */
    fun ouvrir(cle: ByteArray, signal: ByteArray): Long? {
        if (signal.size != TAILLE) return null
        val n = MediaCipher.NONCE_BYTES
        return runCatching {
            ByteBuffer.wrap(
                MediaCipher.decrypt(signal.copyOfRange(n, TAILLE), derive("chiffrement", cle), signal.copyOf(n), emplacement(cle).toByteArray()),
            ).long
        }.getOrNull()
    }
}

/**
 * « En train d'écrire », conversations à deux (docs/SECURITE.md § 22). Réglage réciproque, éteint au départ.
 *
 * Chaque vrai message envoyé réglage allumé porte, scellée, une clé propre au contact : c'est l'autorisation de
 * m'envoyer des signaux. Un message sans clé la retire. Il n'y a donc ni message de service ni réveil : le signe
 * fonctionne dans un sens dès que l'autre a écrit une fois. Appareils liés : non pris en charge (téléphone principal seul).
 */
class Frappe(
    private val vault: VaultRepository,
    private val account: AccountStore,
    private val signaux: SignauxFrappe,
    private val lie: () -> Boolean = { false },
    private val horloge: () -> Long = System::currentTimeMillis,
) {
    private val b64 = Base64.getEncoder()
    private val dernierEnvoi = ConcurrentHashMap<String, Long>()
    private val dernierRecu = ConcurrentHashMap<String, Long>()
    @Volatile private var pauseJusqua = 0L

    val actif: Boolean get() = account.state.value.frappe && !lie()

    /** Allume le réglage après avoir vérifié que le serveur sait transmettre les signaux ; sinon il reste éteint. */
    suspend fun allumer(): Result<Unit> = signaux.disponible().onSuccess { regler(true) }

    /** Réglage des écrans (pour allumer : [allumer]). Éteint : les clés remises sont oubliées, l'appli cesse d'écouter aussitôt. */
    fun regler(allume: Boolean) {
        account.update { it.copy(frappe = allume) }
        if (!allume) vault.contacts.value.filter { it.frappeMoi != null }.forEach { c -> vault.updateContact(c.uid) { it.copy(frappeMoi = null) } }
    }

    private fun cle(s: String?): ByteArray? =
        s?.let { runCatching { Base64.getDecoder().decode(it) }.getOrNull() }?.takeIf { it.size == MediaCipher.KEY_BYTES }

    private fun joignable(uid: String): Contact? =
        vault.contact(uid)?.takeIf { it.status == Contact.ACTIVE && !it.blocked && !it.keyChanged }

    /** Joint ma clé à un vrai message sur le point de partir (jamais à la copie gardée ici). */
    internal fun joindre(uid: String, c: SealedContent): SealedContent {
        if (!actif || joignable(uid) == null) return c
        vault.updateContact(uid) { if (it.frappeMoi == null) it.copy(frappeMoi = b64.encodeToString(MediaCipher.newKey())) else it }
        return c.copy(fr = vault.contact(uid)?.frappeMoi)
    }

    /** Vrai message reçu du téléphone principal d'un contact : sa clé, ou son absence, fait foi. */
    internal fun recevoir(uid: String, c: SealedContent) {
        if (joignable(uid) == null) return
        val sienne = c.fr.takeIf { cle(it) != null }
        if (vault.contact(uid)?.frappeLui != sienne) vault.updateContact(uid) { it.copy(frappeLui = sienne) }
    }

    /**
     * À appeler à chaque changement du champ de saisie non vide : au plus un signal par [INTERVALLE_MS] et par contact.
     * Sans effet si l'un des deux n'a pas allumé le réglage. Échec (hors ligne, plafond) : silence pendant [PAUSE_MS].
     */
    suspend fun jeTape(uid: String) {
        if (!actif) return
        val k = cle(joignable(uid)?.frappeLui) ?: return
        val t = horloge()
        if (t < pauseJusqua) return
        val libre = synchronized(dernierEnvoi) {
            (t - (dernierEnvoi[uid] ?: 0L) >= INTERVALLE_MS).also { if (it) dernierEnvoi[uid] = t }
        }
        if (libre) signaux.poser(SignalFrappe.emplacement(k), SignalFrappe.sceller(k, t)).onFailure { pauseJusqua = t + PAUSE_MS }
    }

    /**
     * Vrai pendant que [uid] m'écrit. À collecter SEULEMENT pendant que la conversation est à l'écran, déverrouillée.
     * Redevient faux après [VISIBLE_MS] sans nouveau signal, ou dès que son message arrive.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun ecrit(uid: String): Flow<Boolean> {
        val maCle = combine(account.state, vault.contacts) { _, _ -> if (actif) joignable(uid)?.frappeMoi else null }.distinctUntilChanged()
        val sesMessages = vault.messages.map { l -> l.lastOrNull { !it.fromMe && it.linkId == uid }?.id }.distinctUntilChanged()
        return maCle.flatMapLatest { s ->
            val k = cle(s) ?: return@flatMapLatest flowOf(false)
            flow {
                emit(false)
                emitAll(
                    merge(
                        signaux.suivre(SignalFrappe.emplacement(k)).filter { recent(uid, k, it) }.map { true },
                        sesMessages.drop(1).map { false },
                    ).transformLatest { visible ->
                        emit(visible)
                        if (visible) { delay(VISIBLE_MS); emit(false) }
                    },
                )
            }
        }.distinctUntilChanged()
    }

    /** Signal authentique, plus récent que le précédent (rejeu) et de moins de [FRAIS_MS] (ancien signal retenu). */
    private fun recent(uid: String, k: ByteArray, signal: ByteArray): Boolean {
        val at = SignalFrappe.ouvrir(k, signal) ?: return false
        if (at <= (dernierRecu[uid] ?: 0L) || at !in horloge() - FRAIS_MS..horloge() + FRAIS_MS) return false
        dernierRecu[uid] = at
        return true
    }

    companion object {
        const val INTERVALLE_MS = 15_000L
        const val VISIBLE_MS = 18_000L
        const val FRAIS_MS = 30_000L
        const val PAUSE_MS = 10 * 60_000L
    }
}
