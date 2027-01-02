// Build-time only: the KSP processor that generates the build DSL twins.
// Never published; :vektor-build consumes it through `ksp(...)` with the
// coordinates below, substituted by the top-level includeBuild("build-logic")
// in the root settings.
plugins {
    id("org.jetbrains.kotlin.jvm")
    id("knotary.lint")
}

group = "com.parsleyj.vektor.buildlogic"
version = "1.0.0"

dependencies {
    implementation(libs.ksp.api)
}
