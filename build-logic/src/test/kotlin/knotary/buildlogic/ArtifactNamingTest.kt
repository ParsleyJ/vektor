package knotary.buildlogic

import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

class ArtifactNamingTest {
    @Test
    fun `public library cannot publish with internal suffix`(
        @TempDir dir: File,
    ) {
        assumeLibraryPack()
        val project = TestProject(dir = dir)
        project.write(
            path = "settings.gradle.kts",
            text =
                """
                dependencyResolutionManagement {
                    repositories { google(); mavenCentral() }
                    versionCatalogs.create("libs") { version("android-compileSdkMinor", "0") }
                }
                include(":lib-parse")
                """.trimIndent(),
        )
        project.write(
            path = "build.gradle.kts",
            text =
                """
                import knotary.buildlogic.KnotaryMode
                plugins { id("knotary.graph") }
                knotary {
                    mode(KnotaryMode.LIBRARY)
                    artifactPrefix("acme-")
                    module(":lib-parse") { artifactName("internal") }
                }
                """.trimIndent(),
        )
        project.write(
            path = "lib-parse/build.gradle.kts",
            text =
                """
                plugins { `java-library`; `maven-publish` }
                group = "org.example"
                version = "1.0"
                publishing { publications { create<MavenPublication>("maven") { from(components["java"]) } } }
                """.trimIndent(),
        )
        val output = project.gradle(":verifyPublishedModules").buildAndFail().output
        assertTrue(actual = "LB-06" in output && "acme-internal" in output, message = output)
    }

    @Test
    fun `root BOM requires prefix and publishes with prefixed name`(
        @TempDir dir: File,
    ) {
        assumeLibraryPack()
        val project = TestProject(dir = dir)
        project.write(
            path = "settings.gradle.kts",
            text =
                """
                rootProject.name = "bom"
                dependencyResolutionManagement {
                    repositories { google(); mavenCentral() }
                    versionCatalogs.create("libs") { version("android-compileSdkMinor", "0") }
                }
                """.trimIndent(),
        )
        val build =
            """
            import knotary.buildlogic.KnotaryMode
            plugins { id("knotary.graph"); `java-platform`; `maven-publish` }
            group = "org.example"
            version = "1.0"
            knotary { mode(KnotaryMode.LIBRARY); artifactPrefix("acme-") }
            publishing { publications { create<MavenPublication>("maven") {
                from(components["javaPlatform"])
                ARTIFACT_ID
            } } }
            """.trimIndent()
        project.write(
            path = "build.gradle.kts",
            text = build.replace(oldValue = "ARTIFACT_ID", newValue = """artifactId = "wrong-bom""""),
        )
        val failed = project.gradle(":verifyPublishedModules").buildAndFail().output
        assertTrue(actual = "wrong-bom" in failed && "LB-06" in failed, message = failed)
        project.write(path = "build.gradle.kts", text = build.replace(oldValue = "ARTIFACT_ID", newValue = ""))
        val repo = File(dir, "repo")
        val result =
            project
                .gradle(
                    ":verifyPublishedModules",
                    ":publishToMavenLocal",
                    "-Dmaven.repo.local=${repo.absolutePath}",
                ).build()
        assertTrue(actual = File(repo, "org/example/acme-bom/1.0/acme-bom-1.0.pom").isFile, message = result.output)
    }

    @Test
    fun `BOM publication cannot collide with a library artifact`(
        @TempDir dir: File,
    ) {
        assumeLibraryPack()
        val project = TestProject(dir = dir)
        project.write(
            path = "settings.gradle.kts",
            text =
                """
                dependencyResolutionManagement {
                    repositories { google(); mavenCentral() }
                    versionCatalogs.create("libs") { version("android-compileSdkMinor", "0") }
                }
                include(":lib-parse", ":bom")
                """.trimIndent(),
        )
        project.write(
            path = "build.gradle.kts",
            text =
                """
                import knotary.buildlogic.KnotaryMode
                plugins { id("knotary.graph") }
                knotary {
                    mode(KnotaryMode.LIBRARY)
                    artifactPrefix("acme-")
                    module(":lib-parse") { artifactName("bom") }
                }
                """.trimIndent(),
        )
        project.write(
            path = "lib-parse/build.gradle.kts",
            text =
                """
                plugins { `java-library`; `maven-publish` }
                group = "org.acme"
                version = "1.0"
                publishing { publications { create<MavenPublication>("maven") { from(components["java"]) } } }
                """.trimIndent(),
        )
        project.write(
            path = "bom/build.gradle.kts",
            text =
                """
                plugins { `java-platform`; `maven-publish` }
                group = "org.acme"
                version = "1.0"
                dependencies { constraints { api("org.acme:acme-bom:1.0") } }
                publishing { publications { create<MavenPublication>("maven") { from(components["javaPlatform"]) } } }
                """.trimIndent(),
        )
        val output = project.gradle(":verifyPublishedModules").buildAndFail().output
        assertTrue(actual = "duplicate" in output && "acme-bom" in output, message = output)
    }

    @Test
    fun `prefix and library name apply to root and target publications`(
        @TempDir dir: File,
    ) {
        assumeLibraryPack()
        val project = TestProject(dir = dir)
        project.write(
            path = "settings.gradle.kts",
            text =
                """
                dependencyResolutionManagement {
                    repositories { google(); mavenCentral() }
                    versionCatalogs.create("libs") { version("android-compileSdkMinor", "0") }
                }
                include(":lib-parse")
                """.trimIndent(),
        )
        project.write(
            path = "build.gradle.kts",
            text =
                """
                import knotary.buildlogic.KnotaryMode
                plugins { id("knotary.graph") }
                knotary {
                    mode(KnotaryMode.LIBRARY)
                    artifactPrefix("acme-")
                    module(":lib-parse") { artifactName("parse") }
                }
                """.trimIndent(),
        )
        project.write(
            path = "lib-parse/build.gradle.kts",
            text =
                """
                plugins { id("org.jetbrains.kotlin.multiplatform"); id("knotary.lint") }
                group = "org.acme"
                version = "1.0"
                kotlin { jvm() }
                """.trimIndent(),
        )
        val repo = File(dir, "repo")
        val output =
            project
                .gradle(":lib-parse:publishToMavenLocal", "-Dmaven.repo.local=${repo.absolutePath}")
                .build()
                .output
        for (artifact in listOf("acme-parse", "acme-parse-jvm")) {
            assertTrue(actual = File(repo, "org/acme/$artifact/1.0/$artifact-1.0.pom").isFile, message = output)
        }
    }
}
