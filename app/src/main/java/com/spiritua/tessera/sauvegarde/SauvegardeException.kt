package com.spiritua.tessera.sauvegarde

import androidx.annotation.StringRes
import com.spiritua.tessera.R
import com.spiritua.tessera.i18n.Tr

/** Échec d'une opération de sauvegarde : [raison] pour l'écran, message affichable tel quel. */
class SauvegardeException(val raison: Raison, cause: Throwable? = null) : IllegalStateException(cause) {
    override val message: String get() = Tr.s(raison.texte)

    enum class Raison(@StringRes val texte: Int) {
        CLE_LONGUEUR(R.string.sauv_err_cle_longueur),
        CLE_CARACTERE(R.string.sauv_err_cle_caractere),
        CLE_SOMME(R.string.sauv_err_cle_somme),
        /** La clé retapée n'est pas celle affichée. */
        CONFIRMATION(R.string.sauv_err_confirmation),
        /** Clé bien recopiée, mais ce n'est pas celle de cette sauvegarde. */
        CLE_FAUSSE(R.string.sauv_err_cle_fausse),
        ALTEREE(R.string.sauv_err_alteree),
        AUTRE_COMPTE(R.string.sauv_err_autre_compte),
        /** Version inférieure à la dernière connue de ce téléphone. */
        ANCIENNE(R.string.sauv_err_ancienne),
        /** Écrite par une version plus récente de l'appli. */
        FORMAT(R.string.sauv_err_format),
        TROP_GROSSE(R.string.sauv_err_trop_grosse),
        ABSENTE(R.string.sauv_err_absente),
        /** Une sauvegarde existe déjà : la remplacer demande un accord explicite. */
        DEJA_PRESENTE(R.string.sauv_err_deja_presente),
        /** Un autre téléphone a écrit une version que celui-ci ne connaît pas. */
        CONFLIT(R.string.sauv_err_conflit),
        INACTIVE(R.string.sauv_err_inactive),
        INDISPONIBLE(R.string.indisponible_mode_demo_hors_ligne),
        APPAREIL_LIE(R.string.sauv_err_appareil_lie),
        /** Le compte a été repris par un autre téléphone. */
        REMPLACE(R.string.sauv_err_remplace),
        RESEAU(R.string.diag_err_reseau),
        QUOTA(R.string.diag_err_quota),
        REFUS(R.string.sauv_err_refus),
        INCONNUE(R.string.erreur_est_survenue_reessaie),
    }
}
