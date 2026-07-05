// vektor-conformance is JVM-only test tooling, not a shippable multiplatform
// library: it reads the requirement catalog + test sources off disk (java.io.File,
// MessageDigest) and hosts the traceability checker. A plain kotlin("jvm") module
// keeps it out of the Android/iOS/JS/Wasm compilation the KMP convention plugin
// would otherwise pull in for code that never ships to those targets.
plugins {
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

tasks.withType<Test>().configureEach {
    useJUnit()
}
