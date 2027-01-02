import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication
import org.jetbrains.kotlin.gradle.plugin.mpp.Framework

plugins {
    id("convention.kmp-library")
}

// Unique internal Gradle identity for this nested module; it is published under `com.parsleyj`.
group = "com.parsleyj.feature-rasterize"
tasks.withType<org.gradle.api.tasks.bundling.Jar>().configureEach {
    archiveBaseName.set("vektor-feature-rasterize-in-presentation")
}

kotlin {
    // What the modules share among themselves (`@InternalVektorApi`).
    compilerOptions {
        optIn.add("com.parsleyj.vektor.document.InternalVektorApi")
    }

    // baseName for the iOS frameworks (per-module artifact name).
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.withType<Framework>().configureEach { baseName = "VektorFeatureRasterizeInPresentation" }
    }
    androidLibrary {
        namespace = "com.parsleyj.vektor.raster.inbound.presentation"
    }

    sourceSets {
        commonMain.dependencies {
            api(projects.coreDocument)
            api(projects.coreScene)
            api(libs.compose.uiGraphics)
            api(libs.compose.uiText)
            api(libs.compose.uiUnit)
            implementation(projects.infraDraw)
            implementation(libs.kotlinx.coroutines.core)
        }
    }
}

// Library-mode publishes every module behind a lib; this module keeps the `vektor-` artifact prefix.
plugins.withId("maven-publish") {
    extensions.configure<PublishingExtension> {
        publications.withType<MavenPublication>().configureEach {
            groupId = "com.parsleyj"
            artifactId = artifactId.replaceFirst(oldValue = "in-presentation", newValue = "vektor-feature-rasterize-in-presentation")
        }
    }
}
