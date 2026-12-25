package com.spiritua.tessera.security

import com.spiritua.tessera.guetteur.Sensibilite
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Profil local du compte (pseudo, uid, préférences de confidentialité), chiffré au repos. */
data class AccountState(
    val signedIn: Boolean = false,
    val uid: String = "",
    val handle: String = "",
    val email: String = "",
    val demo: Boolean = true,
    val shorthandEnabled: Boolean = true,
    val readStatusVisible: Boolean = false,
    /** « Regarder avec le cercle » : désactivé au départ, la photo se construit pièce par pièce. */
    val peekReveal: Boolean = false,
    val biometricEnabled: Boolean = true,
    /** Mode simple : messages lisibles sans brouillage (affichage seulement). Entrée par empreinte ou code. */
    val simpleMode: Boolean = false,
    /** Guetteur : la caméra avant rebrouille si un téléphone ou un deuxième visage apparaît. Désactivé au départ. */
    val guetteur: Boolean = false,
    val guetteurSensibilite: Sensibilite = Sensibilite.HAUTE,
    /** Effacement local total après [PinLockout.WIPE_THRESHOLD] codes faux d'affilée (désactivé par défaut). */
    val wipeOnFails: Boolean = false,
    /** Appels : toujours passer par le relais (l'adresse IP n'est jamais révélée au correspondant, AUD-17). */
    val relayOnly: Boolean = false,
    /** Mon image de profil : code « animal-tenue » (ui/components/Portraits), vide = mon initiale. */
    val animal: String = "",
    /** « En train d'écrire », réciproque : éteint, je n'annonce rien et je ne vois rien. Désactivé au départ (Frappe.regler). */
    val frappe: Boolean = false,
    /** L'avertissement « votre appli de cartes verra cette position » a été lu. */
    val cartesAverti: Boolean = false,
)

class AccountStore(private val store: EncryptedFileStore) {
    private val _state = MutableStateFlow(read())
    val state: StateFlow<AccountState> = _state.asStateFlow()

    private fun read(): AccountState = runCatching {
        AccountState(
            signedIn = store.getString("signedIn") == "1",
            uid = store.getString("uid").orEmpty(),
            handle = store.getString("handle").orEmpty(),
            email = store.getString("email").orEmpty(),
            demo = store.getString("demo") != "0",
            shorthandEnabled = store.getString("shorthand") != "0",
            readStatusVisible = store.getString("readStatus") == "1",
            peekReveal = store.getString("cercle") == "1",
            biometricEnabled = store.getString("biometric") != "0",
            guetteur = store.getString("guetteur") == "1",
            guetteurSensibilite = Sensibilite.de(store.getString("guetteurSens")),
            simpleMode = store.getString("simple") == "1",
            wipeOnFails = store.getString("wipeFails") == "1",
            relayOnly = store.getString("relayOnly") == "1",
            animal = store.getString("animal").orEmpty(),
            frappe = store.getString("frappe") == "1",
            cartesAverti = store.getString("cartes") == "1",
        )
    }.getOrDefault(AccountState())

    fun update(transform: (AccountState) -> AccountState) {
        val next = transform(_state.value)
        store.putString("signedIn", if (next.signedIn) "1" else "0")
        store.putString("uid", next.uid)
        store.putString("handle", next.handle)
        store.putString("email", next.email)
        store.putString("demo", if (next.demo) "1" else "0")
        store.putString("shorthand", if (next.shorthandEnabled) "1" else "0")
        store.putString("readStatus", if (next.readStatusVisible) "1" else "0")
        store.putString("cercle", if (next.peekReveal) "1" else "0")
        store.putString("biometric", if (next.biometricEnabled) "1" else "0")
        store.putString("guetteur", if (next.guetteur) "1" else "0")
        store.putString("guetteurSens", next.guetteurSensibilite.name)
        store.putString("simple", if (next.simpleMode) "1" else "0")
        store.putString("wipeFails", if (next.wipeOnFails) "1" else "0")
        store.putString("relayOnly", if (next.relayOnly) "1" else "0")
        store.putString("animal", next.animal)
        store.putString("frappe", if (next.frappe) "1" else "0")
        store.putString("cartes", if (next.cartesAverti) "1" else "0")
        _state.value = next
    }

    fun signOutAndWipe() {
        store.wipe()
        _state.value = AccountState()
    }
}
