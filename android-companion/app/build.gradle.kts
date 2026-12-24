plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val signalingBaseUrl = (findProperty("spbSignalingBaseUrl") as? String ?: System.getenv("SPB_SIGNALING_BASE_URL") ?: "https://second-phone-bridge-oanz--preview.freemilk.app/api/v1")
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
        versionCode = 6
        versionName = "1.4.1"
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
    }

    buildTypes {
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
}
