plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Firebase : le plugin google-services n'est appliqué QUE si app/google-services.json existe
// (écrit par GitHub Actions depuis le secret GOOGLE_SERVICES_JSON). Sans lui, l'appli compile
// en « mode démo hors ligne » (LocalDemoTransport) : aucun serveur n'est contacté.
val hasFirebaseConfig = file("google-services.json").exists()
if (hasFirebaseConfig) {
    apply(plugin = "com.google.gms.google-services")
}

// Signature release : fournie par l'environnement (GitHub Actions, voir .github/workflows/build.yml).
// Sans TS_KEYSTORE_FILE (compilation locale), la release est signée avec la clé debug pour rester installable.
/** Valeur d'environnement sûre pour un champ BuildConfig (guillemets et antislash retirés). */
fun turnEnv(name: String): String = (System.getenv(name) ?: "").filterNot { it == '"' || it == '\\' || it == '\n' }

val tsKeystore: String? = System.getenv("TS_KEYSTORE_FILE")?.takeIf { it.isNotBlank() && file(it).exists() }

android {
    namespace = "com.spiritua.tessera"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "com.spiritua.tessera"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
        buildConfigField("boolean", "FIREBASE_CONFIGURED", hasFirebaseConfig.toString())
        // Appels : serveur TURN FACULTATIF (relais quand le pair-à-pair échoue : 4G à NAT symétrique,
        // réseaux d'entreprise). Fourni par l'environnement (secrets GitHub TS_TURN_*), vide par défaut.
        // URLs séparées par des virgules, ex. "turns:turn.exemple.fr:443?transport=tcp".
        buildConfigField("String", "TURN_URLS", "\"${turnEnv("TS_TURN_URLS")}\"")
        buildConfigField("String", "TURN_USERNAME", "\"${turnEnv("TS_TURN_USERNAME")}\"")
        buildConfigField("String", "TURN_PASSWORD", "\"${turnEnv("TS_TURN_PASSWORD")}\"")
    }

    // Langues embarquées (FR par défaut, EN)
    androidResources {
        localeFilters += listOf("fr", "en")
        generateLocaleConfig = true
    }

    signingConfigs {
        if (tsKeystore != null) {
            create("release") {
                storeFile = file(tsKeystore)
                storePassword = System.getenv("TS_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("TS_KEY_ALIAS")
                keyPassword = System.getenv("TS_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        // Clé de TEST de la CI : l'APK debug est signé avec la même clé que la release, pour n'avoir
        // qu'une empreinte SHA-1/SHA-256 à déclarer (connexion Google). Jamais avec une vraie clé.
        if (tsKeystore != null && System.getenv("TS_DEBUG_USES_TEST_KEY") == "true") {
            debug {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            // Téléphones uniquement (ARM) : retire les bibliothèques natives x86/x86_64 (libsignal) des émulateurs.
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // AUD-13 : jamais de release signée avec la clé debug (connue de tous). Sans keystore, la
            // compilation release échoue (voir la vérification plus bas) ; la CI fournit toujours une clé.
            if (tsKeystore != null) signingConfig = signingConfigs.getByName("release")
        }
    }
    // Java 21 (comme Signal-Android) : libsignal est compilé en Java 21 et exige le « desugaring »
    // des bibliothèques Java (coreLibraryDesugaringEnabled dans son AAR).
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
        isCoreLibraryDesugaringEnabled = true
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    // La vérification lint « vitale » ne doit pas bloquer l'APK release (les avertissements restent visibles
    // en lançant ./gradlew lint).
    // Tests de capture (Robolectric + Roborazzi, src/test/.../ui/capture) : ressources Android (polices, chaînes)
    // visibles des tests JVM ; les captures sont écrites dans app/build/nuit-captures (artefact CI).
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.systemProperty("roborazzi.test.record", "true")
                it.maxHeapSize = "2g"
            }
        }
    }
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
    packaging {
        // libsignal livre une bibliothèque de test énorme, inutile dans l'appli ; natives compressées dans l'APK
        jniLibs {
            excludes += "**/libsignal_jni_testing.so"
            useLegacyPackaging = true
        }
        resources {
            excludes += listOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                // Bibliothèques natives « bureau » de libsignal-client (inutiles sur Android)
                "/libsignal_jni*.so",
                "/libsignal_jni*.dylib",
                "/signal_jni*.dll",
            )
        }
    }
}

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.work.runtime) // vérification de la boîte toutes les 15 min, appli fermée
    // CameraX : scan des QR de contact (ZXing) et photo prise en mémoire (aucun fichier écrit)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.androidx.camera.video)   // vidéo scellée filmée dans l'appli
    // Vidéo scellée : transcodage (≤ 720p, ≤ 60 s) et lecture déchiffrée en mémoire
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.transformer)
    implementation(libs.media3.effect)
    implementation(libs.media3.common)
    implementation(libs.media3.datasource)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.text.google.fonts)
    implementation(libs.compose.foundation)
    implementation(libs.compose.animation)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.play.services)

    // Protocole Signal (PQXDH + Double Ratchet). Licence AGPL-3.0.
    implementation(libs.libsignal.android)

    // Firebase (forfait gratuit Spark) : Auth, Firestore (boîte + blobs chiffrés), FCM, App Check.
    // Pas de Cloud Storage : indisponible en Spark depuis février 2026 (voir firebase/storage.rules).
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    implementation(libs.firebase.messaging)
    implementation(libs.firebase.functions) // appel de revoquerSessions (functions/)
    implementation(libs.firebase.appcheck.playintegrity)
    debugImplementation(libs.firebase.appcheck.debug)

    // Connexion Google : Credential Manager (+ Play Services pour Android 13 et moins) → jeton d'identité Google.
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services.auth)
    implementation(libs.googleid)

    implementation(libs.zxing.core)

    // Appels audio/vidéo : WebRTC (DTLS-SRTP), pair-à-pair ; signalisation par messages scellés Signal.
    implementation(libs.webrtc.android)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.robolectric)
    implementation(libs.litert)
    testImplementation(libs.roborazzi)
    debugImplementation(libs.compose.ui.test.manifest)
}

// AUD-13 : refuser toute tâche release (APK ou bundle) sans keystore de signature (TS_KEYSTORE_FILE).
gradle.taskGraph.whenReady {
    val release = allTasks.any { t -> t.project == project && Regex("^(assemble|bundle|package)Release$").matches(t.name) }
    if (release && tsKeystore == null) {
        throw GradleException("Release sans keystore (TS_KEYSTORE_FILE) : signature avec la clé debug refusée (audit AUD-13).")
    }
}

// DIAGNOSTIC TEMPORAIRE : traces complètes dans le journal.
tasks.withType<Test>().configureEach { testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL } }
