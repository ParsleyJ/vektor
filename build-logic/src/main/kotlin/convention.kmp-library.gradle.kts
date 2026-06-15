import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Convention plugin: the shared KMP target set + android library block that
// every :vektor-* library module needs. Modules add their own namespace,
// iOS framework baseName, sourceSets/dependencies, and (render only) extras.
plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("com.android.kotlin.multiplatform.library")
}

kotlin {
    listOf(
        iosArm64(),
        iosSimulatorArm64(),
    ).forEach { iosTarget ->
        iosTarget.binaries.framework {
            isStatic = true
            // baseName set per-module.
        }
    }

    jvm()

    js {
        browser()
    }

    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        browser()
    }

    androidLibrary {
        // namespace set per-module.
        compileSdk = 36 // keep in sync with libs.versions.toml android-compileSdk
        minSdk = 24 // keep in sync with libs.versions.toml android-minSdk

        compilerOptions {
            jvmTarget = JvmTarget.JVM_11
        }
    }
}
