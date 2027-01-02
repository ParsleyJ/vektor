import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication
import org.jetbrains.kotlin.gradle.plugin.mpp.Framework

plugins {
    id("convention.kmp-library")
}

kotlin {
    // baseName for the iOS frameworks (per-module artifact name).
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.withType<Framework>().configureEach { baseName = "VektorSharedParse" }
    }
    androidLibrary {
        namespace = "com.parsleyj.vektor.shared.parse"
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":shared-parse:in-facade"))
            implementation(project(":shared-parse:domain"))
        }
    }
}

// Library-mode publishes every module behind a lib; this module keeps the `vektor-` artifact prefix.
plugins.withId("maven-publish") {
    extensions.configure<PublishingExtension> {
        publications.withType<MavenPublication>().configureEach {
            artifactId = artifactId.replaceFirst(oldValue = "shared-parse", newValue = "vektor-shared-parse")
        }
    }
}
