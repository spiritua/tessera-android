// Fichier racine : déclare les plugins sans les appliquer (même schéma que WorldGreen).
// AGP 9 compile le Kotlin lui-même (« built-in Kotlin ») : pas de plugin org.jetbrains.kotlin.android.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    // Appliqué dans app/ UNIQUEMENT si app/google-services.json existe (sinon : mode démo hors ligne).
    alias(libs.plugins.google.services) apply false
}
