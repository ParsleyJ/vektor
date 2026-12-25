import dev.detekt.gradle.Detekt
import dev.detekt.gradle.DetektCreateBaselineTask
import org.gradle.api.file.FileTreeElement
import org.gradle.api.specs.Spec
import java.io.File

plugins {
    // this is necessary to avoid the plugins to be loaded multiple times
    // in each subproject's classloader
    alias(libs.plugins.androidApplication) apply false
    alias(libs.plugins.androidMultiplatformLibrary) apply false
    alias(libs.plugins.composeMultiplatform) apply false
    alias(libs.plugins.composeCompiler) apply false
    alias(libs.plugins.kotlinJvm) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.kotlinMultiplatform) apply false
    alias(libs.plugins.mokkery) apply false

    // Quality gates. Applied to the root project only; they scan the whole
    // tree so `./gradlew check` enforces formatting + the public-API KDoc gate.
    base
    alias(libs.plugins.spotless)
    alias(libs.plugins.detekt)
    alias(libs.plugins.binaryCompatibilityValidator)
}

// ---- group + version -------------------------------------
// Publishing destination is deliberately undecided/unwired; this only stamps
// coordinates onto built artifacts. Nothing is published from this build.
allprojects {
    group = "com.parsleyj"
    version = "0.0.0-SNAPSHOT"
}

// ---- spotless (ktlint, full standard ruleset) ------------------------------
// Rule toggles passed in-build (spotless does not treat `.editorconfig` as a
// task input, so toggles there are unreliable). Full standard ruleset stays on;
// only `filename` is off — see .editorconfig for the rationale.
val ktlintOverrides =
    mapOf(
        "ktlint_function_naming_ignore_when_annotated_with" to "Composable",
        "ktlint_standard_filename" to "disabled",
    )

// Spotless already skips each subproject's own build dir; these patterns cover
// the root and build-logic/build. Never `**/build/**`: it also matched the
// source package `com.parsleyj.vektor.build` (#362). Spotless walks the whole
// root dir (ignoring .gitignore), so `.claude/**` keeps agent worktrees (and
// their generated build outputs) out of a main-checkout spotlessApply.
val gradleBuildOutputDirs = arrayOf("build/**", "*/build/**", ".claude/**")

spotless {
    kotlin {
        target("**/*.kt")
        targetExclude(*gradleBuildOutputDirs)
        ktlint(libs.versions.ktlint.get()).editorConfigOverride(ktlintOverrides)
    }
    kotlinGradle {
        target("**/*.gradle.kts")
        targetExclude(*gradleBuildOutputDirs)
        ktlint(libs.versions.ktlint.get()).editorConfigOverride(ktlintOverrides)
    }
}

// ---- detekt (KDoc gate + size/complexity ratchet) --------------------------
// Two focused gates (config/detekt/detekt.yml): the `comments`
// UndocumentedPublic* rules (public-API KDoc) and the `complexity` size rules.
// Existing size violations are grandfathered in config/detekt/baseline.xml —
// the ratchet only stops NEW oversized units; shrinking the grandfathered ones
// is tracked in the maintainability-audit epic.
// Scope is the *Main source sets of the library + samples modules ONLY: test
// functions are public-by-default but never need KDoc, so test source sets are
// excluded by selecting the `*Main` directories explicitly (a `*Main` include
// glob on the Detekt task did not reliably exclude them).
//
// The module list is DERIVED, not hand-maintained (issue #282): every
// subproject applying `convention.kmp-library` is gated automatically, so a
// new module cannot silently escape the gate. Opt-outs are explicit — the
// only one is vektor-test-support (internal test-only tooling; rationale in
// its build.gradle.kts). The provider resolves when the Detekt task snapshots
// its sources, i.e. after all subprojects are evaluated.
//
// detekt is pinned to a 2.0.0 ALPHA (issue #320). 1.23.8 is the last stable
// release and its bundled Kotlin compiler predates context parameters, so it
// false-positived UndocumentedPublicFunction on every `context(...)` function
// in vektor-build — which forced four file-wide suppressions and left that
// whole DSL surface outside the gate. 2.0.0-alpha.6 is built against Kotlin
// 2.4.10 and parses them correctly, so the suppressions are gone and the KDoc
// gate covers the DSL for real. Upstream warns of further breaking changes
// before 2.0.0 stable; detekt is a build-only quality gate here, never a
// shipped dependency. Changelog: https://detekt.dev/changelog-2.0.0
//
// SCOPE LIMIT of this task, by construction: it has no `classpath` — there is
// no coherent single one for an aggregate of six modules' commonMain plus every
// platform source set — so it runs in detekt's `light` analysis mode, and
// `dev.detekt.core.RuleDescriptor` deactivates every rule upstream annotates
// `RequiresAnalysisApi` in that mode. The deactivation is silent; adding
// `debug = true` to the extension below surfaces "The rule '<X>' requires type
// resolution but it was run without it." — with the config as committed there
// are zero such lines, i.e. nothing this gate configures is being dropped.
// The Analysis-API rules therefore live in config/detekt/detekt-analysis.yml
// and run from per-module full-mode tasks that the detekt Gradle plugin wires
// to real compilation classpaths — see the detekt block in
// build-logic/src/main/kotlin/convention.kmp-library.gradle.kts (issue #322).
// `LongParameterList` is the only such rule this repo activates; audited
// 2026-08-06 against detekt 2.0.0-alpha.6, where 93 rules carry the marker but
// only 4 of them (`LongParameterList`, `NamedArguments`, `NestedScopeFunctions`,
// `ReplaceSafeCallChainWithRun`) sit in the `comments` / `complexity` sets this
// config draws from.
val kdocGateExcludedModules = setOf("vektor-test-support")
val kdocGateMainSourceDirs =
    provider {
        subprojects
            .filter { it.plugins.hasPlugin("convention.kmp-library") && it.name !in kdocGateExcludedModules }
            .flatMap { module ->
                module.projectDir
                    .resolve("src")
                    .listFiles()
                    ?.toList()
                    .orEmpty()
                    .filter { it.isDirectory && it.name.endsWith("Main") }
            }
    }

detekt {
    buildUponDefaultConfig = false
    config.setFrom(files("config/detekt/detekt.yml"))
    source.setFrom(kdocGateMainSourceDirs)
    baseline = file("config/detekt/baseline.xml")
}

// Detekt must never analyse Gradle build OUTPUT (generated + compiled sources).
// The obvious spelling of that — `exclude("**/build/**")` — was wrong: Ant-style
// patterns on a `SourceTask` are matched against paths RELATIVE to each source
// root, so the glob also matched
// `…/src/commonMain/kotlin/com/parsleyj/vektor/build/`, the package directory of
// the vektor-build DSL. Those six files therefore never reached the gate at all
// (issue #307). The exclusion is anchored on the absolute build-output
// directories instead, so it cannot alias a source package named `build`.
// The prefixes are captured in a local so the Spec closes over plain strings
// only (a capture of the script/Project would break the configuration cache).
val gradleBuildOutputFilter: Spec<FileTreeElement> =
    run {
        val buildOutputPrefixes: Set<String> =
            allprojects.mapTo(mutableSetOf()) {
                it.layout.buildDirectory
                    .get()
                    .asFile.absolutePath + File.separator
            }
        Spec { element ->
            buildOutputPrefixes.any { prefix -> element.file.absolutePath.startsWith(prefix) }
        }
    }

tasks.withType<DetektCreateBaselineTask>().configureEach {
    exclude(gradleBuildOutputFilter)
}

tasks.withType<Detekt>().configureEach {
    exclude(gradleBuildOutputFilter)
    // detekt 2.0 renamed the report set: `xml` → `checkstyle`, `md` → `markdown`,
    // and dropped `txt` entirely. HTML stays the only one we emit.
    reports {
        html.required.set(true)
        checkstyle.required.set(false)
        sarif.required.set(false)
        markdown.required.set(false)
    }
}

// ---- binary-compatibility validator (public ABI dumps) ---------------------
// `explicitApi()` (build-logic convention plugin) makes the API surface
// explicit in the SOURCE; this makes it explicit in the DIFF. Every validated
// module carries a committed `api/<module>.api` (JVM ABI) and
// `api/<module>.klib.api` (the Kotlin/Native + JS/Wasm klib surface); `apiCheck`
// fails when the compiled surface drifts from the dump, so adding or removing a
// public declaration shows up as reviewable lines instead of passing silently.
// Regenerate with `./gradlew apiDump` and commit the result.
//
// Scope is the five library modules. `:vektor-samples` (demo gallery) and
// `:vektor-test-support` (test-only tooling) are not published, and the app
// modules + `:vektor-conformance` are not libraries at all, so none of them
// carries a dump. `explicitApi()` is NOT scoped this way — the compiler gate
// applies to every module using the `convention.kmp-library` plugin; only the
// ABI dump is publication-scoped.
val apiValidatedModules =
    setOf(
        "vektor-core",
        "vektor-build",
        "vektor-parser",
        "vektor-render",
        "vektor-compose",
    )

apiValidation {
    ignoredProjects += subprojects.map { it.name } - apiValidatedModules

    // Shared between the modules only, so it is no part of the checked surface.
    nonPublicMarkers += "com.parsleyj.vektor.core.InternalVektorApi"

    // klib (Kotlin/Native + JS/Wasm) ABI validation is still marked
    // experimental upstream, but it is the only way a KMP library's non-JVM
    // surface gets gated at all — without it the iOS/JS/Wasm ABI is unchecked.
    // It cross-compiles every declared target, so the dump is host-independent.
    @OptIn(kotlinx.validation.ExperimentalBCVApi::class)
    klib {
        enabled = true
    }
}

// `./gradlew check` (run across all projects) now also enforces the root-level
// formatting + KDoc gates and the public-ABI dumps. The BCV plugin already
// wires each module's `apiCheck` into that module's own `check`; the explicit
// dependency here additionally makes the ROOT `check` (`./gradlew :check`)
// cover them, so no invocation of `check` can skip the API gate.
//
// The same applies to the Analysis-API detekt gate (issue #322): the convention
// plugin hangs each module's full-mode `detektMain<Target>` tasks off that
// module's own NO-SOURCE `detekt` task, which the detekt plugin already wires
// into the module's `check`. Depending on those here extends the same guarantee
// to `./gradlew :check`. The module list is the same derived one the KDoc gate
// uses, resolved late enough for every subproject to have been evaluated.
tasks.named("check") {
    dependsOn("spotlessCheck", tasks.withType<Detekt>())
    dependsOn(":vektor-konsist:check")
    dependsOn(apiValidatedModules.map { ":$it:apiCheck" })
    dependsOn(
        provider {
            subprojects
                .filter { it.plugins.hasPlugin("convention.kmp-library") }
                .map { "${it.path}:detekt" }
        },
    )
}
