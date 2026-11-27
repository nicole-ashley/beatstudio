buildscript {
    // The Android Gradle Plugin is only put on the classpath when the app module is built,
    // so the pure-Kotlin core can be built and tested without the Android SDK or Google Maven.
    if (System.getenv("BEAT_COMPOSER_CORE_ONLY") == null) {
        repositories {
            google()
            mavenCentral()
        }
        dependencies {
            classpath("com.android.tools.build:gradle:8.13.0")
        }
    }
}

plugins {
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
}
