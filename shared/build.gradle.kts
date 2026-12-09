import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kover)
    alias(libs.plugins.kotlin.compose)
}

// App logic and UI above core: the platform interfaces (package platform), the ViewModels and the screens.
// Platform code implements the interfaces (androidApp today); see the multiplatform rules in CLAUDE.md.
/** The machine's Compose for Desktop artifact suffix, such as linux-x64 or macos-arm64. */
val desktopTarget: String = run {
    val os = System.getProperty("os.name").lowercase()
    val arch = if (System.getProperty("os.arch") in setOf("aarch64", "arm64")) "arm64" else "x64"
    when {
        os.contains("mac") -> "macos-$arch"
        os.contains("windows") -> "windows-$arch"
        else -> "linux-$arch"
    }
}

evaluationDependsOn(":core")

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
                api(libs.compose.mp.ui)
                api(libs.compose.mp.foundation)
                api(libs.compose.mp.material3)
                implementation(libs.compose.mp.backhandler)
                api(libs.androidx.lifecycle.viewmodel)
                implementation(libs.lifecycle.mp.viewmodel.compose)
                implementation(libs.lifecycle.mp.runtime.compose)
                implementation(libs.kotlinx.datetime)
                implementation(libs.atomicfu)
            }
        }
        commonTest {
            // Core's TestPaths, so tests here can read core's test fixtures.
            kotlin.srcDir(project(":core").tasks.named("generateTestPaths"))
            dependencies {
                implementation(project(":shared-testing"))
                implementation(libs.kotlinx.io)
                implementation(libs.kotlin.test)
                implementation(libs.kotlinx.coroutines.test)
                implementation(libs.compose.mp.ui.test)
            }
        }
        jvmTest {
            dependencies {
                // Compose's renderer for this machine, so screen tests run on the JVM.
                implementation(libs.compose.mp.desktop.get().let { "${it.module.group}:${it.module.name}-$desktopTarget:${it.version}" })
            }
        }
    }
}

// The Android target, used by :androidApp. It needs the Android Gradle plugin, which is left out with
// BEATSTUDIO_CORE_ONLY, so it is set up by name here (the plugin's Kotlin DSL is not on this script's classpath then).
if (System.getenv("BEATSTUDIO_CORE_ONLY") == null) {
    apply(plugin = "com.android.kotlin.multiplatform.library")
    (kotlin as ExtensionAware).extensions.getByName("android").withGroovyBuilder {
        "setNamespace"("kiwi.ashley.nicole.beatstudio.shared")
        "setCompileSdk"(36)
        "setMinSdk"(26)
    }
}

// JUnit 4, like the Android tests, so the contract suites in :shared-testing run in both.
tasks.named<Test>("jvmTest") {
    useJUnit()
}
