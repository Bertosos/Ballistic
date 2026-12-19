plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.ballistic.probe"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.ballistic.probe"
        minSdk = 29
        targetSdk = 35
        versionCode = 3
        versionName = "0.2.1"
    }

    // Fester Debug-Schlüssel (Passwort "android", kein Geheimnis): jeder CI-Build
    // ist gleich signiert, Updates lassen sich ohne Deinstallation einspielen.
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

// Bewusst keine Bibliotheken: reines Android-SDK (Camera2, MediaCodec),
// damit der Test nichts misst, was eine Bibliothek verändert.
