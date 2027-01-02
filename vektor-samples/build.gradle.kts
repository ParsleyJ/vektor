import org.jetbrains.kotlin.gradle.plugin.mpp.Framework

plugins {
    id("convention.kmp-library")
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    // @Serializable NavKey routes (Navigation 3 back-stack persistence).
    alias(libs.plugins.kotlinSerialization)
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
            implementation(projects.libCompose)
            implementation(projects.libBuild)
            implementation(projects.libWrite)
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.ui)
            implementation(libs.compose.material3)
            // Navigation 3: Google's KMP runtime (NavKey, NavBackStack,
            // entryProvider) + the JetBrains multiplatform NavDisplay.
            implementation(libs.androidx.navigation3.runtime)
            implementation(libs.androidx.navigation3.ui)
            // SavedStateConfiguration for the NavKey serializers module.
            implementation(libs.androidx.savedstate)
            implementation(libs.kotlinx.serializationCore)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            @OptIn(org.jetbrains.compose.ExperimentalComposeLibrary::class)
            implementation(compose.uiTest)
        }
        jvmTest.dependencies {
            implementation(compose.desktop.currentOs)
            implementation(projects.libParse)
            implementation(projects.libRaster)
        }
    }
}
