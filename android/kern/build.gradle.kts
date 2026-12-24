plugins {
    id("org.jetbrains.kotlin.jvm")
}

// Rechenkern ohne Android-Abhängigkeiten: Port der Python-Module in python/ballistic.
// Läuft und testet sich auf jedem PC: ./gradlew :kern:test
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    sourceSets["test"].kotlin.srcDir("src/szene/kotlin")
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}

// Pixelschleifen in C (src/main/c). Fürs Handy übersetzt sie die App; hier nur, damit die Tests sie mit Kotlin vergleichen können.
val cFuerTests by tasks.registering(Exec::class) {
    val quelle = file("src/main/c/pixel.c")
    val ziel = layout.buildDirectory.file("c/libballistic.so").get().asFile
    val java = System.getProperty("java.home") + "/include"
    inputs.file(quelle)
    outputs.file(ziel)
    onlyIf { File("/usr/bin/cc").exists() } // sonst laufen die Tests nur in Kotlin
    doFirst { ziel.parentFile.mkdirs() }
    commandLine("cc", "-O2", "-ffp-contract=off", "-Wall", "-shared", "-fPIC", "-I$java", "-I$java/linux", "-o", ziel.path, quelle.path, "-lm")
}
tasks.test {
    dependsOn(cFuerTests)
    systemProperty("java.library.path", layout.buildDirectory.dir("c").get().asFile.path)
}
