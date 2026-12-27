import org.cyclonedx.gradle.CyclonedxDirectTask
import org.cyclonedx.model.Component
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ktlint)
    alias(libs.plugins.ksp)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.cyclonedx)
}

// Version from the git tag (vX.Y.Z) in CI; local builds are 0.0.0-dev.
val tag = System.getenv("CI_COMMIT_TAG")?.removePrefix("v")
val versionParts = tag?.split(".")?.map { it.toInt() } ?: listOf(0, 0, 0)

version = tag ?: "0.0.0-dev"

// Release signing comes from the environment; without it the release build is unsigned.
val keystoreFile = System.getenv("PACER_KEYSTORE_FILE")

android {
    namespace = "net.simoncor.pacer"
    compileSdk {
        // Compose 1.13 needs the 37.1 platform.
        version = release(37) { minorApiLevel = 1 }
    }
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "net.simoncor.pacer"
        minSdk = 29
        targetSdk = 37
        versionCode = versionParts[0] * 10000 + versionParts[1] * 100 + versionParts[2] + 1
        versionName = tag ?: "0.0.0-dev"
    }

    signingConfigs {
        if (keystoreFile != null) {
            create("release") {
                storeFile = file(keystoreFile)
                storePassword = System.getenv("PACER_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("PACER_KEY_ALIAS")
                keyPassword = System.getenv("PACER_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            // The map library is over 10 MB per CPU type, and every phone Pacer is for is arm64. Debug builds keep all
            // of them, for the emulator.
            ndk { abiFilters += "arm64-v8a" }
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (keystoreFile != null) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // Compressed in the APK: an update is almost half as large to download, for a few MB more on the phone.
    packaging { jniLibs { useLegacyPackaging = true } }

    testOptions {
        // android.util.Log and the like do nothing in the tests.
        unitTests.isReturnDefaultValues = true
    }

    lint {
        warningsAsErrors = true
        abortOnError = true
        checkDependencies = false
        // Version bumps are Renovate's job.
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion")
        // Timber comes in with MapLibre; Pacer logs with android.util.Log.
        disable += "LogNotTimber"
        // Releases are arm64 only: Pacer is for phones, not Chromebooks.
        disable += "ChromeOsAbiSupport"
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

// SBOM of what ships in the release APK: ./gradlew :app:cyclonedxDirectBom -> build/reports/cyclonedx-direct/
tasks.named<CyclonedxDirectTask>("cyclonedxDirectBom") {
    projectType = Component.Type.APPLICATION
    includeConfigs = listOf("releaseRuntimeClasspath")
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

base {
    archivesName.set("pacer-${android.defaultConfig.versionName}")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.datastore.preferences)
    implementation(libs.maplibre)
    implementation(libs.serialization.json)
    implementation(libs.play.location)
    implementation(libs.code.scanner)
    implementation(libs.health.connect)
    constraints { implementation(libs.guava) { because("the one Health Connect asks for has known vulnerabilities") } }
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    debugImplementation(libs.compose.ui.tooling)
    testImplementation(libs.junit)
    // SQLite for the database tests; only the library itself, Room brings the rest.
    testImplementation(libs.sqlite.bundled.jvm) { isTransitive = false }
}
