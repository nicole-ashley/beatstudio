buildscript {
    // The Android Gradle Plugin is only put on the classpath when the app module is built,
    // so the pure-Kotlin core can be built and tested without the Android SDK or Google Maven.
    if (System.getenv("BEATSTUDIO_CORE_ONLY") == null) {
        repositories {
            google()
            mavenCentral()
        }
        dependencies {
            classpath(libs.android.gradle.plugin)
        }
    }
}

plugins {
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.roborazzi) apply false
    alias(libs.plugins.kover)
}

// One coverage report for the JVM unit tests of the common modules: ./gradlew koverXmlReport
// (build/reports/kover/report.xml). CI compares its uncovered counts against main (tools/ci/coverage.py).
dependencies {
    kover(project(":core"))
    kover(project(":shared"))
}

kover {
    reports {
        filters {
            excludes {
                // Generated from core/codebooks: data, not logic.
                classes("kiwi.ashley.nicole.beatstudio.core.audio.CodebookData")
            }
        }
    }
}
