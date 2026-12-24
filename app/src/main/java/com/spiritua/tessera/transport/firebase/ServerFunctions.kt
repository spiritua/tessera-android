package com.spiritua.tessera.transport.firebase

import com.google.firebase.auth.AuthCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException
import com.spiritua.tessera.R
import com.spiritua.tessera.i18n.Tr
import kotlinx.coroutines.tasks.await

/**
 * Appels aux fonctions serveur (functions/src/index.js, région europe-west1).
 *
 * [revokeAllSessions] : « Couper toutes les sessions » (audit AUD-02). Tous les appareils d'un compte
 * partagent le même uid ; un appareil révoqué de la liste signée garde sinon sa session Firebase.
 *  1) réauthentification (la fonction exige une connexion de moins de 5 min) ;
 *  2) revoquerSessions : tous les jetons de rafraîchissement du compte sont révoqués ;
 *  3) reconnexion de CE téléphone avec la même preuve d'identité : il reste connecté, les autres
 *     perdent l'accès au plus tard 1 h après (durée de vie d'un jeton d'identité déjà émis).
 */
object ServerFunctions {
    private const val REGION = "europe-west1"

    sealed interface Outcome {
        data object Ok : Outcome
        /** Sessions coupées, mais ce téléphone n'a pas pu se reconnecter : l'utilisateur doit se reconnecter. */
        data object OkButSignedOut : Outcome
        data class Failed(val message: String) : Outcome
    }

    suspend fun revokeAllSessions(credential: AuthCredential): Outcome {
        val auth = FirebaseAuth.getInstance()
        val user = auth.currentUser ?: return Outcome.Failed(Tr.s(R.string.non_connecte))
        try {
            user.reauthenticate(credential).await()
            user.getIdToken(true).await()
        } catch (e: Exception) {
            return Outcome.Failed(FirebaseErrors.french(e))
        }
        try {
            FirebaseFunctions.getInstance(REGION).getHttpsCallable("revoquerSessions").call().await()
        } catch (e: Exception) {
            return Outcome.Failed(functionError(e))
        }
        return try {
            auth.signInWithCredential(credential).await()
            auth.currentUser?.getIdToken(true)?.await()
            Outcome.Ok
        } catch (e: Exception) {
            Outcome.OkButSignedOut
        }
    }

    /** Identifiants temporaires du relais des appels (fonction relaisAppel) ; lève si elle est absente, refusée ou injoignable. */
    suspend fun relaisAppel(): Any? =
        FirebaseFunctions.getInstance(REGION).getHttpsCallable("relaisAppel").call().await().data

    private fun functionError(e: Exception): String {
        val f = e as? FirebaseFunctionsException ?: (e.cause as? FirebaseFunctionsException)
        return when (f?.code) {
            FirebaseFunctionsException.Code.FAILED_PRECONDITION -> Tr.s(R.string.sessions_reconnexion_recente)
            FirebaseFunctionsException.Code.UNAUTHENTICATED,
            FirebaseFunctionsException.Code.PERMISSION_DENIED -> Tr.s(R.string.sessions_refus_serveur)
            FirebaseFunctionsException.Code.NOT_FOUND,
            FirebaseFunctionsException.Code.UNAVAILABLE,
            FirebaseFunctionsException.Code.INTERNAL,
            FirebaseFunctionsException.Code.DEADLINE_EXCEEDED,
            FirebaseFunctionsException.Code.UNIMPLEMENTED -> Tr.s(R.string.sessions_service_indisponible)
            else -> Tr.s(R.string.sessions_service_indisponible)
        }
    }
}
