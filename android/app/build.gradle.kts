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
        versionCode = 4
        versionName = "0.3.0"
        ndk { abiFilters += "arm64-v8a" }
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
    packaging {
        jniLibs {
            // Die NPU lädt ihren Teil als echte Datei, deshalb beim Installieren entpacken.
            useLegacyPackaging = true
            // Nur die Fassung für den Snapdragon 8 Gen 2 (Hexagon V73) behalten, der Rest wären > 50 MB.
            excludes += listOf("V66", "V68", "V69", "V75", "V79").map { "**/libQnn*$it*.so" }
            excludes += "**/libQnnDsp.so"
        }
    }
}

dependencies {
    // Nur für den KI-Geschwindigkeitstest. Nicht einfach aktualisieren: Neuere Fassungen (geprüft: 1.29.0)
    // bringen Telemetrie an Microsoft und die Internet-Berechtigung mit, 1.22.0 nicht.
    implementation("com.microsoft.onnxruntime:onnxruntime-android-qnn:1.22.0")
}

// Die Kamera-Tests selbst nutzen bewusst nur das reine Android-SDK (Camera2, MediaCodec),
// damit sie nichts messen, was eine Bibliothek verändert.
