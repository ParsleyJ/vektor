import org.jetbrains.kotlin.gradle.plugin.mpp.Framework

plugins {
    id("convention.kmp-library")
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

kotlin {
    // baseName for the iOS frameworks (per-module artifact name).
    // The frameworks themselves (isStatic) are declared by the convention
    // plugin; here we only reconfigure the already-created binaries — a
    // second `framework {}` call would collide ("binary already exists").
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.withType<Framework>().configureEach { baseName = "Vektor" }
    }
    androidLibrary {
        namespace = "com.parsleyj.vektor.samples"
    }

    sourceSets {
        commonMain.dependencies {
            implementation(projects.vektorCompose)
            implementation(projects.vektorBuild)
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.ui)
            implementation(libs.compose.material3)
            // Compose resources runtime: the generated `Res` accessor reads
            // the example `.svg` files under commonMain/composeResources.
            implementation(libs.compose.components.resources)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            @OptIn(org.jetbrains.compose.ExperimentalComposeLibrary::class)
            implementation(compose.uiTest)
        }
        jvmTest.dependencies {
            implementation(compose.desktop.currentOs)
        }
    }
}

// Generate the Compose-resources `Res` accessor deterministically: a fixed
// package and `always` generation so the import path
// (com.parsleyj.vektor.samples.resources.Res) is stable regardless of module
// layout heuristics.
compose.resources {
    publicResClass = false
    packageOfResClass = "com.parsleyj.vektor.samples.resources"
    generateResClass = always
}
