import org.jetbrains.kotlin.gradle.plugin.mpp.Framework

plugins {
    id("convention.kmp-library")
}

kotlin {
    compilerOptions {
        optIn.add("com.parsleyj.vektor.document.InternalVektorApi")
    }

    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.withType<Framework>().configureEach { baseName = "VektorFeatureWriteFacade" }
    }
    androidLibrary {
        namespace = "com.parsleyj.vektor.write"
    }

    sourceSets {
        commonMain.dependencies {
            api(projects.coreDocument)
            implementation(projects.featureWrite.domain)
        }
    }
}
