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

// Top-level inclusion (in addition to the pluginManagement one above) so that
// the `ksp(...)` coordinate of the build-twins-ksp processor in build-logic is
// substituted by that included project.
includeBuild("build-logic")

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
include(":core-document")
include(":core-scene")
include(":infra-draw")
include(":shared-parse")
include(":shared-parse:in-facade")
include(":shared-parse:domain")
include(":shared-project")
include(":shared-project:in-facade")
include(":shared-project:domain")
include(":shared-render")
include(":shared-render:in-facade")
include(":shared-render:domain")
include(":shared-render:out-project")
include(":shared-render:out-assets")
include(":shared-render:out-cache")
include(":feature-parse")
include(":feature-parse:in-facade")
include(":lib-parse")
include(":lib-build")
include(":feature-build")
include(":feature-build:in-dsl")
include(":lib-write")
include(":feature-write")
include(":feature-write:in-facade")
include(":feature-write:domain")
include(":feature-rasterize")
include(":feature-rasterize:in-facade")
include(":feature-rasterize:out-render")
include(":lib-raster")
include(":feature-display")
include(":feature-display:in-presentation")
include(":feature-display:domain")
include(":feature-display:out-render")
include(":lib-compose")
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
