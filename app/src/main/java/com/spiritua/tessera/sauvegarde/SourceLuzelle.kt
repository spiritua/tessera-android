package com.spiritua.tessera.sauvegarde

import com.spiritua.tessera.circles.Circle
import com.spiritua.tessera.circles.CircleStore
import com.spiritua.tessera.crypto.CryptoEngine
import com.spiritua.tessera.data.Contact
import com.spiritua.tessera.data.VaultRepository
import com.spiritua.tessera.devices.DeviceManager
import com.spiritua.tessera.domain.sha256
import com.spiritua.tessera.messaging.ContactFailure
import com.spiritua.tessera.messaging.Messenger
import com.spiritua.tessera.sauvegarde.SauvegardeException.Raison
import com.spiritua.tessera.security.AccountStore
import com.spiritua.tessera.security.EncryptedFileStore
import com.spiritua.tessera.transport.Transport
import com.spiritua.tessera.ui.auth.SetupFailure
import java.security.MessageDigest
import java.util.Base64

/** Branchement de la sauvegarde sur les magasins de l'appli. */
class SourceLuzelle(
    private val vault: VaultRepository,
    private val account: AccountStore,
    private val cercles: () -> CircleStore,
    private val crypto: CryptoEngine,
    private val transport: Transport,
    private val devices: DeviceManager,
    private val messenger: () -> Messenger,
    private val mailboxKeys: EncryptedFileStore,
) : SauvegardeSource {

    /** Seul le téléphone principal, dont la clé est celle publiée, touche à la sauvegarde. */
    override suspend fun interdit(): Raison? {
        if (!transport.isRemote || vault.demo) return Raison.INDISPONIBLE
        if (!devices.isPrimary) return Raison.APPAREIL_LIE
        val publiee = transport.fetchIdentityKey(account.state.value.uid) ?: return Raison.RESEAU
        return if (MessageDigest.isEqual(publiee, crypto.publicBundle().identityKey)) null else Raison.REMPLACE
    }

    override fun lire(): ContenuSauvegarde {
        // Jamais une sauvegarde vide parce que les magasins n'ont pas encore été relus après le code.
        vault.ensureLoaded()
        val magasin = cercles().also { it.ensureLoaded() }
        val moi = account.state.value
        return ContenuSauvegarde(
            pseudo = moi.handle,
            animal = moi.animal,
            reglages = reglagesIci(),
            contacts = FusionSauvegarde.aSauver(vault.contacts.value),
            cercles = magasin.circles.value.filter { it.status == Circle.ACTIVE }.sortedBy { it.id }.map { c ->
                CercleSauve(
                    c.id, c.name, c.owner,
                    if (c.owner == moi.uid) moi.handle else c.roster[c.owner]?.handle ?: vault.contact(c.owner)?.handle.orEmpty(),
                    c.members.size,
                )
            },
        )
    }

    private fun reglagesIci() = account.state.value.let { ReglagesSauves(it.shorthandEnabled, it.readStatusVisible, it.peekReveal, it.relayOnly) }

    override suspend fun appliquer(c: ContenuSauvegarde): BilanRestauration {
        vault.ensureLoaded()
        val moi = account.state.value.uid
        val r = FusionSauvegarde.fusionner(vault.contacts.value, c.contacts.filter { it.uid != moi })
        for (n in r.nouveaux) crypto.trustPeerIdentity(n.uid, Base64.getDecoder().decode(n.ik))
        r.aEcrire.forEach { vault.upsertContact(it) }
        val reglages = c.reglages.sansAffaiblir(reglagesIci())
        account.update {
            it.copy(
                shorthandEnabled = reglages.abrege, peekReveal = reglages.cercle, relayOnly = reglages.relais,
                animal = it.animal.ifEmpty { c.animal },
            )
        }
        // « Lu » visible : réglage tenu par le serveur ; changé ici seulement s'il l'a été là-bas.
        val ak = mailboxKeys.get(Messenger.ACCESS_KEY)
        if (ak != null && account.state.value.readStatusVisible != reglages.lu) {
            if (transport.configureMailbox(sha256(ak), reglages.lu).isSuccess) {
                account.update { it.copy(readStatusVisible = reglages.lu) }
            }
        }
        return BilanRestauration(r.nouveaux.size, r.nouveaux.count { it.blocked }, r.clesDifferentes)
    }

    override suspend fun renouer(): BilanLiens {
        fun aRenouer() = vault.contacts.value.filter {
            it.restauration == Contact.A_RENOUER && it.status == Contact.SENT && !it.blocked && !it.keyChanged
        }
        var demandes = 0
        var changees = 0
        for (c in aRenouer()) {
            // Compteur du serveur, commun à tout le compte : compte aussi les messages, et survit à une relance de l'appli.
            if (transport.unitesUtilisees()?.resteAssez(COUT_DEMANDE) != true) break
            val r = messenger().renouer(c.uid)
            when (r.getOrNull()) {
                true -> demandes++
                false -> changees++
                null -> {
                    val genre = ContactFailure.of(r.exceptionOrNull()!!).kind
                    if (genre == SetupFailure.Kind.QUOTA || genre == SetupFailure.Kind.NETWORK || genre == SetupFailure.Kind.TIMEOUT) break
                }
            }
        }
        return BilanLiens(demandes, changees, aRenouer().size)
    }

    private companion object {
        /** Au plus : deux prékeys consommées et la demande. */
        const val COUT_DEMANDE = 3
    }
}
