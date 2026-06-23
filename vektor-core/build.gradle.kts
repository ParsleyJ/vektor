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
        it.binaries.withType<Framework>().configureEach { baseName = "VektorCore" }
    }
    androidLibrary {
        namespace = "com.parsleyj.vektor.core"
    }

    sourceSets {
        commonMain.dependencies {
            implementation(libs.kotlinx.coroutinesCore)
            // Multiplatform monitor lock (SynchronizedObject) for the
            // thread-safe ProjectionCache: real on JVM/Native, no-op on
            // single-threaded JS/Wasm.
            implementation(libs.atomicfu)
            api(libs.kotlinx.collectionsImmutable)
            // Internal DI only — Koin types must never leak into the
            // public API surface, hence implementation not api.
            implementation(libs.koin.core)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            // runTest for the suspend asset-loading surface.
            implementation(libs.kotlinx.coroutinesTest)
            // Shared cross-module test helpers (Koin override, TestColors).
            // No cycle: core's *test* set → support → core's *main*.
            implementation(projects.vektorTestSupport)
            implementation(projects.vektorBuild)
        }
        jvmTest.dependencies {
            // module.verify() — reflection-based graph check, JVM-only.
            // Stopgap until the Koin Compiler Plugin supports Kotlin
            // 2.4 (#16).
            implementation(libs.koin.test)
        }
    }
}
