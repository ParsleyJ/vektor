import dev.detekt.gradle.Detekt
import dev.detekt.gradle.DetektCreateBaselineTask
import org.gradle.api.file.FileTreeElement
import org.gradle.api.specs.Spec
import java.io.File
import knotary.buildlogic.KnotaryMode
import knotary.buildlogic.SupermoduleTier
import kotlinx.validation.ApiValidationExtension
import kotlinx.validation.ExperimentalBCVApi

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
    alias(libs.plugins.binaryCompatibilityValidator) apply false
    alias(libs.plugins.knotary.graph)
}

knotary {
    mode(KnotaryMode.LIBRARY)
    artifactPrefix("vektor-")
    module(":test-clock") { tier(SupermoduleTier.TESTING); packageName("knotary.testclock") }
    module(":core-document") { tier(SupermoduleTier.CORE); packageName("com.parsleyj.vektor.document") }
    module(":core-scene") { tier(SupermoduleTier.CORE); packageName("com.parsleyj.vektor.scene") }
    module(":infra-draw") { tier(SupermoduleTier.INFRA); uiKit() }
    module(":shared-parse") { tier(SupermoduleTier.SHARED) }
    module(":shared-project") { tier(SupermoduleTier.SHARED) }
    module(":shared-render") { tier(SupermoduleTier.SHARED) }
    module(":feature-parse") { tier(SupermoduleTier.FEATURE); packageName("com.parsleyj.vektor.parse") }
    module(":feature-parse:in-facade") { packageName("com.parsleyj.vektor.parse") }
    module(":lib-parse") { tier(SupermoduleTier.LIB); packageName("com.parsleyj.vektor.parse"); artifactName("parse") }
    module(":lib-build") { packageName("com.parsleyj.vektor.build"); artifactName("build") }
    module(":feature-build") { tier(SupermoduleTier.FEATURE); packageName("com.parsleyj.vektor.build") }
    module(":feature-build:in-dsl") { packageName("com.parsleyj.vektor.build") }
    module(":lib-write") { packageName("com.parsleyj.vektor.write"); artifactName("write") }
    module(":feature-write") { tier(SupermoduleTier.FEATURE); packageName("com.parsleyj.vektor.write") }
    module(":feature-write:in-facade") { packageName("com.parsleyj.vektor.write") }
    module(":feature-rasterize") { tier(SupermoduleTier.FEATURE); packageName("com.parsleyj.vektor.raster") }
    module(":feature-rasterize:in-facade") { packageName("com.parsleyj.vektor.raster") }
    module(":lib-raster") { tier(SupermoduleTier.LIB); packageName("com.parsleyj.vektor.raster"); artifactName("raster") }
    module(":feature-display") { tier(SupermoduleTier.FEATURE); packageName("com.parsleyj.vektor.compose") }
    module(":feature-display:in-presentation") { packageName("com.parsleyj.vektor.compose") }
    module(":lib-compose") { tier(SupermoduleTier.LIB); packageName("com.parsleyj.vektor.compose"); artifactName("compose") }
    module(":vektor-build-ksp") { tier(SupermoduleTier.VERIFICATION) }
    module(":vektor-conformance") { tier(SupermoduleTier.VERIFICATION) }
    module(":vektor-konsist") { tier(SupermoduleTier.VERIFICATION) }
    module(":vektor-test-support") { tier(SupermoduleTier.TESTING) }
    module(":vektor-samples") { tier(SupermoduleTier.SAMPLE) }
    module(":androidApp") { tier(SupermoduleTier.SAMPLE) }
    module(":desktopApp") { tier(SupermoduleTier.SAMPLE) }
    module(":webApp") { tier(SupermoduleTier.SAMPLE) }
}

// ---- group + version -------------------------------------
// Publishing destination is deliberately undecided/unwired; this only stamps
// coordinates onto built artifacts. Nothing is published from this build.
allprojects {
    group = "com.parsleyj"
    version = "0.0.0-SNAPSHOT"
}

// Composite consumers need distinct local JAR filenames for same-named child projects.
subprojects {
    if (path.count { it == ':' } > 1) {
        plugins.withId("base") {
            extensions.configure<org.gradle.api.plugins.BasePluginExtension> {
                archivesName.set(project.path.removePrefix(":").replace(':', '-'))
            }
        }
    }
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
// Two focused gates (config/detekt/kdoc.yml): the `comments`
// UndocumentedPublic* rules (public-API KDoc) and the `complexity` size rules.
// Existing size violations are grandfathered in config/detekt/kdoc-baseline.xml —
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
    config.setFrom(files("config/detekt/kdoc.yml"))
    source.setFrom(kdocGateMainSourceDirs)
    baseline = file("config/detekt/kdoc-baseline.xml")
}

// Detekt must never analyse Gradle build OUTPUT (generated + compiled sources).
// The obvious spelling of that — `exclude("**/build/**")` — was wrong: Ant-style
// patterns on a `SourceTask` are matched against paths RELATIVE to each source
// root, so the glob also matched
// `…/src/commonMain/kotlin/com/parsleyj/vektor/build/`, the package directory of
// the build DSL. Those six files therefore never reached the gate at all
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
// Scope is decided by module path, never by `project.name`: a `lib-*` root, a
// `core-*` module, a `feature-*` root or one of its `:in-*` submodules is public
// API. Everything else behind a lib (such as `:shared-parse` and its `:in-facade`)
// is internal and keeps no dump or check, even when it shares a name with a public
// module. The legacy top-level modules keep their dumps until their slices move them.
// `:vektor-samples` (demo gallery) and `:vektor-test-support` (test-only tooling)
// are not published, and the app modules + `:vektor-conformance` are not libraries
// at all, so none of them carries a dump. `explicitApi()` is NOT scoped this way —
// the compiler gate applies to every module using the `convention.kmp-library`
// plugin; only the ABI dump is publication-scoped.
val legacyPublicModules: Set<String> = emptySet()

fun isPublicApiModule(path: String): Boolean {
    val segments = path.removePrefix(prefix = ":").split(":")
    val top = segments.first()
    val child = segments.getOrNull(index = 1)
    return legacyPublicModules.contains(path) ||
        top.startsWith(prefix = "core-") ||
        top.startsWith(prefix = "lib-") ||
        (top.startsWith(prefix = "feature-") && (child == null || child.startsWith(prefix = "in-")))
}

val apiValidatedModules: List<String> =
    subprojects
        .filter { isPublicApiModule(path = it.path) }
        .map { it.path }

// The validator is applied per public supermodule, not to the whole build: its
// own filter is by `project.name`, which collides once two supermodules both have
// an `:in-facade`. Each public supermodule configures itself and its descendants;
// internal descendants are excluded by path.
subprojects
    .filter { it.parent == rootProject && isPublicApiModule(path = it.path) }
    .forEach { publicRoot ->
        publicRoot.pluginManager.apply("org.jetbrains.kotlinx.binary-compatibility-validator")
        publicRoot.extensions.configure<ApiValidationExtension> {
            ignoredProjects.addAll(
                publicRoot.subprojects.filterNot { isPublicApiModule(path = it.path) }.map { it.name },
            )
            // Shared between the modules only, so it is no part of the checked surface.
            nonPublicMarkers.add("com.parsleyj.vektor.document.InternalVektorApi")
            // klib (Kotlin/Native + JS/Wasm) ABI validation is still marked
            // experimental upstream, but it is the only way a KMP library's non-JVM
            // surface gets gated at all — without it the iOS/JS/Wasm ABI is unchecked.
            // It cross-compiles every declared target, so the dump is host-independent.
            @OptIn(ExperimentalBCVApi::class)
            klib {
                enabled = true
            }
        }
    }

// `./gradlew check` (run across all projects) now also enforces the root-level
// formatting + KDoc gates and the public-ABI dumps. The BCV plugin already
// wires each module's `apiCheck` into that module's own `check`; the explicit
// dependency here additionally makes the ROOT `check` (`./gradlew :check`)
// cover them, so no invocation of `check` can skip the API gate.

tasks.named("check") {
    dependsOn("spotlessCheck", tasks.withType<Detekt>())
    dependsOn(":vektor-konsist:check")
    dependsOn(apiValidatedModules.map { "$it:apiCheck" })
}

tasks.named("gate") { dependsOn(tasks.withType<Detekt>()) }
