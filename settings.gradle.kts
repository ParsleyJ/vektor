rootProject.name = "VeKTor"
enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

pluginManagement {
    includeBuild("build-logic")
    repositories {
        google {
            mavenContent {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google {
            mavenContent {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
            }
        }
        mavenCentral()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

include(":androidApp")
include(":desktopApp")
include(":vektor-core")
include(":vektor-build")
include(":vektor-build-ksp")
include(":vektor-parser")
include(":vektor-render")
include(":vektor-compose")
include(":vektor-conformance")
include(":vektor-konsist")
include(":vektor-samples")
include(":vektor-test-support")
include(":webApp")
include(":architecture-tests", ":test-clock", ":samples:cookbook")
project(":samples:cookbook").projectDir = file("cookbook")
file("cookbook").listFiles()?.filter { it.isDirectory && it.resolve("build.gradle.kts").isFile }?.forEach {
    include(":samples:cookbook:${it.name}")
    project(":samples:cookbook:${it.name}").projectDir = it
}
