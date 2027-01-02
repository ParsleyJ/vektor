import org.jetbrains.kotlin.gradle.plugin.mpp.Framework

plugins {
    id("convention.kmp-library")
}

kotlin {
    compilerOptions {
        optIn.add("com.parsleyj.vektor.document.InternalVektorApi")
    }

    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.withType<Framework>().configureEach { baseName = "VektorFeatureWriteDomain" }
    }
    androidLibrary {
        namespace = "com.parsleyj.vektor.feature.write.domain"
    }

    sourceSets {
        commonMain.dependencies {
            implementation(projects.coreDocument)
            implementation(libs.kotlinx.collectionsImmutable)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(projects.vektorTestSupport)
        }
    }
}
