import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication
import org.jetbrains.kotlin.gradle.plugin.mpp.Framework

plugins {
    id("convention.kmp-library")
}

// Unique internal Gradle identity for this nested module; it is published under `com.parsleyj`.
group = "com.parsleyj.shared-render"
tasks.withType<org.gradle.api.tasks.bundling.Jar>().configureEach {
    archiveBaseName.set("vektor-shared-render-in-facade")
}

kotlin {
    // What the modules share among themselves (`@InternalVektorApi`).
    compilerOptions {
        optIn.add("com.parsleyj.vektor.document.InternalVektorApi")
    }

    // baseName for the iOS frameworks (per-module artifact name).
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.withType<Framework>().configureEach { baseName = "VektorSharedRenderInFacade" }
    }
    androidLibrary {
        namespace = "com.parsleyj.vektor.shared.render.inbound.facade"
    }

    sourceSets {
        commonMain.dependencies {
            api(projects.coreDocument)
            api(projects.coreScene)
            implementation(project(":shared-render:domain"))
            implementation(libs.kotlinx.coroutines.core)
        }
    }
}

// Library-mode publishes every module behind a lib with the `-internal` suffix added by the convention.
plugins.withId("maven-publish") {
    extensions.configure<PublishingExtension> {
        publications.withType<MavenPublication>().configureEach {
            groupId = "com.parsleyj"
            artifactId = artifactId.replaceFirst(oldValue = "in-facade", newValue = "vektor-shared-render-in-facade")
        }
    }
}
