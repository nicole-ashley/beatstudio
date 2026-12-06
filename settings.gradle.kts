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

rootProject.name = "beatstudio"

include(":core", ":shared", ":shared-testing")

// The Android app needs the Android SDK. Set BEATSTUDIO_CORE_ONLY=1 to build
// and test only the common modules on a machine without it.
if (System.getenv("BEATSTUDIO_CORE_ONLY") == null) {
    include(":androidApp")
}
