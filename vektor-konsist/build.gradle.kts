plugins {
    alias(libs.plugins.kotlinJvm)
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    testImplementation(libs.kotlin.testJunit)
    testImplementation(libs.konsist)
    testImplementation(libs.kotlin.compilerEmbeddable)
}

val productionModules =
    listOf("core", "build", "build-ksp", "parser", "render", "compose", "conformance")
        .map { "vektor-$it" }
val consumerModules =
    listOf("verification/consumers/jvm-kotlin", "verification/consumers/replay", "verification/consumers/perf")
val scannedModules =
    productionModules + listOf("vektor-konsist", "vektor-test-support", "vektor-samples", "androidApp", "desktopApp", "webApp") +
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
        .files(scannedModules.map { repo.dir("$it/src").asFileTree.matching { include(sourceSets.map { "$it/**/*.kt" }) } })
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.files(baselineDirectory.asFileTree.matching { include("K-*.txt") }).withPathSensitivity(PathSensitivity.RELATIVE)
    // K-20 reads the edge manifest and the scanned build scripts, which declare module and friend edges.
    inputs.files(baselineDirectory.file("edges.tsv")).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.files(scannedModules.map { repo.file("$it/build.gradle.kts") }).withPathSensitivity(PathSensitivity.RELATIVE)
    if (updateBaselines) {
        doNotTrackState("Regeneration writes baseline files in the checkout")
    }
}
