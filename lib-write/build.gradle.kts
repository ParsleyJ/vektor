import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication
import org.jetbrains.kotlin.gradle.plugin.mpp.Framework

plugins {
    id("convention.kmp-library")
}

kotlin {
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.withType<Framework>().configureEach { baseName = "VektorLibWrite" }
    }
    androidLibrary {
        namespace = "com.parsleyj.vektor.lib.write"
    }

    sourceSets {
        commonMain.dependencies {
            api(projects.featureWrite)
        }
    }
}

// Library-mode publishes every module behind a lib; this module keeps the consumer artifact name.
plugins.withId("maven-publish") {
    extensions.configure<PublishingExtension> {
        publications.withType<MavenPublication>().configureEach {
            artifactId = artifactId.replaceFirst(oldValue = "lib-write", newValue = "vektor-write")
        }
    }
}
