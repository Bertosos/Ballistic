pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "Ballistic"
include(":core") // Zählung, Statistik (reines Kotlin)
include(":ballistic") // die App
include(":app") // Kamera-Test-App
