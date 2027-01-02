plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.knotary.lint)
}

dependencies {
    implementation(libs.koin.core)
}

kotlin {
    jvmToolchain(21)
}

tasks.named("gate") {
    dependsOn("compileKotlin")
}
