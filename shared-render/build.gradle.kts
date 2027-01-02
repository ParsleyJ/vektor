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
        it.binaries.withType<Framework>().configureEach { baseName = "VektorSharedRender" }
    }
    androidLibrary {
        namespace = "com.parsleyj.vektor.shared.render"
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":shared-render:in-facade"))
            implementation(project(":shared-render:domain"))
            implementation(project(":shared-render:out-project"))
            implementation(project(":shared-render:out-assets"))
            implementation(project(":shared-render:out-cache"))
            implementation(projects.coreDocument)
            implementation(projects.coreScene)
            api(projects.sharedProject)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutinesTest)
            // Shared cross-module test helpers (TestColors, fixture DSL).
            implementation(projects.vektorTestSupport)
            implementation(projects.sharedProject)
        }
    }
}

// Library-mode publishes every module behind a lib; this module keeps the `vektor-` artifact prefix.
plugins.withId("maven-publish") {
    extensions.configure<PublishingExtension> {
        publications.withType<MavenPublication>().configureEach {
            artifactId = artifactId.replaceFirst(oldValue = "shared-render", newValue = "vektor-shared-render")
        }
    }
}
