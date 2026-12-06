plugins {
    id("com.android.application")
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.roborazzi)
}

// Build settings that CI passes as Gradle properties (-P or ORG_GRADLE_PROJECT_<name>).
// Locally they can go in ~/.gradle/gradle.properties; all are optional.
fun prop(name: String): String? = (findProperty(name) as String?)?.takeIf { it.isNotBlank() }

// The About page's licence texts: src/main/assets/licenses, plus these two copied in so they are kept in one place.
val licenceAssets = layout.buildDirectory.dir("generated/licenceAssets")
val copyLicences by tasks.registering(Sync::class) {
    from(rootProject.file("LICENSE")) { rename { "GPL-3.0.txt" } }
    from(project(":core").file("codebooks/WW2OGG-LICENSE.txt")) {
        rename { "ww2ogg.txt" }
    }
    into(licenceAssets.map { it.dir("licenses") })
}
tasks.matching { it.name == "preBuild" }.configureEach { dependsOn(copyLicences) }
androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addStaticSourceDirectory(licenceAssets.get().asFile.path)
    }
}

// Release signing key (path relative to the repo root, or absolute). Without it, release APKs are unsigned.
val releaseStoreFile = prop("beatstudioStoreFile")

android {
    namespace = "kiwi.ashley.nicole.beatstudio"
    compileSdk = 36

    defaultConfig {
        applicationId = "kiwi.ashley.nicole.beatstudio"
        minSdk = 26
        targetSdk = 36
        versionCode = prop("beatstudioVersionCode")?.toInt() ?: 1
        versionName = prop("beatstudioVersionName") ?: "0.1.0-dev"
        // PR builds get their own app ID and name so they install next to the beta and the release.
        applicationIdSuffix = prop("beatstudioAppIdSuffix")
        resValue("string", "app_name", prop("beatstudioAppName") ?: "Beatstudio")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        externalNativeBuild {
            cmake {
                // 16 KB page sizes (Android 15+): the NDK's own flag, next to the linker flags in CMakeLists.txt.
                arguments += "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON"
            }
        }
    }

    signingConfigs {
        if (releaseStoreFile != null) {
            create("release") {
                storeFile = rootProject.file(releaseStoreFile)
                storePassword = prop("beatstudioStorePassword")
                keyAlias = prop("beatstudioKeyAlias")
                keyPassword = prop("beatstudioKeyPassword") ?: prop("beatstudioStorePassword")
            }
        }
    }

    buildTypes {
        release {
            if (releaseStoreFile != null) signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        // File names with accents (the Files contract) need a UTF-8 locale on the machine running the tests.
        unitTests.all { it.environment("LC_ALL", "C.UTF-8") }
    }

    buildFeatures {
        compose = true
        resValues = true
    }


    // One APK per ABI plus a universal one, so each device can install a smaller APK.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
            isUniversalApk = true
        }
    }

    // libvorbis for the music export (VorbisEncoder.kt); its sources are downloaded by CMake.
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.documentfile)
    implementation(libs.media3.exoplayer)
    implementation(libs.newpipe.extractor)
    coreLibraryDesugaring(libs.android.desugar)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    // Compose's native path library: the first 16 KB page aligned release, in case Compose pulls an older one.
    implementation(libs.androidx.graphics.path)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)
    testImplementation(project(":shared-testing"))
    androidTestImplementation(project(":shared-testing"))
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.junit)
    testImplementation(libs.junit4)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.compose.ui.test.junit4)
}
