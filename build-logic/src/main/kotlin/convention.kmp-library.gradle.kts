import org.gradle.api.tasks.testing.AbstractTestTask
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Convention plugin: the shared KMP target set + android library block that
// every :vektor-* library module needs. Modules add their own namespace,
// iOS framework baseName, sourceSets/dependencies, and (render only) extras.
plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("com.android.kotlin.multiplatform.library")
}

kotlin {
    listOf(
        iosArm64(),
        iosSimulatorArm64(),
    ).forEach { iosTarget ->
        iosTarget.binaries.framework {
            isStatic = true
            // baseName set per-module.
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
        // namespace set per-module.
        compileSdk = 36 // keep in sync with libs.versions.toml android-compileSdk
        minSdk = 24 // keep in sync with libs.versions.toml android-minSdk

        compilerOptions {
            jvmTarget = JvmTarget.JVM_11
        }
    }
}

// Compose composition tests (those in any `.composition.*` package) block on
// Skiko's `waitForIdle`, which never settles outside a controlled environment
// (headless JVM hosts, and the iOS simulator, where `waitForIdle` spins for
// 75+ minutes): the default `check` would hang. Exclude them from EVERY test
// task type (AbstractTestTask covers JVM `Test`, KotlinNativeSimulatorTest,
// and the JS/wasm browser test tasks — `Test` alone gates only the JVM, which
// is how the iOS-sim run ended up executing them). Opt back in with
// `-Pcomposition` (CI sets it, behind `xvfb`) where a framebuffer is available.
tasks.withType<AbstractTestTask>().configureEach {
    val composition = providers.gradleProperty("composition").isPresent
    if (!composition) {
        // AbstractTestTask has no filter(Action) overload (that's on the JVM
        // Test subtype), so configure the filter property directly.
        filter.isFailOnNoMatchingTests = false
        filter.excludeTestsMatching("*.composition.*")
    }
}
