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
    implementation("com.parsleyj:vektor-render:$vektorVersion")
    implementation("com.parsleyj:vektor-build:$vektorVersion")
    implementation(libs.kotlinx.coroutinesCore)
    // PreparedSvg.drawCanvasTree names TextMeasurer, but vektor-render keeps
    // ui-text off its API configuration, so a caller declares it.
    implementation(libs.compose.uiText)
    runtimeOnly("org.jetbrains.compose.desktop:desktop-jvm-$skikoHost:${libs.versions.composeMultiplatform.get()}")
    testImplementation(libs.kotlin.testJunit)
}

application {
    mainClass = "com.parsleyj.vektor.consumer.MainKt"
}
