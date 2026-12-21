plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.secondphonebridge.companion"
    compileSdk = 35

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
        versionCode = 4
        versionName = "1.3"
    }

    signingConfigs {
        // A local release key so the companion can be side-loaded like any other APK. The file is
        // generated once by scripts/make-release-keystore.sh and never committed.
        create("release") {
            val store = rootProject.file("keystore/second-phone-bridge.jks")
            if (store.exists()) {
                storeFile = store
                storePassword = System.getenv("SPB_KEYSTORE_PASSWORD") ?: "secondphonebridge"
                keyAlias = System.getenv("SPB_KEY_ALIAS") ?: "secondphonebridge"
                keyPassword = System.getenv("SPB_KEY_PASSWORD") ?: "secondphonebridge"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (rootProject.file("keystore/second-phone-bridge.jks").exists()) {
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
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    implementation("io.github.webrtc-sdk:android:125.6422.07")

    testImplementation("junit:junit:4.13.2")
}
