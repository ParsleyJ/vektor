import org.jetbrains.kotlin.gradle.plugin.mpp.Framework

plugins {
    id("convention.kmp-library")
}

kotlin {
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.withType<Framework>().configureEach { baseName = "VektorFeatureBuild" }
    }
    androidLibrary {
        namespace = "com.parsleyj.vektor.feature.build"
    }

    sourceSets {
        commonMain.dependencies {
            api(projects.featureBuild.inDsl)
        }
    }
}
