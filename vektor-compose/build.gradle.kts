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
        it.binaries.withType<Framework>().configureEach { baseName = "VektorCompose" }
    }
    androidLibrary {
        namespace = "com.parsleyj.vektor.compose"
    }

    sourceSets {
        commonMain.dependencies {
            api(projects.vektorRender)
            // api: AnimatedVektor's binding DSL exposes vektor-build types in
            // its public surface (@VektorDsl on AnimationBindingScope) and
            // consumers call the public set/get lenses to build bindings.
            api(projects.vektorBuild)
            implementation(libs.compose.runtime)
            implementation(libs.compose.ui)
            implementation(libs.compose.foundation)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutinesTest)
            // Shared cross-module test helpers (Koin override, TestColors).
            implementation(projects.vektorTestSupport)
            @OptIn(org.jetbrains.compose.ExperimentalComposeLibrary::class)
            implementation(compose.uiTest)
        }
        jvmTest.dependencies {
            // Skia binaries for the Desktop test runtime (createComposeRule
            // and runComposeUiTest both need Skiko on JVM).
            implementation(compose.desktop.currentOs)
        }
    }
}
