package com.spiritua.tessera.transport.firebase

import com.spiritua.tessera.R
import com.spiritua.tessera.i18n.Tr
import com.google.firebase.FirebaseException
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.spiritua.tessera.security.InputRules

/** Messages d'erreur en français, sans détail technique exploitable (pas d'énumération de comptes). */
object FirebaseErrors {
    fun french(e: Exception): String = when (e) {
        is FirebaseAuthWeakPasswordException -> Tr.s(R.string.mot_passe_trop_faible)
        is FirebaseAuthUserCollisionException -> Tr.s(R.string.impossible_creer_ce_compte_essaie)
        is FirebaseAuthInvalidCredentialsException,
        is FirebaseAuthInvalidUserException -> Tr.s(R.string.e_mail_ou_mot_passe)
        is FirebaseTooManyRequestsException -> Tr.s(R.string.trop_tentatives_reessaie_dans_quelques)
        is FirebaseNetworkException -> Tr.s(R.string.pas_connexion_reseau)
        is kotlinx.coroutines.TimeoutCancellationException -> Tr.s(R.string.diag_err_delai)
        else -> Tr.s(R.string.erreur_est_survenue_reessaie)
    }

    /**
     * Message à afficher pour un échec quelconque : jamais le texte brut d'une exception Firebase ou
     * système (anglais, codes, détails exploitables). Les messages écrits par l'appli (Tr.s) passent.
     */
    fun safe(t: Throwable?, fallback: String): String = when (t) {
        null -> fallback
        is FirebaseNetworkException, is java.io.IOException -> Tr.s(R.string.pas_connexion_reseau)
        is FirebaseTooManyRequestsException -> Tr.s(R.string.trop_tentatives_reessaie_dans_quelques)
        is FirebaseException -> fallback
        else -> t.message?.takeUnless { InputRules.looksTechnical(it) } ?: fallback
    }
}
