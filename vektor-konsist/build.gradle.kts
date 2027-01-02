plugins {
    alias(libs.plugins.knotary.lint)
    alias(libs.plugins.kotlinJvm)
}

kotlin {
    jvmToolchain(17)
}

tasks.named<JavaExec>("detektRules") {
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) })
}

dependencies {
    testImplementation(libs.kotlin.testJunit)
    testImplementation(libs.konsist)
    testImplementation(libs.kotlin.compilerEmbeddable)
}

val productionModules =
    listOf("vektor-core", "vektor-render", "vektor-compose", "vektor-conformance") +
        listOf(
            "core-document",
            "core-scene",
            "infra-draw",
            "shared-parse",
            "shared-parse/in-facade",
            "shared-parse/domain",
            "shared-project",
            "shared-project/in-facade",
            "shared-project/domain",
            "feature-parse",
            "feature-parse/in-facade",
            "lib-parse",
            "lib-build",
            "feature-build",
            "feature-build/in-dsl",
            "lib-write",
            "feature-write",
            "feature-write/in-facade",
            "feature-write/domain",
        )
val consumerModules =
    listOf("verification/consumers/jvm-kotlin", "verification/consumers/replay", "verification/consumers/perf")
val scannedModules =
    listOf(
        "core-document",
        "core-scene",
        "infra-draw",
        "shared-parse",
        "shared-parse/in-facade",
        "shared-parse/domain",
        "shared-project",
        "shared-project/in-facade",
        "shared-project/domain",
        "feature-parse",
        "feature-parse/in-facade",
        "lib-parse",
        "feature-build",
        "feature-build/in-dsl",
        "feature-write",
        "feature-write/in-facade",
        "feature-write/domain",
        "lib-build",
        "lib-write",
        "vektor-core",
        "vektor-render",
        "vektor-compose",
        "vektor-conformance",
    ) +
        listOf("vektor-konsist", "vektor-test-support", "vektor-samples", "androidApp", "desktopApp", "webApp") +
        consumerModules
val sourceSets = listOf("main", "*Main", "test", "*Test", "testFixtures")
val repo = rootProject.layout.projectDirectory
val baselineDirectory = repo.dir("config/konsist")
val updateBaselines = providers.gradleProperty("updateKonsistBaselines").isPresent

tasks.test {
    workingDir = repo.asFile
    systemProperty("konsist.modules", scannedModules.joinToString(","))
    systemProperty("konsist.productionModules", productionModules.joinToString(","))
    systemProperty("konsist.update", updateBaselines)
    inputs
        .files(
            scannedModules.map {
                repo
                    .dir(
                        "$it/src",
                    ).asFileTree
                    .matching { include(sourceSets.map { "$it/**/*.kt" }) }
            },
        ).withPathSensitivity(PathSensitivity.RELATIVE)
    // The final gate treats modules with an API dump as the libraries to check, so a new or removed dump re-runs it.
    inputs
        .files(scannedModules.map { repo.dir("$it/api").asFileTree.matching { include("*.api", "*.klib.api") } })
        .withPathSensitivity(PathSensitivity.RELATIVE)
    // Which top-level modules are libraries (an api/ directory plus a build script) also decides the final
    // gate's verdict, including for modules missing from scannedModules, so it is an input in its own right.
    inputs.property(
        "libraryModules",
        provider {
            repo.asFile
                .listFiles()
                .orEmpty()
                .filter { it.resolve("api").isDirectory && it.resolve("build.gradle.kts").isFile }
                .map { it.name }
                .sorted()
        },
    )
    inputs
        .files(
            baselineDirectory.asFileTree.matching { include("K-*.txt") },
        ).withPathSensitivity(PathSensitivity.RELATIVE)
    // K-20 reads the edge manifest and the scanned build scripts, which declare module and friend edges.
    inputs.files(baselineDirectory.file("edges.tsv")).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.files(scannedModules.map { repo.file("$it/build.gradle.kts") }).withPathSensitivity(PathSensitivity.RELATIVE)
    if (updateBaselines) {
        doNotTrackState("Regeneration writes baseline files in the checkout")
    }
}
