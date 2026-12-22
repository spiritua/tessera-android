package com.spiritua.tessera.transport.firebase

import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException

/** Messages d'erreur en français, sans détail technique exploitable (pas d'énumération de comptes). */
object FirebaseErrors {
    fun french(e: Exception): String = when (e) {
        is FirebaseAuthWeakPasswordException -> "Mot de passe trop faible."
        is FirebaseAuthUserCollisionException -> "Impossible de créer ce compte. Essaie de te connecter."
        is FirebaseAuthInvalidCredentialsException,
        is FirebaseAuthInvalidUserException -> "E-mail ou mot de passe incorrect."
        is FirebaseTooManyRequestsException -> "Trop de tentatives. Réessaie dans quelques minutes."
        is FirebaseNetworkException -> "Pas de connexion réseau."
        else -> "Une erreur est survenue. Réessaie."
    }
}
