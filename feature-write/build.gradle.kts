import org.jetbrains.kotlin.gradle.plugin.mpp.Framework

plugins {
    id("convention.kmp-library")
}

kotlin {
    compilerOptions {
        optIn.add("com.parsleyj.vektor.document.InternalVektorApi")
    }

    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.withType<Framework>().configureEach { baseName = "VektorFeatureWrite" }
    }
    androidLibrary {
        namespace = "com.parsleyj.vektor.feature.write"
    }

    sourceSets {
        commonMain.dependencies {
            api(projects.featureWrite.inFacade)
            implementation(projects.featureWrite.domain)
        }
    }
}
