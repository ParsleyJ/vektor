import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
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

// Single-source the Android SDK levels from gradle/libs.versions.toml
// (issue #282). The typed `libs` accessor is not visible inside a
// precompiled script plugin, so the catalog is reached through the
// VersionCatalogsExtension of the project this plugin is applied to.
val libs = the<VersionCatalogsExtension>().named("libs")

/** The catalog version [alias] as an Int, failing loud when absent or non-numeric. */
fun VersionCatalog.requiredIntVersion(alias: String): Int {
    val version =
        findVersion(alias).orElseThrow {
            IllegalStateException("version alias `$alias` missing from gradle/libs.versions.toml")
        }
    return version.requiredVersion.toIntOrNull()
        ?: error("version alias `$alias` (`$version`) is not an integer")
}

kotlin {
    // Explicit API mode, strict (issue #295). Every declaration reachable from
    // outside its module must state its visibility, and public functions /
    // properties must state their return type. The compiler — not review
    // convention — is now what stops an implementation detail from leaking
    // into the published surface, and it pairs with the `.api` dumps that
    // binary-compatibility-validator checks in `check`.
    // Applies to main compilations only; test sources are untouched.
    explicitApi()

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
        compileSdk = libs.requiredIntVersion("android-compileSdk")
        minSdk = libs.requiredIntVersion("android-minSdk")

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
