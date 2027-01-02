plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.knotary.lint)
}

dependencies {
    implementation(libs.kotlinx.coroutines.core)
    testImplementation(kotlin("test"))
}

kotlin {
    jvmToolchain(21)
}

tasks.test {
    useJUnitPlatform()
}

tasks.named("gate") {
    dependsOn("compileKotlin", "test")
}
