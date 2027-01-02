package knotary.buildlogic

import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LibraryModePluginTest {
    @Test
    fun `app mode does not require the library pack`() {
        val report =
            SupermoduleGraphValidator.validate(
                modules = emptyList(),
                edges = emptyList(),
                externalDeps = emptyList(),
                hasLibraryPack = false,
            )
        assertEquals(expected = emptyList(), actual = report.violations)
    }

    @Test
    fun `library mode DSL needs no import for KnotaryMode`(
        @TempDir dir: File,
    ) {
        val project = TestProject(dir = dir)
        project.write(path = "settings.gradle.kts", text = "")
        project.write(
            path = "build.gradle.kts",
            text =
                """
                plugins { id("knotary.graph") }
                knotary { mode(KnotaryMode.LIBRARY) }
                """.trimIndent(),
        )
        project.gradle("help").build()
    }

    @Test
    fun `library mode requires the library pack`() {
        val declarations = ModuleDeclarations.parse(text = ": mode=library")
        val report =
            SupermoduleGraphValidator.validate(
                modules = emptyList(),
                edges = emptyList(),
                externalDeps = emptyList(),
                declarations = declarations,
                hasLibraryPack = false,
            )
        assertTrue(
            actual = report.violations.any { "add the library pack" in it },
            message = report.violations.toString(),
        )
    }

    @Test
    fun `graph task reports a missing library pack`(
        @TempDir dir: File,
    ) {
        val project = TestProject(dir = dir)
        project.write(path = "settings.gradle.kts", text = "")
        project.write(
            path = "build.gradle.kts",
            text =
                """
                import knotary.buildlogic.KnotaryMode
                import knotary.buildlogic.VerifySupermoduleGraphTask
                plugins { id("knotary.graph") }
                knotary { mode(KnotaryMode.LIBRARY) }
                gradle.projectsEvaluated {
                    tasks.named<VerifySupermoduleGraphTask>("verifySupermoduleGraph") {
                        hasLibraryPack.set(false)
                    }
                }
                """.trimIndent(),
        )
        val output = project.gradle("verifySupermoduleGraph").buildAndFail().output
        assertContains(charSequence = output, other = "add the library pack")
    }

    @Test
    fun `library project connects sample lib and feature`(
        @TempDir dir: File,
    ) {
        assumeLibraryPack()
        val project = TestProject(dir = dir)
        project.write(path = "settings.gradle.kts", text = """include(":samples:demo", ":lib-draw", ":feature-draw")""")
        project.write(
            path = "build.gradle.kts",
            text =
                """
                import knotary.buildlogic.KnotaryMode
                plugins { id("knotary.graph") }
                knotary { mode(KnotaryMode.LIBRARY) }
                """.trimIndent(),
        )
        project.write(path = "samples/build.gradle.kts", text = "")
        project.write(
            path = "samples/demo/build.gradle.kts",
            text = """plugins { `java-library` }; dependencies { implementation(project(":lib-draw")) }""",
        )
        project.write(
            path = "lib-draw/build.gradle.kts",
            text = """plugins { `java-library` }; dependencies { api(project(":feature-draw")) }""",
        )
        project.write(path = "feature-draw/build.gradle.kts", text = """plugins { `java-library` }""")
        project.gradle("verifySupermoduleGraph").build()
    }

    @Test
    fun `library mode rejects an app through the graph task`(
        @TempDir dir: File,
    ) {
        assumeLibraryPack()
        val project = TestProject(dir = dir)
        project.write(path = "settings.gradle.kts", text = """include(":app")""")
        project.write(path = "app/build.gradle.kts", text = "")
        project.write(
            path = "build.gradle.kts",
            text =
                """
                import knotary.buildlogic.KnotaryMode
                plugins { id("knotary.graph") }
                knotary { mode(KnotaryMode.LIBRARY) }
                """.trimIndent(),
        )
        val output = project.gradle("verifySupermoduleGraph").buildAndFail().output
        assertContains(charSequence = output, other = "App module ':app' is forbidden in library mode")
    }
}
