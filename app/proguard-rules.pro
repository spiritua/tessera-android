# Règles R8 de Luzelle (release : isMinifyEnabled + isShrinkResources).
# Firebase, kotlinx.serialization, Compose, AndroidX et Biometric fournissent leurs propres règles.

# Traces de plantage lisibles (le fichier mapping.txt permet de les décoder)
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod
-renamesourcefileattribute SourceFile

# ---- libsignal : le code natif (Rust/JNI) appelle des classes et méthodes Java par leur nom ----
-keep class org.signal.libsignal.** { *; }
-keep interface org.signal.libsignal.** { *; }
-dontwarn org.signal.libsignal.**
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}
# Implémentations des magasins de clés appelées depuis le natif via les interfaces libsignal
-keep class com.spiritua.tessera.crypto.signal.** { *; }

# ---- kotlinx.serialization : modèles de l'appli (routes de navigation, contenus scellés) ----
-keepclassmembers @kotlinx.serialization.Serializable class com.spiritua.tessera.** {
    *** Companion;
    *** INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembers class com.spiritua.tessera.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.spiritua.tessera.**$$serializer { *; }

# ---- Firebase / Play Services : avertissements de classes optionnelles ----
-dontwarn com.google.firebase.**
-dontwarn com.google.android.gms.**

# ---- ZXing (génération de QR) ----
-dontwarn com.google.zxing.**

# ---- Credential Manager (connexion Google) : implémentation Play Services chargée par réflexion ----
-if class androidx.credentials.CredentialManager
-keep class androidx.credentials.playservices.** {
  *;
}

# ---- libwebrtc (ch.threema:webrtc-android, AUD-09) : le code natif appelle des classes et méthodes
# Java par leur nom (@CalledByNative) ; l'AAR ne fournit pas forcément ses règles : on garde tout.
-keep class org.webrtc.** { *; }
-keep interface org.webrtc.** { *; }
-dontwarn org.webrtc.**
# libwebrtc récente passe par jni_zero : le natif charge org.jni_zero.JniZero dès l'ouverture de la bibliothèque.
# Sans cette règle, R8 la retire et l'appli se ferme au premier appel (24/12/2026).
-keep class org.jni_zero.** { *; }
-keep interface org.jni_zero.** { *; }
-dontwarn org.jni_zero.**

# ---- LiteRT (Guetteur) : le code natif appelle les classes Java par leur nom ----
-keep class org.tensorflow.lite.** { *; }
-dontwarn org.tensorflow.lite.**
