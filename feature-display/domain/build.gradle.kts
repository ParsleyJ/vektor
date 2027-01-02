import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication
import org.jetbrains.kotlin.gradle.plugin.mpp.Framework

plugins {
    id("convention.kmp-library")
}

// Unique internal Gradle identity for this nested module; it is published under `com.parsleyj`.
group = "com.parsleyj.feature-display"
tasks.withType<org.gradle.api.tasks.bundling.Jar>().configureEach {
    archiveBaseName.set("vektor-feature-display-domain")
}

kotlin {
    // What the modules share among themselves (`@InternalVektorApi`).
    compilerOptions {
        optIn.add("com.parsleyj.vektor.document.InternalVektorApi")
    }

    // baseName for the iOS frameworks (per-module artifact name).
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.withType<Framework>().configureEach { baseName = "VektorFeatureDisplayDomain" }
    }
    androidLibrary {
        namespace = "com.parsleyj.vektor.feature.display.domain"
    }

    sourceSets {
        commonMain.dependencies {
            implementation(projects.coreDocument)
            implementation(projects.coreScene)
            implementation(libs.kotlinx.collectionsImmutable)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutinesTest)
            implementation(projects.vektorTestSupport)
            implementation(projects.sharedProject)
            implementation(projects.sharedParse)
            implementation(projects.sharedRender)
        }
    }
}

// Library-mode publishes every module behind a lib with the `-internal` suffix added by the convention.
plugins.withId("maven-publish") {
    extensions.configure<PublishingExtension> {
        publications.withType<MavenPublication>().configureEach {
            groupId = "com.parsleyj"
            artifactId = artifactId.replaceFirst(oldValue = "domain", newValue = "vektor-feature-display-domain")
        }
    }
}
