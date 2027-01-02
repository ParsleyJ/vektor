import org.jetbrains.kotlin.gradle.plugin.mpp.Framework

plugins {
    id("convention.kmp-library")
    // Test mocks for constructor-injected collaborators (ADR-0030).
    alias(libs.plugins.mokkery)
}

kotlin {
    // What the modules share among themselves (`@InternalVektorApi`).
    compilerOptions {
        optIn.add("com.parsleyj.vektor.document.InternalVektorApi")
    }

    // baseName for the iOS frameworks (per-module artifact name).
    // The frameworks themselves (isStatic) are declared by the convention
    // plugin; here we only reconfigure the already-created binaries — a
    // second `framework {}` call would collide ("binary already exists").
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.withType<Framework>().configureEach { baseName = "VektorCore" }
    }
    androidLibrary {
        namespace = "com.parsleyj.vektor.core"
    }

    sourceSets {
        commonMain.dependencies {
            api(projects.coreDocument)
            api(projects.coreScene)
            implementation(libs.kotlinx.coroutines.core)
            // Multiplatform monitor lock (SynchronizedObject) for the
            // thread-safe ProjectionCache: real on JVM/Native, no-op on
            // single-threaded JS/Wasm.
            implementation(libs.atomicfu)
            api(libs.kotlinx.collectionsImmutable)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            // runTest for the suspend asset-loading surface.
            implementation(libs.kotlinx.coroutinesTest)
            // Shared cross-module test helpers (TestColors, fixture DSL).
            // No cycle: core's *test* set → support → core's *main*.
            implementation(projects.vektorTestSupport)
            implementation(projects.vektorBuild)
            implementation(projects.sharedProject)
            implementation(project(":shared-project:domain"))
        }
    }
}
