package knotary.buildlogic

import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** TS-03: the offences that make a lane fail, for KM-04, FV-02 and FV-03, each with a clean case that passes. */
class PlantedLaneOffencesTest {
    @Test
    fun `TS-03 KM-04 a task that breaks the configuration cache fails the lane, one declaring its inputs passes`(
        @TempDir dir: File,
    ) {
        val project = lanes(dir = dir, ":app")
        project.write(path = "app/README.md", text = "a project\n")
        project.write(path = "app/build.gradle.kts", text = JVM + SNEAKY_TASK)

        val failed = project.gradle(":app:gate", "--configuration-cache").buildAndFail()
        assertTrue(
            actual = "configuration cache" in failed.output.lowercase(),
            message = failed.output,
        )
        assertTrue(actual = "Task.project" in failed.output, message = failed.output)

        project.write(path = "app/build.gradle.kts", text = JVM + HONEST_TASK)
        project.gradle(":app:gate", "--configuration-cache").build()
    }

    @Test
    fun `TS-03 FV-02 the gate runs a core module's property test and fails when one fails`(
        @TempDir dir: File,
    ) {
        val project = lanes(dir = dir, ":core-math")
        withJunit(project = project, module = "core-math")
        val test = "core-math/src/test/kotlin/planted/SumPropertyTest.kt"
        project.write(path = test, text = FAILING_PROPERTY)

        val failed = project.gradle(":core-math:gate").buildAndFail()
        assertEquals(
            expected = TaskOutcome.FAILED,
            actual = failed.task(":core-math:test")?.outcome,
            message = failed.output,
        )

        project.write(path = test, text = PASSING_PROPERTY)
        project.gradle(":core-math:gate").build()
    }

    @Test
    fun `TS-03 FV-03 the full lane runs a module's parity test and fails when the outputs drift`(
        @TempDir dir: File,
    ) {
        val project = lanes(dir = dir, ":app")
        withJunit(project = project, module = "app")
        val test = "app/src/test/kotlin/planted/RenderParityTest.kt"
        project.write(path = test, text = FAILING_PARITY)

        val failed = project.gradle(":app:gateFull").buildAndFail()
        assertEquals(
            expected = TaskOutcome.FAILED,
            actual = failed.task(":app:test")?.outcome,
            message = failed.output,
        )

        project.write(path = test, text = PASSING_PARITY)
        project.gradle(":app:gateFull").build()
    }

    /** JUnit in [module], so that its gate runs its tests. */
    private fun withJunit(
        project: TestProject,
        module: String,
    ) {
        project.write(path = "$module/build.gradle.kts", text = JVM + JUNIT)
    }

    private companion object {
        const val SNEAKY_TASK: String =
            "tasks.register(\"sneaky\") {\n" +
                "    doLast { println(project.name) }\n" +
                "}\n" +
                "tasks.named(\"gate\") { dependsOn(\"sneaky\") }\n"

        const val HONEST_TASK: String =
            "tasks.register(\"honest\") {\n" +
                "    val input = layout.projectDirectory.file(\"README.md\")\n" +
                "    inputs.file(input)\n" +
                "    doLast { println(input.asFile.readText()) }\n" +
                "}\n" +
                "tasks.named(\"gate\") { dependsOn(\"honest\") }\n"

        val JUNIT: String =
            """
            dependencies {
                testImplementation(kotlin("test"))
                testImplementation(libs.junit.jupiter)
                testRuntimeOnly(libs.junit.launcher)
            }
            tasks.test { useJUnitPlatform() }

            """.trimIndent()

        val FAILING_PROPERTY: String =
            """
            package planted

            import org.junit.jupiter.api.Test
            import kotlin.test.assertEquals

            class SumPropertyTest {
                @Test
                fun `sum of one and one is two`() {
                    assertEquals(expected = 1, actual = 2)
                }
            }

            """.trimIndent()

        val PASSING_PROPERTY: String =
            """
            package planted

            import org.junit.jupiter.api.Test
            import kotlin.test.assertEquals

            class SumPropertyTest {
                @Test
                fun `sum of one and one is two`() {
                    assertEquals(expected = 2, actual = 1 + 1)
                }
            }

            """.trimIndent()

        val FAILING_PARITY: String =
            """
            package planted

            import org.junit.jupiter.api.Test
            import kotlin.test.assertEquals

            class RenderParityTest {
                @Test
                fun `both targets render the same`() {
                    assertEquals(expected = 1, actual = 2)
                }
            }

            """.trimIndent()

        val PASSING_PARITY: String =
            """
            package planted

            import org.junit.jupiter.api.Test
            import kotlin.test.assertEquals

            class RenderParityTest {
                @Test
                fun `both targets render the same`() {
                    assertEquals(expected = 2, actual = 1 + 1)
                }
            }

            """.trimIndent()
    }
}
