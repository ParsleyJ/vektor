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
        gradlePluginPortal()
    }
    // Reuse the root catalog so build-logic/build.gradle.kts can derive
    // KGP/AGP plugin-marker coordinates from libs.plugins.* (single-sourcing
    // the plugin versions). The precompiled plugin body itself still uses
    // plain string IDs — `libs` is not visible there.
    versionCatalogs {
        create("libs") {
            from(files("../gradle/libs.versions.toml"))
        }
    }
}

rootProject.name = "build-logic"

include("build-twins-ksp")
