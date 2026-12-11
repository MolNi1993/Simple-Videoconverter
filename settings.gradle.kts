pluginManagement {
    repositories {
        google()
        maven("https://maven-central.storage-download.googleapis.com/maven2") { name = "centralMirror" }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositories {
        google()
        maven("https://maven-central.storage-download.googleapis.com/maven2") { name = "centralMirror" }
        mavenCentral()
    }
}
rootProject.name = "Vidconvert"
include(":app")
