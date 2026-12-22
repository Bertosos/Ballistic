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
