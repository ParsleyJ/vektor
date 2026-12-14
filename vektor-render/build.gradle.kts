import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi
import org.jetbrains.kotlin.gradle.plugin.mpp.Framework

plugins {
    id("convention.kmp-library")
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    // Test mocks for constructor-injected collaborators (ADR-0030).
    alias(libs.plugins.mokkery)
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

    // `skikoMain` is a custom intermediate source set shared by every
    // Skiko-backed target (JVM, iOS, JS, WASM). It houses the Skiko PNG
    // encoder `actual` so it is not duplicated four times. Android is the
    // only target outside this group — it has its own native-Bitmap
    // `actual` under androidMain.
    //
    // Declaring it as a template group (rather than hand-wiring `dependsOn`
    // edges) keeps Kotlin's default hierarchy template applied, which both
    // silences the "Default Hierarchy Template not applied" warning and lets
    // the template wire iosArm64Main/iosSimulatorArm64Main -> iosMain for us.
    @OptIn(ExperimentalKotlinGradlePluginApi::class)
    applyDefaultHierarchyTemplate {
        common {
            group("skiko") {
                withJvm()
                withJs()
                withWasmJs()
                withIos()
            }
        }
    }

    sourceSets {
        commonMain.dependencies {
            api(projects.vektorCore)
            // Issue #64: rasterizeSvg folds parse + rasterize into one call, so
            // the render tier needs parse / ParseResult / UnknownPolicy on its
            // surface. `api` (not implementation) because those types appear in
            // the new public functions' signatures and transitively reach
            // :vektor-compose and :vektor-samples through the existing
            // api(vektorRender) chain. Clean DAG: render -> parser -> core (the
            // parser depends only on core + koin, no compose.runtime.*, so the
            // HeadlessJvmRasterizeTest tier-boundary sentinel still holds).
            api(projects.vektorParser)
            api(libs.compose.uiGraphics)
            implementation(libs.compose.uiText)
            implementation(libs.compose.foundation)
            // Internal DI only — Koin types must never leak into the
            // public API surface, hence implementation not api.
            implementation(libs.koin.core)
            // Multiplatform monitor lock (SynchronizedObject) for the
            // thread-safe DocumentProjectionCache: real on JVM/Native,
            // no-op on single-threaded JS/Wasm. Mirrors vektor-core's usage.
            implementation(libs.atomicfu)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutinesTest)
            // Shared cross-module test helpers (TestColors, fixture DSL).
            implementation(projects.vektorTestSupport)
            implementation(projects.vektorBuild)
        }
        jvmTest.dependencies {
            implementation(projects.vektorBuild)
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

// Device tests on a connected Android device, opted in with `-PandroidDeviceTests=true`
// (run `connectedAndroidDeviceTest`). They reuse `commonTest`. Without that value the
// build is unchanged. Release AARs must come from a separate build without the flag.
val deviceTestMinSdk = 31

if (providers.gradleProperty("androidDeviceTests").orNull.toBoolean()) {
    kotlin {
        androidLibrary {
            // D8 rejects the spaces in common test names below API 31. The DSL has no
            // device-test minSdk, so this raises the whole library for the run; the
            // guard on `bundleAndroidMainAar` below stops it producing a release AAR.
            minSdk = deviceTestMinSdk
            // The "test" tree makes `androidDeviceTest` share `commonTest`.
            withDeviceTestBuilder { sourceSetTreeName = "test" }.configure {
                instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
            }
        }
        sourceSets {
            getByName("androidDeviceTest") {
                dependencies {
                    implementation(libs.androidx.testRunner)
                    implementation(libs.androidx.testExt.junit)
                }
            }
        }
    }
    // The Compose resources plugin leaves this copy task's output unset for device tests,
    // and the tests use no Compose resources.
    tasks.matching { it.name == "copyAndroidDeviceTestComposeResourcesToAndroidAssets" }.configureEach { enabled = false }
    tasks.matching { it.name == "bundleAndroidMainAar" }.configureEach {
        doFirst {
            throw GradleException(
                "-PandroidDeviceTests=true raises minSdk to 31 for device tests. " +
                    "Build the release AAR in a separate run without that flag.",
            )
        }
    }
}
