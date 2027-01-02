import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication
import org.jetbrains.kotlin.gradle.plugin.mpp.Framework

plugins {
    id("convention.kmp-library")
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

kotlin {
    // What the modules share among themselves (`@InternalVektorApi`).
    compilerOptions {
        optIn.add("com.parsleyj.vektor.document.InternalVektorApi")
    }

    // baseName for the iOS frameworks (per-module artifact name).
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.withType<Framework>().configureEach { baseName = "VektorCompose" }
    }
    androidLibrary {
        namespace = "com.parsleyj.vektor.lib.compose"
    }

    sourceSets {
        commonMain.dependencies {
            api(projects.featureDisplay)
            api(libs.compose.runtime)
            api(libs.compose.ui)
        }
    }
}

// Library-mode publishes every module behind a lib; this facade is the consumer artifact `vektor-compose`.
plugins.withId("maven-publish") {
    extensions.configure<PublishingExtension> {
        publications.withType<MavenPublication>().configureEach {
            artifactId = artifactId.replaceFirst(oldValue = "lib-compose", newValue = "vektor-compose")
        }
    }
}
