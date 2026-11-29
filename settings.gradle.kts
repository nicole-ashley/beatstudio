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
        // NewPipe Extractor (and its nanojson fork) are only published on JitPack.
        maven("https://jitpack.io") {
            content { includeGroupByRegex("com\\.github\\.TeamNewPipe.*") }
        }
    }
}

rootProject.name = "beat-composer"

include(":core")

// The Android app needs the Android SDK. Set BEAT_COMPOSER_CORE_ONLY=1 to build
// and test only the pure-Kotlin core on a machine without it.
if (System.getenv("BEAT_COMPOSER_CORE_ONLY") == null) {
    include(":app")
}
