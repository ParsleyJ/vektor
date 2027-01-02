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
