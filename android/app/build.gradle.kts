plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.ballistic.probe"
    compileSdk = 35
    ndkVersion = "27.2.12479018"

    defaultConfig {
        applicationId = "app.ballistic.probe"
        minSdk = 29
        targetSdk = 35
        versionCode = 30
        versionName = "0.18.1"
        testInstrumentationRunner = "app.ballistic.probe.Geraetetest"
        ndk { abiFilters += "arm64-v8a" }
    }

    externalNativeBuild { ndkBuild { path = file("src/main/c/Android.mk") } }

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
        // Nicht als "debuggable" bauen: Android führt solche Apps deutlich langsamer aus.
        debug {
            isDebuggable = false
        }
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

// Gezeichneter Platz mit fliegendem Ball: gemeinsam für die Tests des Rechenkerns und den Gerätetest
android.sourceSets["androidTest"].java.srcDir("../kern/src/szene/kotlin")

dependencies {
    // Rechenkern ohne Android: Kalibrierung, Ballspur, 3D-Flug, In/Out
    implementation(project(":kern"))
    // Ballerkennung (KI). Nicht einfach aktualisieren: Neuere Fassungen (geprüft: 1.29.0)
    // bringen Telemetrie an Microsoft und die Internet-Berechtigung mit, 1.22.0 nicht.
    implementation("com.microsoft.onnxruntime:onnxruntime-android-qnn:1.22.0")
}

// Die Kamera-Tests selbst nutzen bewusst nur das reine Android-SDK (Camera2, MediaCodec),
// damit sie nichts messen, was eine Bibliothek verändert.
