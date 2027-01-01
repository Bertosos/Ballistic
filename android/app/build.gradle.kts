import java.net.URI
import java.security.MessageDigest
import java.util.zip.ZipFile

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
        versionCode = 67
        versionName = "0.45.0"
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
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                // Wie in der Zähl-App: Robolectric lädt sein Android von Googles Spiegel
                it.systemProperty("robolectric.dependency.repo.id", "google-maven-central")
                it.systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2")
                it.systemProperty("robolectric.graphicsMode", "NATIVE")
                it.systemProperty("fensterbilder", layout.buildDirectory.dir("outputs/fensterbilder").get().asFile.path)
            }
        }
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

// Gezeichneter Platz mit fliegendem Ball: gemeinsam für die Tests des Rechenkerns, den Gerätetest und die Fensterbilder
for (s in listOf("androidTest", "test")) android.sourceSets[s].java.srcDir("../kern/src/szene/kotlin")

dependencies {
    // Rechenkern ohne Android: Kalibrierung, Ballspur, 3D-Flug, In/Out
    implementation(project(":kern"))
    // Ballerkennung (KI). Nicht einfach aktualisieren: Neuere Fassungen (geprüft: 1.29.0)
    // bringen Telemetrie an Microsoft und die Internet-Berechtigung mit, 1.22.0 nicht.
    implementation("com.microsoft.onnxruntime:onnxruntime-android-qnn:1.22.0")
    // Rechnet das Gelenknetz auf dem Prozessor; geprüft: keine Rechte, keine Verbindung nach außen
    implementation("com.google.ai.edge.litert:litert:1.4.0")

    // Nur für die Bilder aller Fenster am PC (src/test)
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
}

// ---- Garmin-Uhr, Versuch -----------------------------------------------------------------------------------------------------
// Wieder ausbauen: diesen Block, den Ordner src/uhr und die Stellen mit „Garmin-Uhr“ in MainActivity und Punkteliste.menue löschen, fertig (docs/GARMIN.md).
android {
    sourceSets["main"].java.srcDir("src/uhr/main")
    sourceSets["test"].java.srcDir("src/uhr/test")
    sourceSets["test"].resources.srcDir("src/uhr/test-daten")
    // Nur der Name ändert sich: Bei gleicher Nummer lässt sich die Fassung ohne Uhr jederzeit darüber installieren
    defaultConfig.versionNameSuffix = "-uhr10"
}
dependencies {
    // Spricht über die App Garmin Connect mit der Uhr; geprüft: keine Rechte, kein Internet. Garmins eigene Lizenz, nichts davon ins Repo
    implementation("com.garmin.connectiq:ciq-companion-app-sdk:2.4.0@aar")
    implementation(project(":core")) // zählt wie in der Zähl-App
}
// ---- Ende Garmin-Uhr ---------------------------------------------------------------------------------------------------------

/** Ein Netz beim Bauen in die App legen, statt Gewichte im Repo zu haben. Die Prüfsumme gilt für das Netz selbst, denn die Hülle ist je nach Adresse eine andere. */
abstract class HoleNetz : DefaultTask() {
    @get:Input abstract val quelle: Property<String>
    @get:Input abstract val sha256: Property<String>
    /** Name in der App */ @get:Input abstract val datei: Property<String>
    /** So heißt es im ZIP-Paket; fehlt das, ist die Datei selbst das Netz. */ @get:Input @get:Optional abstract val imPaket: Property<String>
    @get:OutputDirectory abstract val ziel: DirectoryProperty

    @TaskAction
    fun hole() {
        val paket = temporaryDir.resolve("geladen")
        for (versuch in 1..4) {
            try {
                URI(quelle.get()).toURL().openStream().use { q -> paket.outputStream().use { q.copyTo(it) } }
                break
            } catch (e: java.io.IOException) {
                if (versuch == 4) throw e
                Thread.sleep(2000L shl versuch)
            }
        }
        val b = imPaket.orNull?.let { n -> ZipFile(paket).use { z -> z.getInputStream(z.getEntry(n)).readBytes() } } ?: paket.readBytes()
        val ist = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
        check(ist == sha256.get()) { "${datei.get()} ist ein anderes Netz als das geprüfte: $ist" }
        ziel.get().asFile.resolve(datei.get()).writeBytes(b)
    }
}

// MediaPipe Pose Landmarker „full“ (Google, Apache-Lizenz 2.0). Das zweite Netz im Paket meldet auch Zäune und Bäume als Menschen
val holeGelenknetz = tasks.register<HoleNetz>("holeGelenknetz") {
    datei = "gelenke.tflite"
    imPaket = "pose_landmarks_detector.tflite"
    quelle = "https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_full/float16/1/pose_landmarker_full.task"
    sha256 = "82be6d591b9dad7d29fe21dc9fd892bf8b9602c458fb05209283de8282a0c488"
}
// YOLOX-nano (Megvii, Apache-Lizenz 2.0) findet den hinteren Spieler, wenn weder Bewegung noch Ball verraten, wo er steht
val holePersonenfinder = tasks.register<HoleNetz>("holePersonenfinder") {
    datei = "personen.onnx"
    quelle = "https://github.com/Megvii-BaseDetection/YOLOX/releases/download/0.1.1rc0/yolox_nano.onnx"
    sha256 = "c789161ed43c8269fcd4e67c67eeeb4e80c622da2eb296a20bc6007bd18a0b7d"
}
androidComponents.onVariants { v -> for (t in listOf(holeGelenknetz, holePersonenfinder)) v.sources.assets?.addGeneratedSourceDirectory(t, HoleNetz::ziel) }

// Die Kamera-Tests selbst nutzen bewusst nur das reine Android-SDK (Camera2, MediaCodec),
// damit sie nichts messen, was eine Bibliothek verändert.
