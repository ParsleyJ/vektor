// vektor-conformance is JVM-only test tooling, not a shippable multiplatform
// library: it reads the requirement catalog + test sources off disk (java.io.File,
// MessageDigest) and hosts the traceability checker. A plain kotlin("jvm") module
// keeps it out of the Android/iOS/JS/Wasm compilation the KMP convention plugin
// would otherwise pull in for code that never ships to those targets.
plugins {
    alias(libs.plugins.knotary.lint)
    alias(libs.plugins.kotlinJvm)
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    // Same TOML parser the resvg pixel suite uses for expected.toml, so the
    // requirement catalog is read with the identical ktoml tree walk.
    implementation(libs.ktoml.core)
    testImplementation(libs.kotlin.testJunit)
}

val repo = rootProject.layout.projectDirectory

tasks.withType<Test>().configureEach {
    useJUnit()
    // The traceability test reads the catalog and the test sources off disk. These patterns mirror loadCatalog()
    // and scanMarkers(): like the scanner, they start at the repository root and name no module.
    inputs
        .files(
            repo.dir("docs/conformance/svg11").asFileTree.matching {
                include("*.toml")
                exclude("_*")
            },
        ).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs
        .files(
            repo.asFileTree.matching {
                include("**/src/*Test/**/*.kt", "**/src/*test/**/*.kt")
                exclude(listOf("build", ".git", ".gradle", ".idea", "node_modules").map { "**/$it/**" })
            },
        ).withPathSensitivity(PathSensitivity.RELATIVE)
}
