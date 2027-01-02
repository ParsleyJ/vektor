import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication
import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi
import org.jetbrains.kotlin.gradle.plugin.mpp.Framework

plugins {
    id("convention.kmp-library")
}

// Unique internal Gradle identity for this nested module; it is published under `com.parsleyj`.
group = "com.parsleyj.feature-rasterize"
tasks.withType<org.gradle.api.tasks.bundling.Jar>().configureEach {
    archiveBaseName.set("vektor-feature-rasterize-out-render")
}

kotlin {
    // What the modules share among themselves (`@InternalVektorApi`).
    compilerOptions {
        optIn.add("com.parsleyj.vektor.document.InternalVektorApi")
    }

    // baseName for the iOS frameworks (per-module artifact name).
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.withType<Framework>().configureEach { baseName = "VektorFeatureRasterizeOutRender" }
    }
    androidLibrary {
        namespace = "com.parsleyj.vektor.feature.rasterize.outbound.render"
    }

    // `skikoMain` is a custom intermediate source set shared by every
    // Skiko-backed target (JVM, iOS, JS, WASM). It houses the Skiko PNG
    // encoder `actual` so it is not duplicated four times. Android is the
    // only target outside this group — it has its own native-Bitmap
    // `actual` under androidMain.
    @OptIn(ExperimentalKotlinGradlePluginApi::class)
    applyDefaultHierarchyTemplate {
        common {
            group("skiko") {
                withJvm()
                withJs()
                withWasmJs()
                withIos()
            }
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(projects.coreDocument)
            implementation(projects.coreScene)
            implementation(projects.sharedProject)
            implementation(projects.sharedRender)
            implementation(projects.sharedParse)
            implementation(projects.infraDraw)
            implementation(libs.compose.uiGraphics)
            implementation(libs.compose.uiText)
            implementation(libs.compose.uiUnit)
            implementation(libs.kotlinx.coroutines.core)
        }
    }
}

// Library-mode publishes every module behind a lib with the `-internal` suffix added by the convention.
plugins.withId("maven-publish") {
    extensions.configure<PublishingExtension> {
        publications.withType<MavenPublication>().configureEach {
            groupId = "com.parsleyj"
            artifactId = artifactId.replaceFirst(oldValue = "out-render", newValue = "vektor-feature-rasterize-out-render")
        }
    }
}
