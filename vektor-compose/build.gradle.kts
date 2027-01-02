import org.jetbrains.kotlin.gradle.plugin.mpp.Framework

plugins {
    id("convention.kmp-library")
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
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
        it.binaries.withType<Framework>().configureEach { baseName = "VektorCompose" }
    }
    androidLibrary {
        namespace = "com.parsleyj.vektor.compose"
    }

    sourceSets {
        commonMain.dependencies {
            implementation(projects.sharedProject)
            implementation(projects.sharedRender)
            api(projects.libRaster)
            implementation(projects.featureParse)
            implementation(projects.vektorCore)
            implementation(projects.infraDraw)
            implementation(libs.compose.runtime)
            implementation(libs.compose.ui)
            implementation(libs.compose.foundation)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutinesTest)
            // Shared cross-module test helpers (TestColors, fixture DSL).
            implementation(projects.vektorTestSupport)
            @OptIn(org.jetbrains.compose.ExperimentalComposeLibrary::class)
            implementation(compose.uiTest)
        }
        jvmTest.dependencies {
            // Skia binaries for the Desktop test runtime (createComposeRule
            // and runComposeUiTest both need Skiko on JVM).
            implementation(compose.desktop.currentOs)
        }
    }
}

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
                    // Declares the ComponentActivity that `runComposeUiTest` launches.
                    implementation(libs.androidx.composeUiTestManifest)
                }
            }
        }
    }
    // The Compose resources plugin leaves this copy task's output unset for device tests,
    // and the tests use no Compose resources.
    tasks
        .matching {
            it.name == "copyAndroidDeviceTestComposeResourcesToAndroidAssets"
        }.configureEach { enabled = false }
    tasks.matching { it.name == "bundleAndroidMainAar" }.configureEach {
        doFirst {
            throw GradleException(
                "-PandroidDeviceTests=true raises minSdk to 31 for device tests. " +
                    "Build the release AAR in a separate run without that flag.",
            )
        }
    }
}
