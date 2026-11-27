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

rootProject.name = "beat-composer"

include(":core")

// The Android app needs the Android SDK. Set BEAT_COMPOSER_CORE_ONLY=1 to build
// and test only the pure-Kotlin core on a machine without it.
if (System.getenv("BEAT_COMPOSER_CORE_ONLY") == null) {
    include(":app")
}
