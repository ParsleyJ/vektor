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

val libraryModules =
    listOf("core", "build", "build-ksp", "parser", "render", "compose", "conformance")
        .map { "vektor-$it" }
val repo = rootProject.layout.projectDirectory
val baselineDirectory = repo.dir("config/konsist")
val updateBaselines = providers.gradleProperty("updateKonsistBaselines").isPresent

tasks.test {
    workingDir = repo.asFile
    systemProperty("konsist.modules", libraryModules.joinToString(","))
    systemProperty("konsist.update", updateBaselines)
    inputs
        .files(libraryModules.map { repo.dir("$it/src").asFileTree.matching { include("*Main/**/*.kt", "main/**/*.kt") } })
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.files(baselineDirectory.asFileTree.matching { include("K-*.txt") }).withPathSensitivity(PathSensitivity.RELATIVE)
    if (updateBaselines) {
        doNotTrackState("Regeneration writes baseline files in the checkout")
    }
}
