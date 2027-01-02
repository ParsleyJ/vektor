import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication
import org.jetbrains.kotlin.gradle.plugin.mpp.Framework

plugins {
    id("convention.kmp-library")
}

// Unique internal Gradle identity for this nested module; it is published under `com.parsleyj`.
group = "com.parsleyj.feature-parse"
tasks.withType<org.gradle.api.tasks.bundling.Jar>().configureEach {
    archiveBaseName.set("vektor-feature-parse-in-facade")
}

kotlin {
    // baseName for the iOS frameworks (per-module artifact name).
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.withType<Framework>().configureEach { baseName = "VektorFeatureParseInFacade" }
    }
    androidLibrary {
        namespace = "com.parsleyj.vektor.parse.inbound.facade"
    }

    sourceSets {
        commonMain.dependencies {
            api(projects.coreDocument)
        }
    }
}

// Library-mode publishes every module behind a lib; this module keeps the `vektor-` artifact prefix.
plugins.withId("maven-publish") {
    extensions.configure<PublishingExtension> {
        publications.withType<MavenPublication>().configureEach {
            groupId = "com.parsleyj"
            artifactId = artifactId.replaceFirst(oldValue = "in-facade", newValue = "vektor-feature-parse-in-facade")
        }
    }
}
