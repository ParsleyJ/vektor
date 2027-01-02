// Build-time only: the KSP processor that generates the build DSL twins.
// Never published; :vektor-build consumes it through `ksp(...)` with the
// coordinates below, substituted by the top-level includeBuild("build-logic")
// in the root settings.
plugins {
    // No version on purpose: the root project's `kotlin-dsl` plugin already loads
    // `org.jetbrains.kotlin.jvm` (Gradle's embedded Kotlin) into this build's classpath,
    // and requesting a catalog version fails Gradle's compatibility check against that
    // unknown version. The processor is build-time only, so the embedded Kotlin is fine.
    id("org.jetbrains.kotlin.jvm")
}

group = "com.parsleyj.vektor.buildlogic"
version = "1.0.0"

dependencies {
    implementation(libs.ksp.api)
}
