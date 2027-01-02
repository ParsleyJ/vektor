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
        it.binaries.withType<Framework>().configureEach { baseName = "VektorRaster" }
    }
    androidLibrary {
        namespace = "com.parsleyj.vektor.lib.raster"
    }

    sourceSets {
        commonMain.dependencies {
            api(projects.featureRasterize)
            api(projects.coreScene)
            implementation(projects.featureParse)
        }
    }
}

// Library-mode publishes every module behind a lib; this facade is the consumer artifact `vektor-raster`.
plugins.withId("maven-publish") {
    extensions.configure<PublishingExtension> {
        publications.withType<MavenPublication>().configureEach {
            artifactId = artifactId.replaceFirst(oldValue = "lib-raster", newValue = "vektor-raster")
        }
    }
}
