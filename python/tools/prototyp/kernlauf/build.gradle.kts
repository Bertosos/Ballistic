// Startet den Rechenkern der App am PC, siehe src/Lauf.kt. Übersetzt dessen Quellen mit, damit auch Internes erreichbar ist.
plugins {
    id("org.jetbrains.kotlin.jvm") version "2.0.21"
    application
}
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    sourceSets["main"].kotlin.setSrcDirs(listOf("src", "../../../../android/kern/src/main/kotlin"))
}
application { mainClass.set("app.ballistic.kern.LaufKt") }
