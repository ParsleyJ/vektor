// Build-time only: the KSP processor that generates the build DSL twins
// (issue #279). Never shipped; consumed via `ksp(...)` by :vektor-build.
plugins {
    alias(libs.plugins.kotlinJvm)
}

dependencies {
    implementation(libs.ksp.api)
}
