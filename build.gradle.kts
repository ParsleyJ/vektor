import io.gitlab.arturbosch.detekt.Detekt
import io.gitlab.arturbosch.detekt.DetektCreateBaselineTask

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

spotless {
    kotlin {
        target("**/*.kt")
        targetExclude("**/build/**")
        ktlint(libs.versions.ktlint.get()).editorConfigOverride(ktlintOverrides)
    }
    kotlinGradle {
        target("**/*.gradle.kts")
        targetExclude("**/build/**")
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
val kdocGateMainSourceDirs =
    listOf("vektor-core", "vektor-build", "vektor-parser", "vektor-render", "vektor-compose", "vektor-samples")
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
    baseline = file("config/detekt/baseline.xml")
}

tasks.withType<DetektCreateBaselineTask>().configureEach {
    exclude("**/build/**")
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
