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
        it.binaries.withType<Framework>().configureEach { baseName = "VektorCoreDocument" }
    }
    androidLibrary {
        namespace = "com.parsleyj.vektor.document"
    }

    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.collectionsImmutable)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutinesTest)
            implementation(projects.vektorTestSupport)
            implementation(projects.vektorBuild)
            implementation(projects.vektorCore)
            implementation(projects.sharedProject)
            implementation(project(":shared-project:domain"))
        }
    }
}

// Library-mode publishes every module behind a lib; this module keeps the `vektor-` artifact prefix.
plugins.withId("maven-publish") {
    extensions.configure<PublishingExtension> {
        publications.withType<MavenPublication>().configureEach {
            artifactId = artifactId.replaceFirst(oldValue = "core-document", newValue = "vektor-core-document")
        }
    }
}
