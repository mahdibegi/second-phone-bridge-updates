plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val signalingBaseUrl = (findProperty("spbSignalingBaseUrl") as? String ?: System.getenv("SPB_SIGNALING_BASE_URL") ?: "https://second-phone-bridge-oanz.freemilk.app/api/v1")
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")
val updateReleaseUrl = (findProperty("spbUpdateReleaseUrl") as? String ?: System.getenv("SPB_UPDATE_RELEASE_URL") ?: "https://api.github.com/repos/mahdibegi/second-phone-bridge-updates/releases/latest")
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")
val releaseKeystore = rootProject.file("keystore/second-phone-bridge.jks")
val releaseStorePassword = System.getenv("SPB_KEYSTORE_PASSWORD")
val releaseKeyAlias = System.getenv("SPB_KEY_ALIAS") ?: "secondphonebridge"
val releaseKeyPassword = System.getenv("SPB_KEY_PASSWORD") ?: releaseStorePassword
val hasReleaseSigning = releaseKeystore.exists() && !releaseStorePassword.isNullOrBlank() && !releaseKeyPassword.isNullOrBlank()

// A debug keystore committed in this private repository keeps the in-app updater working
// across CI runs: ephemeral runner debug keys change every build, and Android refuses an
// update signed with a different key. Safe to commit because the repository is private.
val stableDebugKeystore = rootProject.file("keystore/debug.keystore")
val hasStableDebugSigning = stableDebugKeystore.exists()

android {
    namespace = "com.secondphonebridge.companion"
    compileSdk = 35

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    defaultConfig {
        applicationId = "com.secondphonebridge.companion"
        // Android 10 is the floor: it is the first version whose audio APIs the bridge probes,
        // and it lets the app install on phones older than Android 13.
        minSdk = 29
        targetSdk = 35
        buildConfigField("String", "SIGNALING_BASE_URL", "\"$signalingBaseUrl\"")
        buildConfigField("String", "UPDATE_RELEASE_URL", "\"$updateReleaseUrl\"")
        versionCode = 21
        versionName = "1.8.0"
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseKeystore
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
        if (hasStableDebugSigning) {
            create("stableDebug") {
                storeFile = stableDebugKeystore
                storePassword = "secondphonebridge"
                keyAlias = "spbdebug"
                keyPassword = "secondphonebridge"
            }
        }
    }

    buildTypes {
        debug {
            if (hasStableDebugSigning) {
                signingConfig = signingConfigs.getByName("stableDebug")
            }
        }
        release {
            isMinifyEnabled = false
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation("com.google.zxing:core:3.5.3")
    implementation("io.github.webrtc-sdk:android:125.6422.07")

    testImplementation("junit:junit:4.13.2")
    // The socket audio-channel test speaks the real JSON wire protocol on the JVM, where the
    // android.jar org.json is a stub that throws; this real implementation replaces it.
    testImplementation("org.json:json:20240303")
}
