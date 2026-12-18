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
        // Encoder MP3 LAME port Java murni (jump3r/java-lame, LGPL),
        // disematkan ke commit persis supaya tidak berubah diam-diam.
        maven { url = uri("https://jitpack.io") }
    }
}
rootProject.name = "PlaMasteringAudio"
include(":app")
