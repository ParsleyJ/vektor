import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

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
            baseName = "VektorCore"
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
        namespace = "com.parsleyj.vektor.core"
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
            implementation(libs.kotlinx.coroutinesCore)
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
        }
        jvmTest.dependencies {
            // module.verify() — reflection-based graph check, JVM-only.
            // Stopgap until the Koin Compiler Plugin supports Kotlin
            // 2.4 (#16).
            implementation(libs.koin.test)
        }
    }
}
