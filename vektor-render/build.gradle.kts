import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

kotlin {
    listOf(
        iosArm64(),
        iosSimulatorArm64(),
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
            api(projects.vektorCore)
            api(libs.compose.uiGraphics)
            implementation(libs.compose.uiText)
            implementation(libs.compose.foundation)
            // Internal DI only — Koin types must never leak into the
            // public API surface, hence implementation not api.
            implementation(libs.koin.core)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            // Shared cross-module test helpers (Koin override, TestColors).
            implementation(projects.vektorTestSupport)
        }
        // Intermediate source set shared by every Skiko-backed target
        // (JVM, iOS, JS, WASM). Houses the Skiko PNG encoder `actual`
        // so it is not duplicated four times. Android is the only
        // target outside this group — it has its own native-Bitmap
        // actual under androidMain.
        val skikoMain by creating {
            dependsOn(commonMain.get())
        }
        val iosMainSet = iosMain.get()
        iosMainSet.dependsOn(skikoMain)
        // Wire the per-arch iOS source sets into iosMain so the
        // skikoMain `actual` reaches them. The default KMP hierarchy
        // template stops at appleMain in this Compose-MP setup,
        // leaving iosMain orphaned without these explicit edges.
        iosArm64Main.get().dependsOn(iosMainSet)
        iosSimulatorArm64Main.get().dependsOn(iosMainSet)
        jvmMain.get().dependsOn(skikoMain)
        jsMain.get().dependsOn(skikoMain)
        wasmJsMain.get().dependsOn(skikoMain)
        jvmTest.dependencies {
            implementation(libs.ktoml.core)
            // Skiko native binaries for the current host. Required so JVM
            // tests can actually instantiate ImageBitmap (Skia-backed on
            // JVM). The compose-multiplatform plugin exposes the helper.
            implementation(compose.desktop.currentOs)
            // SuiteHarness parses each fixture's SVG into an
            // SvgDocument before rasterizing. An earlier stub used a placeholder
            // because the stub `rasterize` ignored the document; with
            // the real renderer now in place, real parsing is
            // required for the SSIM oracle to be meaningful.
            implementation(projects.vektorParser)
            // module.verify() — reflection-based graph check, JVM-only.
            // Stopgap until the Koin Compiler Plugin supports Kotlin
            // 2.4 (#16).
            implementation(libs.koin.test)
        }
    }
}

// HeadlessJvmRasterizeTest uses ClassLoader.findLoadedClass (a protected
// JDK method) via reflection to prove that compose-runtime classes never
// load. Java 9+ requires --add-opens to make the method accessible to
// unnamed modules.
tasks.named<Test>("jvmTest") {
    jvmArgs("--add-opens=java.base/java.lang=ALL-UNNAMED")
}

// Compose-ui-graphics' wasm bundle pulls in skiko via webpack, which the
// current karma-based wasm test runner can't load — the underlying karma
// process for wasm tests crashes before any tests run (skiko bundle never
// finishes loading). JS works (chrome-headless loads skiko fine), JVM is
// the primary gate per AC, and real cross-target rendering is in place.
// Disable the wasm browser test entirely until
// compose-multiplatform's wasm-karma test infra catches up; JVM + JS are
// exercised by allTests.
tasks.matching { it.name == "wasmJsBrowserTest" }.configureEach { enabled = false }
