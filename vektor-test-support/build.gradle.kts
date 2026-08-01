// Internal test-only tooling. NOT published and deliberately OUT of the
// Detekt KDoc gate / publish gates (the gate derives its module list from
// the `convention.kmp-library` plugin; this module is the one explicit
// opt-out — `kdocGateExcludedModules` in the root build.gradle.kts). It
// is the cross-module substitute for `java-test-fixtures`, which does not
// work with `kotlin("multiplatform")` (see issue #52 plan §1a/§1b): its
// `commonMain` hosts shared test helpers that any module's `commonTest`
// can resolve via `commonTestImplementation(projects.vektorTestSupport)`.
import org.jetbrains.kotlin.gradle.plugin.mpp.Framework

plugins {
    id("convention.kmp-library")
}

kotlin {
    // baseName for the iOS frameworks (per-module artifact name).
    // The frameworks themselves (isStatic) are declared by the convention
    // plugin; here we only reconfigure the already-created binaries — a
    // second `framework {}` call would collide ("binary already exists").
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.withType<Framework>().configureEach { baseName = "VektorTestSupport" }
    }
    androidLibrary {
        namespace = "com.parsleyj.vektor.testsupport"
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
