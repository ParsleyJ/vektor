import org.gradle.api.tasks.testing.AbstractTestTask
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
}

kotlin {
    listOf(
        iosArm64(),
        iosSimulatorArm64()
    ).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "VektorRender"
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
        namespace = "com.parsleyj.vektor.render"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()

        compilerOptions {
            jvmTarget = JvmTarget.JVM_11
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(projects.vektorCore)
            implementation(libs.compose.uiGraphics)
            implementation(libs.compose.uiText)
            implementation(libs.compose.foundation)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
        jvmTest.dependencies {
            implementation(libs.ktoml.core)
        }
    }
}

// Compose-ui-graphics' wasm bundle pulls in skiko via webpack, which the
// current karma-based wasm test runner can't load — the bundle reaches the
// browser but karma times out waiting for results. JS works (chrome-headless
// loads skiko fine), JVM is the primary gate per AC, and real cross-target
// rendering arrives in issue 05. Suppress the empty-discovery failure on
// wasm for now; revisit when compose-multiplatform/wasm test infra stabilizes.
tasks.withType<AbstractTestTask>().configureEach {
    if (name.contains("wasmJs", ignoreCase = true)) {
        failOnNoDiscoveredTests = false
        ignoreFailures = true
    }
}
// The underlying karma process for wasm tests crashes before any tests
// run (skiko bundle never finishes loading), and Gradle reports this as
// a task failure separate from the "no tests" / "tests failed" surfaces.
// Disable the wasm browser test entirely until compose-multiplatform's
// wasm-karma test infra catches up. JVM + JS are exercised by allTests.
tasks.matching { it.name == "wasmJsBrowserTest" }.configureEach { enabled = false }
