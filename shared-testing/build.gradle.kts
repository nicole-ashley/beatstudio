import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
}

// Fakes of the platform interfaces in :shared, and the contract suites (package testing.contract) that
// every platform's adapters, and the fakes, are tested with.
kotlin {
    jvm {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain {
            dependencies {
                api(project(":shared"))
                api(libs.kotlin.test)
                api(libs.kotlinx.coroutines.test)
                implementation(libs.atomicfu)
            }
        }
        jvmMain {
            dependencies {
                api(libs.kotlin.test.junit)
            }
        }
    }
}
