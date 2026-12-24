// Démonstration du « Guetteur » : appli séparée, SANS accès à Internet (voir AndroidManifest.xml).
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}
val ks: String? = System.getenv("TS_KEYSTORE_FILE")?.takeIf { it.isNotBlank() && file(it).exists() }
android {
    namespace = "com.spiritua.guetteur"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "com.spiritua.guetteur.demo"
        minSdk = 28 // exigé par MediaPipe tasks-vision 1.5.0
        targetSdk = 37
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "demo"
    }
    signingConfigs {
        if (ks != null) create("test") {
            storeFile = file(ks); storePassword = "tessera-test"; keyAlias = "tstest"; keyPassword = "tessera-test"
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
            signingConfig = signingConfigs.findByName("test") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    buildFeatures { compose = true }
    androidResources { noCompress += "tflite" }
}
dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation("com.google.mediapipe:tasks-vision:1.5.0")
    testImplementation(libs.junit)
}
