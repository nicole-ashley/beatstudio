import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

// App logic above core: the platform interfaces (package platform) and the code that uses them.
// Platform code implements the interfaces (androidApp today); see the multiplatform rules in CLAUDE.md.
kotlin {
    jvm {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain {
            dependencies {
                api(project(":core"))
                api(libs.kotlinx.coroutines.core)
                api(libs.compose.mp.runtime)
                api(libs.androidx.lifecycle.viewmodel)
                implementation(libs.kotlinx.datetime)
                implementation(libs.atomicfu)
            }
        }
        commonTest {
            dependencies {
                implementation(project(":shared-testing"))
                implementation(libs.kotlin.test)
                implementation(libs.kotlinx.coroutines.test)
            }
        }
    }
}

tasks.named<Test>("jvmTest") {
    useJUnitPlatform()
}
