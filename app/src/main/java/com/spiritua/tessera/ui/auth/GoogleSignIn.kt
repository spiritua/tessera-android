package com.spiritua.tessera.ui.auth

import com.spiritua.tessera.R
import com.spiritua.tessera.i18n.Tr
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException

/**
 * Connexion Google par Credential Manager (bouton « Continuer avec Google ») :
 * jeton d'identité Google → Firebase Auth (GoogleAuthProvider, voir FirebaseTransport.signInWithGoogle).
 *
 * L'identifiant client « Web » vient de google-services.json (ressource générée default_web_client_id).
 * Tant qu'aucun client OAuth n'existe dans le projet Firebase, la ressource est absente : le bouton
 * affiche « bientôt disponible » au lieu de planter.
 */
object GoogleSignIn {

    sealed interface Outcome {
        data class Token(val idToken: String, val email: String) : Outcome
        data object Cancelled : Outcome
        data class Failure(val message: String) : Outcome
    }

    /** Identifiant client Web OAuth, ou null s'il n'est pas (encore) configuré. */
    fun webClientId(context: Context): String? {
        // Nom écrit en clair : le réducteur de ressources le garde (voir aussi res/raw/tessera_keep.xml).
        @Suppress("DiscouragedApi")
        val id = context.resources.getIdentifier("default_web_client_id", "string", context.packageName)
        if (id == 0) return null
        return runCatching { context.getString(id) }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    /** Credential Manager exige une Activity (feuille de choix du compte). */
    fun findActivity(context: Context): Activity? {
        var c: Context? = context
        while (c is ContextWrapper) {
            if (c is Activity) return c
            c = c.baseContext
        }
        return null
    }

    suspend fun requestIdToken(activity: Activity, webClientId: String): Outcome {
        val option = GetSignInWithGoogleOption.Builder(webClientId).build()
        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
        SetupJournal.log("google : choix du compte")
        return try {
            val credential = CredentialManager.create(activity).getCredential(activity, request).credential
            if (credential is CustomCredential && credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val google = GoogleIdTokenCredential.createFrom(credential.data)
                SetupJournal.log("google : jeton reçu")
                Outcome.Token(google.idToken, google.id)
            } else {
                Outcome.Failure(Tr.s(R.string.reponse_inattendue_google_reessaie))
            }
        } catch (e: GetCredentialCancellationException) {
            SetupJournal.log("google : annulé")
            Outcome.Cancelled
        } catch (e: NoCredentialException) {
            Outcome.Failure(Tr.s(R.string.aucun_compte_google_sur_ce))
        } catch (e: GoogleIdTokenParsingException) {
            Outcome.Failure(Tr.s(R.string.reponse_google_illisible_reessaie))
        } catch (e: GetCredentialException) {
            SetupJournal.log("google : échec", e.javaClass.simpleName)
            Outcome.Failure(Tr.s(R.string.connexion_google_impossible_pour_moment))
        }
    }
}
