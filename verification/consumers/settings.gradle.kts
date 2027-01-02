// Consumer probes: a standalone build that sees VeKTor only through the
// coordinates an external consumer would use. The library comes from the
// worktree named by -PvektorRoot, included as a composite build.
pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
    }
}

rootProject.name = "vektor-consumers"

val vektorRootProperty: String =
    providers.gradleProperty("vektorRoot").orNull
        ?: error("pass -PvektorRoot=/absolute/path/to/a/vektor/worktree")
val vektorRoot: File = File(vektorRootProperty)
require(vektorRoot.isAbsolute) { "vektorRoot must be an absolute path, got '$vektorRootProperty'" }
require(File(vektorRoot, "settings.gradle.kts").isFile) { "vektorRoot has no settings.gradle.kts: $vektorRoot" }

val vektorHead: String =
    providers
        .exec { commandLine("git", "-C", vektorRoot.path, "rev-parse", "HEAD") }
        .standardOutput.asText
        .get()
        .trim()
val vektorDirt: String =
    providers
        .exec { commandLine("git", "-C", vektorRoot.path, "status", "--porcelain") }
        .standardOutput.asText
        .get()
        .trim()
println("vektor-consumers: root=$vektorRoot")
println("vektor-consumers: head=$vektorHead")
if (vektorDirt.isEmpty()) {
    println("vektor-consumers: tree=clean")
} else {
    println("vektor-consumers: tree=DIRTY (results do not describe commit $vektorHead)")
    logger.warn("vektor-consumers: WARNING vektorRoot has uncommitted changes:\n$vektorDirt")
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
    // Same tool and dependency versions as the library under test.
    versionCatalogs {
        create("libs") { from(files(File(vektorRoot, "gradle/libs.versions.toml"))) }
    }
}

includeBuild(vektorRoot) {
    dependencySubstitution {
        mapOf(
            "vektor-core-document" to "core-document",
            "vektor-core-scene" to "core-scene",
            "vektor-infra-draw-internal" to "infra-draw",
            "vektor-build" to "lib-build",
            "vektor-write" to "lib-write",
            "vektor-parse" to "lib-parse",
            "vektor-feature-parse" to "feature-parse",
            "vektor-feature-build" to "feature-build",
            "vektor-feature-build-in-dsl" to "feature-build:in-dsl",
            "vektor-feature-write" to "feature-write",
            "vektor-feature-write-in-facade" to "feature-write:in-facade",
            "vektor-feature-write-domain-internal" to "feature-write:domain",
            "vektor-shared-parse-internal" to "shared-parse",
            "vektor-shared-project-internal" to "shared-project",
            "vektor-shared-render-internal" to "shared-render",
            "vektor-raster" to "lib-raster",
            "vektor-compose" to "lib-compose",
            "vektor-feature-display" to "feature-display",
            "vektor-feature-display-domain-internal" to "feature-display:domain",
        ).forEach { (module, projectPath) ->
            substitute(module("com.parsleyj:$module")).using(project(":$projectPath"))
        }
    }
}

include(":jvm-kotlin")
include(":jvm-java")
include(":replay")
include(":perf")
