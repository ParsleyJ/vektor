import io.gitlab.arturbosch.detekt.Detekt

plugins {
    // this is necessary to avoid the plugins to be loaded multiple times
    // in each subproject's classloader
    alias(libs.plugins.androidApplication) apply false
    alias(libs.plugins.androidMultiplatformLibrary) apply false
    alias(libs.plugins.composeMultiplatform) apply false
    alias(libs.plugins.composeCompiler) apply false
    alias(libs.plugins.kotlinJvm) apply false
    alias(libs.plugins.kotlinMultiplatform) apply false

    // Quality gates. Applied to the root project only; they scan the whole
    // tree so `./gradlew check` enforces formatting + the public-API KDoc gate.
    base
    alias(libs.plugins.spotless)
    alias(libs.plugins.detekt)
}

// ---- group + version (issue 18 v1.0.0) -------------------------------------
// Publishing destination is deliberately undecided/unwired; this only stamps
// coordinates onto built artifacts. Nothing is published from this build.
allprojects {
    group = "com.parsleyj"
    version = "1.0.0"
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

spotless {
    kotlin {
        target("**/*.kt")
        // poc-archive is deleted in this same change; don't reformat it.
        targetExclude("**/build/**", "vektor-core-poc-archive/**")
        ktlint(libs.versions.ktlint.get()).editorConfigOverride(ktlintOverrides)
    }
    kotlinGradle {
        target("**/*.gradle.kts")
        targetExclude("**/build/**")
        ktlint(libs.versions.ktlint.get()).editorConfigOverride(ktlintOverrides)
    }
}

// ---- detekt (public-API KDoc gate) -----------------------------------------
// A focused gate: the config (config/detekt/detekt.yml) activates ONLY the
// `comments` UndocumentedPublic* rules — this is not a full lint adoption.
// Scope is the *Main source sets of the library + samples modules ONLY: test
// functions are public-by-default but never need KDoc, so test source sets are
// excluded by selecting the `*Main` directories explicitly (a `*Main` include
// glob on the Detekt task did not reliably exclude them).
val kdocGateMainSourceDirs =
    listOf("vektor-core", "vektor-parser", "vektor-render", "vektor-compose", "vektor-samples")
        .flatMap { module ->
            file("$module/src")
                .listFiles()
                ?.toList()
                .orEmpty()
                .filter { it.isDirectory && it.name.endsWith("Main") }
        }

detekt {
    buildUponDefaultConfig = false
    config.setFrom(files("config/detekt/detekt.yml"))
    source.setFrom(kdocGateMainSourceDirs)
}

tasks.withType<Detekt>().configureEach {
    exclude("**/build/**")
    reports {
        html.required.set(true)
        xml.required.set(false)
        txt.required.set(false)
        sarif.required.set(false)
        md.required.set(false)
    }
}

// `./gradlew check` (run across all projects) now also enforces the root-level
// formatting + KDoc gates.
tasks.named("check") {
    dependsOn("spotlessCheck", tasks.withType<Detekt>())
}
