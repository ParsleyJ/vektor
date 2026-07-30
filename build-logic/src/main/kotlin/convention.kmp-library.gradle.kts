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

// Compose composition tests (those in any `.composition.*` package) are
// excluded from EVERY default test task and opted back in with `-Pcomposition`
// (AbstractTestTask covers JVM `Test`, KotlinNativeSimulatorTest, and the
// JS/wasm browser test tasks — `Test` alone gates only the JVM, which is how
// the iOS-sim run ended up executing them). Historical note: the gate's
// original rationale — "Skiko's `waitForIdle` never settles outside a
// controlled environment" — was actually a Vektor recomposition-loop bug
// (composable defaults minting fresh produceState keys per pass); with that
// fixed, the suite is green headless on JVM and the iOS simulator in seconds.
// The gate remains because the browser targets' Skiko/Karma environment is
// still broken (#286); whether to un-gate by default is a #286 decision.
tasks.withType<AbstractTestTask>().configureEach {
    val composition = providers.gradleProperty("composition").isPresent
    if (!composition) {
        // AbstractTestTask has no filter(Action) overload (that's on the JVM
        // Test subtype), so configure the filter property directly.
        filter.isFailOnNoMatchingTests = false
        filter.excludeTestsMatching("*.composition.*")
    }
}
