plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.knotary.lint)
}

kotlin {
    jvmToolchain(21)
}

tasks.named("gate") {
    dependsOn("compileKotlin")
}
