import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication
import org.jetbrains.kotlin.gradle.plugin.mpp.Framework

plugins {
    id("convention.kmp-library")
}

kotlin {
    // baseName for the iOS frameworks (per-module artifact name).
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.withType<Framework>().configureEach { baseName = "VektorParse" }
    }
    androidLibrary {
        namespace = "com.parsleyj.vektor.lib.parse"
    }

    sourceSets {
        commonMain.dependencies {
            api(projects.featureParse)
        }
    }
}

// Library-mode publishes every module behind a lib; this facade is the consumer artifact `vektor-parse`.
plugins.withId("maven-publish") {
    extensions.configure<PublishingExtension> {
        publications.withType<MavenPublication>().configureEach {
            artifactId = artifactId.replaceFirst(oldValue = "lib-parse", newValue = "vektor-parse")
        }
    }
}
