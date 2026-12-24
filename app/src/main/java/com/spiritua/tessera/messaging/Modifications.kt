package com.spiritua.tessera.messaging

import com.spiritua.tessera.data.ModifEnAttente
import com.spiritua.tessera.data.VaultRepository
import com.spiritua.tessera.domain.ModificationRule
import com.spiritua.tessera.security.InputRules

/**
 * Modifications reçues (docs/SECURITE.md § 22). Le contenu est déjà authentifié : [lien] est l'expéditeur vérifié, ou,
 * si [deMoi], le destinataire d'un message envoyé depuis un autre de mes appareils.
 */
class Modifications(private val vault: VaultRepository) {

    /** Applique la modification [c] (heure serveur [at]), ou la garde si le message n'est pas encore arrivé. */
    fun recevoir(lien: String, deMoi: Boolean, c: SealedContent, at: Long, franking: String?) {
        val cible = c.re?.takeIf { CIBLE.matches(it) } ?: return
        val texte = c.text?.takeIf { it.isNotBlank() && it.length <= InputRules.MESSAGE_MAX } ?: return
        if (c.rev !in 1..ModificationRule.MAX) return
        val m = vault.messageByServerId(cible)
        if (m == null) {
            // Déjà traité mais absent : retiré ou effacé. Une modification ne le ressuscite pas.
            if (!vault.isProcessed(cible)) vault.garderModif(ModifEnAttente(cible, lien, deMoi, c.rev, texte, at, franking))
            return
        }
        if (m.linkId != lien || m.fromMe != deMoi) return
        if (!ModificationRule.recipientAccepts(m.sentAt, at, m.revision, c.rev)) return
        vault.remplacerTexte(m.id, c.rev, texte, franking)
    }

    /** Modification déjà arrivée pour le message [cible] en cours de réception : l'original n'est jamais enregistré. */
    fun enAttente(lien: String, deMoi: Boolean, cible: String, sentAt: Long, original: SealedContent): ModifEnAttente? {
        val e = vault.prendreModif(cible, lien, deMoi) ?: return null
        val ordinaire = original.kind == SealedContent.TEXT && TexteForme.de(original) == com.spiritua.tessera.data.Forme.TEXTE
        return e.takeIf { ordinaire && ModificationRule.recipientAccepts(sentAt, it.at, 0, it.rev) }
    }

    private companion object {
        val CIBLE = Regex("^[A-Za-z0-9_-]{8,64}$")
    }
}
