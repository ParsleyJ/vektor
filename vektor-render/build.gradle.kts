import org.jetbrains.kotlin.gradle.plugin.mpp.Framework

plugins {
    id("convention.kmp-library")
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

kotlin {
    // baseName for the iOS frameworks (per-module artifact name).
    // The frameworks themselves (isStatic) are declared by the convention
    // plugin; here we only reconfigure the already-created binaries — a
    // second `framework {}` call would collide ("binary already exists").
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.withType<Framework>().configureEach { baseName = "VektorRender" }
    }
    androidLibrary {
        namespace = "com.parsleyj.vektor.render"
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
        // LOAD-BEARING, VERSION-SENSITIVE iOS hand-wiring (see ADR below).
        //
        // Wire the per-arch iOS source sets into iosMain so the skikoMain
        // `actual` reaches them. Under Compose-Multiplatform 1.11.1 +
        // Kotlin 2.4.0 (pinned in gradle/libs.versions.toml as
        // `composeMultiplatform` / `kotlin`), applying the Compose-MP
        // Gradle plugin replaces the default KMP hierarchy template with one
        // that stops at appleMain and does NOT connect the per-arch
        // iosArm64Main / iosSimulatorArm64Main sets to iosMain. That leaves
        // iosMain orphaned: without these two explicit `dependsOn` edges the
        // iOS targets never see iosMain (nor, transitively, skikoMain's
        // `actual`s) and the iOS build fails to resolve the expect/actuals.
        //
        // This is the in-tree ADR for the wrinkle (issue #63): the design is
        // correct; only its discoverability was weak. REVISIT TRIGGER — on any
        // Kotlin or Compose-Multiplatform version bump, re-check whether the
        // default hierarchy template now connects iosMain on its own; if so,
        // these explicit edges (and possibly the whole hand-rolled skikoMain
        // group) can be removed. Kept module-local on purpose: it is specific
        // to :vektor-render's Skiko/Compose-MP coupling, so it stays out of
        // the shared `convention.kmp-library` plugin (issue #62).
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
