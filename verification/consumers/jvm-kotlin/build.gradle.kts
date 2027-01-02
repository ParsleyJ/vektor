plugins {
    alias(libs.plugins.kotlinJvm)
    application
}

val vektorVersion: String = "0.0.0-SNAPSHOT"

// Skia natives for headless rasterization on this host.
val hostOs: String = System.getProperty("os.name").lowercase()
val hostArch: String = if (System.getProperty("os.arch") in setOf("aarch64", "arm64")) "arm64" else "x64"
val skikoHost: String =
    when {
        hostOs.contains("mac") -> "macos-$hostArch"
        hostOs.contains("windows") -> "windows-$hostArch"
        else -> "linux-$hostArch"
    }

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation("com.parsleyj:vektor-feature-display:$vektorVersion")
    implementation("com.parsleyj:vektor-feature-display-domain-internal:$vektorVersion")
    implementation("com.parsleyj:vektor-raster:$vektorVersion")
    implementation("com.parsleyj:vektor-parse:$vektorVersion")
    implementation("com.parsleyj:vektor-build:$vektorVersion")
    implementation("com.parsleyj:vektor-shared-project-internal:$vektorVersion")
    implementation("com.parsleyj:vektor-write:$vektorVersion")
    implementation(libs.kotlinx.coroutines.core)
    runtimeOnly("org.jetbrains.compose.desktop:desktop-jvm-$skikoHost:${libs.versions.composeMultiplatform.get()}")
    testImplementation(libs.kotlin.testJunit)
}

application {
    mainClass = "com.parsleyj.vektor.consumer.MainKt"
}
