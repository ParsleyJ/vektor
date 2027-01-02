import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication
import org.jetbrains.kotlin.gradle.plugin.mpp.Framework

plugins {
    id("convention.kmp-library")
    // Test mocks for constructor-injected collaborators (ADR-0030).
    alias(libs.plugins.mokkery)
}

kotlin {
    // baseName for the iOS frameworks (per-module artifact name).
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.withType<Framework>().configureEach { baseName = "VektorFeatureParse" }
    }
    androidLibrary {
        namespace = "com.parsleyj.vektor.parse"
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":feature-parse:in-facade"))
            implementation(projects.sharedParse)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutinesTest)
            // Shared cross-module test helpers (TestColors, fixture DSL).
            implementation(projects.vektorTestSupport)
            implementation(projects.vektorCore)
            implementation(projects.sharedProject)
        }
    }
}

// Library-mode publishes every module behind a lib; this module keeps the `vektor-` artifact prefix.
plugins.withId("maven-publish") {
    extensions.configure<PublishingExtension> {
        publications.withType<MavenPublication>().configureEach {
            artifactId = artifactId.replaceFirst(oldValue = "feature-parse", newValue = "vektor-feature-parse")
        }
    }
}
