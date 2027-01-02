import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication
import org.jetbrains.kotlin.gradle.plugin.mpp.Framework

plugins {
    id("convention.kmp-library")
}

kotlin {
    // What the modules share among themselves (`@InternalVektorApi`).
    compilerOptions {
        optIn.add("com.parsleyj.vektor.document.InternalVektorApi")
    }

    // baseName for the iOS frameworks (per-module artifact name).
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.withType<Framework>().configureEach { baseName = "VektorFeatureDisplay" }
    }
    androidLibrary {
        namespace = "com.parsleyj.vektor.feature.display"
    }

    sourceSets {
        commonMain.dependencies {
            api(projects.featureDisplay.inPresentation)
            implementation(projects.featureDisplay.domain)
            implementation(projects.featureDisplay.outRender)
            implementation(projects.coreDocument)
            implementation(projects.coreScene)
            implementation(projects.sharedRender)
            implementation(projects.sharedProject)
            implementation(projects.infraDraw)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.collectionsImmutable)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutinesTest)
            // Shared cross-module test helpers (TestColors, fixture DSL).
            implementation(projects.vektorTestSupport)
        }
    }
}

// Library-mode publishes every module behind a lib; this module keeps the `vektor-` artifact prefix.
plugins.withId("maven-publish") {
    extensions.configure<PublishingExtension> {
        publications.withType<MavenPublication>().configureEach {
            groupId = "com.parsleyj"
            artifactId = artifactId.replaceFirst(oldValue = "feature-display", newValue = "vektor-feature-display")
        }
    }
}
