package knotary.buildlogic

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertTrue

/** FV-06 rules 1, 3 and 4: the Gradle calls that a lane refuses. */
class LaneGuardsTest {
    @Test
    fun `FV-06 a lane fails when a task is left out`(
        @TempDir dir: File,
    ) {
        val project = lanes(dir = dir, ":app")
        repeat(times = 2) {
            val output = project.gradle(":app:gate", "-x", ":app:detekt", "-m", "--configuration-cache").buildAndFail()
            assertTrue(actual = "FV-06: a lane runs every check of its list" in output.output, message = output.output)
        }
        project.gradle(":app:ktlintCheck", "-x", ":app:detekt", "-m", "--configuration-cache").build()
    }

    @Test
    fun `TS-03 TS-05 a lane fails when it would update goldens`(
        @TempDir dir: File,
    ) {
        val project = lanes(dir = dir, ":app")
        val updating = arrayOf(":app:gate", "-PupdateGoldens=true", "-m", "--configuration-cache")
        repeat(times = 2) {
            val output = project.gradle(*updating).buildAndFail().output
            assertTrue(actual = "FV-06: no lane updates goldens" in output, message = output)
        }
        project.gradle(":app:gate", "-m", "--configuration-cache").build()
        val edit = project.gradle(":app:fix", "-PupdateGoldens=true", "-m").buildAndFail().output
        assertTrue(actual = "FV-06: no lane updates goldens" in edit, message = edit)
        // what the clean call stored doesn't count for this one
        val output = project.gradle(*updating).buildAndFail().output
        assertTrue(actual = "FV-06: no lane updates goldens" in output, message = output)
    }

    @Test
    fun `FV-06 a task that writes runs in a Gradle call of its own`(
        @TempDir dir: File,
    ) {
        val project = lanes(dir = dir, ":app")
        val calls =
            listOf(
                listOf(":app:fix", ":app:gate"),
                listOf("fix", "check"),
                listOf(":app:ktlintFormat", ":app:test"),
                listOf("writeNotice", "gate"),
            )
        for (call in calls) {
            val output = project.gradle(*call.toTypedArray(), "-m").buildAndFail().output
            assertTrue(actual = "FV-06: only the edit lane writes files" in output, message = output)
        }
        val fix = project.gradle("fix", "-m").build().output
        val planned = fix.lines().map { it.substringBefore(delimiter = " ") }
        val fixing = planned.filter { it.startsWith(prefix = ":app:detektFix") && it != ":app:detektFix" }
        assertTrue(actual = fixing.isNotEmpty(), message = fix)
        // ktlint formats last
        assertTrue(
            actual = fixing.all { planned.indexOf(element = it) < planned.indexOf(element = ":app:ktlintFormat") },
            message = fix,
        )
    }

    @Test
    fun `FV-06 writeCookbook together with gate is refused`(
        @TempDir dir: File,
    ) {
        val project = lanes(dir = dir, ":app")
        project.file(path = "build.gradle.kts").appendText(text = "\ntasks.register(\"writeCookbook\")\n")

        val output = project.gradle("writeCookbook", ":app:gate", "-m").buildAndFail().output

        assertTrue(actual = "FV-06: only the edit lane writes files" in output, message = output)
    }

    /** Gradle fires no graph listener of an included build's own, so the root sees build-logic's tasks by name. */
    @Test
    fun `FV-06 a writer of build-logic beside a checker fails`(
        @TempDir dir: File,
    ) {
        val project = lanes(dir = dir, ":app")
        val settings = project.file(path = "settings.gradle.kts")
        settings.writeText(text = "pluginManagement { includeBuild(\"build-logic\") }\n" + settings.readText())
        project.write(
            path = "build-logic/build.gradle.kts",
            text = "tasks.register(\"gate\")\ntasks.register(\"fix\")\n",
        )
        for (call in listOf(listOf(":build-logic:fix", ":app:gate"), listOf("fix", ":build-logic:gate"))) {
            val output = project.gradle(*call.toTypedArray(), "-m").buildAndFail().output
            assertTrue(actual = "FV-06: only the edit lane writes files" in output, message = output)
        }
        project.gradle(":build-logic:fix", "fix", "-m").build()
        project.gradle(":build-logic:gate", ":app:gate", "-m").build()
    }
}
