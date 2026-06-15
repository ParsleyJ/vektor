import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Internal test-only tooling. NOT published and deliberately OUT of the
// Detekt KDoc gate / publish gates (the gate's module list in the root
// build is hard-coded and intentionally does not name this module). It
// is the cross-module substitute for `java-test-fixtures`, which does not
// work with `kotlin("multiplatform")` (see issue #52 plan §1a/§1b): its
// `commonMain` hosts shared test helpers that any module's `commonTest`
// can resolve via `commonTestImplementation(projects.vektorTestSupport)`.
plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
}

kotlin {
    listOf(
        iosArm64(),
        iosSimulatorArm64(),
    ).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "VektorTestSupport"
            isStatic = true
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
        namespace = "com.parsleyj.vektor.testsupport"
        compileSdk =
            libs.versions.android.compileSdk
                .get()
                .toInt()
        minSdk =
            libs.versions.android.minSdk
                .get()
                .toInt()

        compilerOptions {
            jvmTarget = JvmTarget.JVM_11
        }
    }

    sourceSets {
        commonMain.dependencies {
            // Color.Resolved for the TestColors palette.
            implementation(projects.vektorCore)
            // Koin + Module parameters for the cross-module override helper.
            implementation(libs.koin.core)
            // Helpers may call assert*/fail from the kotlin.test API.
            implementation(libs.kotlin.test)
        }
    }
}
