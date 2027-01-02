package knotary.buildlogic

import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

class PrefixedLibraryTrialTest {
    @Test
    fun `prefixed trial library publishes its renamed facade and internal dependencies`(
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
                include(${TRIAL_MODULES.joinToString { "\"$it\"" }})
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
                    ${TRIAL_DECLARATIONS.replace(
                    oldValue = """module(":lib-parse") {""",
                    newValue = """module(":lib-parse") { artifactName("parse");""",
                )}
                }
                """.trimIndent(),
        )
        writeTrialLibrary(project = project)
        val artifacts =
            listOf(
                "parse",
                "feature-parse",
                "feature-parse-in-facade",
                "feature-parse-domain-internal",
                "shared-parse-internal",
                "shared-parse-in-facade-internal",
                "shared-parse-domain-internal",
                "core-model",
                "lib-render",
                "feature-render",
                "feature-render-in-facade",
                "feature-render-domain-internal",
                "feature-render-out-render-internal",
                "infra-draw-internal",
            )
        project.write(
            path = "bom/build.gradle.kts",
            text = bom(artifacts = artifacts.map { "com.example:acme-$it:1.0" }),
        )
        project.gradle(":verifyPublishedModules").build()
        project.gradle(*publishedModules().map { ":$it:publish" }.toTypedArray()).build()
        for (artifact in artifacts) {
            val name = "acme-$artifact"
            val pom = File(dir, "repo/com/example/$name/1.0/$name-1.0.pom")
            assertTrue(actual = pom.isFile, message = "missing $name")
        }
    }
}
