// Internal test-only tooling. NOT published and deliberately OUT of the
// Detekt KDoc gate / publish gates (the gate derives its module list from
// the `convention.kmp-library` plugin; this module is the one explicit
// opt-out — `kdocGateExcludedModules` in the root build.gradle.kts). It
// is the cross-module substitute for `java-test-fixtures`, which does not
// work with `kotlin("multiplatform")` (see issue #52 plan §1a/§1b): its
// `commonMain` hosts shared test helpers that any module's `commonTest`
// can resolve via `commonTestImplementation(projects.vektorTestSupport)`.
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
        it.binaries.withType<Framework>().configureEach { baseName = "VektorTestSupport" }
    }
    androidLibrary {
        namespace = "com.parsleyj.vektor.testsupport"
    }

    sourceSets {
        commonMain.dependencies {
            // Color.Resolved for the TestColors palette, plus the whole
            // document/node model the fixture DSL returns. `api` so that a
            // consuming `commonTest` sees the model types the DSL exposes
            // without re-declaring the dependency.
            api(projects.coreDocument)
            api(projects.coreScene)
            // The `svgDoc { ... }` fixture DSL is thin sugar over `Build` /
            // `BuildDsl`, and its callers write `svg { circle(...) }` with
            // those very builders — so the dependency has to be `api`.
            //
            // Direction check: :lib-build depends on :feature-build (main)
            // and :lib-write on :feature-write (main), while build and write
            // use :vektor-test-support only from `commonTest`. Adding
            // test-support → build/write therefore closes no cycle: nothing's
            // *main* configuration depends on test-support, so the main
            // graph stays core ← feature ← lib ← test-support.
            api(projects.libBuild)
            api(projects.libWrite)
            // Helpers ARE assertions — `assertCloseTo`, `asPathLike`,
            // `IssueRecorder.assertNone` all call into kotlin.test, and
            // `nodeAs` is inline, so its body compiles at the call site.
            // `api` so consumers resolve it without re-declaring.
            api(libs.kotlin.test)
        }
    }
}
