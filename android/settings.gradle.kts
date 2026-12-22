pluginManagement {
    repositories {
        google()
        // Googles Spiegel von Maven Central: Das Original drosselt die GitHub-Rechner manchmal (Fehler 429)
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        // Googles Spiegel von Maven Central: Das Original drosselt die GitHub-Rechner manchmal (Fehler 429)
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
    }
}
rootProject.name = "BallisticProbe"
include(":app", ":kern")
