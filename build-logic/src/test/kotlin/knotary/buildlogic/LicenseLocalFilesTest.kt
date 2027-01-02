package knotary.buildlogic

import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** FV-05: local `files(...)` dependencies inside and outside a build directory. */
class LicenseLocalFilesTest {
    @Test
    fun `FV-05 a folder inside the project's build directory is not a local file`(
        @TempDir dir: File,
    ) {
        val fixture = LicenseFixture(dir = dir)
        val project = fixture.project()
        project.file(path = "app/build/vendor/folder.zip").mkdirs()
        project.useLocalFiles("build/classes/kotlin/main", "build/vendor/folder.zip")

        val writtenBefore = project.gradle("writeNotice").build()
        assertEquals(
            expected = TaskOutcome.SUCCESS,
            actual = writtenBefore.task(":writeNotice")?.outcome,
            message = writtenBefore.output,
        )
        val verifiedBefore = project.gradle("verifyLicenses").build()
        assertEquals(
            expected = TaskOutcome.SUCCESS,
            actual = verifiedBefore.task(":verifyLicenses")?.outcome,
            message = verifiedBefore.output,
        )

        project.file(path = "app/build/classes/kotlin/main").mkdirs()
        project.file(path = "app/build/classes/kotlin/main/ExampleKt.class").writeBytes(array = byteArrayOf())
        val writtenAfter = project.gradle("writeNotice", "--rerun-tasks").build()
        assertEquals(
            expected = TaskOutcome.SUCCESS,
            actual = writtenAfter.task(":writeNotice")?.outcome,
            message = writtenAfter.output,
        )
        val verifiedAfter = project.gradle("verifyLicenses", "--rerun-tasks").build()
        assertEquals(
            expected = TaskOutcome.SUCCESS,
            actual = verifiedAfter.task(":verifyLicenses")?.outcome,
            message = verifiedAfter.output,
        )
        val notice = project.file(path = "NOTICE").readText()
        assertTrue(actual = "ExampleKt" !in notice, message = notice)
        assertTrue(actual = "classes/kotlin/main" !in notice, message = notice)
    }

    @Test
    fun `FV-05 a folder inside another project's build directory is not a local file`(
        @TempDir dir: File,
    ) {
        val fixture = LicenseFixture(dir = dir)
        val project = fixture.project(modules = listOf(":app", ":other"))
        project.file(path = "other").mkdirs()
        project.useLocalFiles("../other/build/classes/kotlin/main")

        val written = project.gradle("writeNotice").build()
        assertEquals(
            expected = TaskOutcome.SUCCESS,
            actual = written.task(":writeNotice")?.outcome,
            message = written.output,
        )
        val verified = project.gradle("verifyLicenses").build()
        assertEquals(
            expected = TaskOutcome.SUCCESS,
            actual = verified.task(":verifyLicenses")?.outcome,
            message = verified.output,
        )
    }

    @Test
    fun `FV-05 a jar or AAR inside a project's build directory still fails`(
        @TempDir dir: File,
    ) {
        val fixture = LicenseFixture(dir = dir)
        val project = fixture.project()
        project.file(path = "app/build/libs/gpl.jar").apply {
            parentFile.mkdirs()
            writeBytes(array = byteArrayOf())
        }
        project.file(path = "app/build/outputs/aar/gpl.aar").apply {
            parentFile.mkdirs()
            writeBytes(array = byteArrayOf())
        }
        project.useLocalFiles(
            "build/libs/gpl.jar",
            "build/outputs/aar/gpl.aar",
            "build/libs/not-yet.jar",
            "build/vendor/gpl.zip",
        )

        val failed = project.gradle("verifyLicenses").buildAndFail()

        assertTrue(
            actual = project.file(path = "app/build/libs/gpl.jar").absolutePath in failed.output,
            message = failed.output,
        )
        assertTrue(
            actual = project.file(path = "app/build/outputs/aar/gpl.aar").absolutePath in failed.output,
            message = failed.output,
        )
        assertTrue(
            actual = project.file(path = "app/build/libs/not-yet.jar").absolutePath in failed.output,
            message = failed.output,
        )
        assertTrue(actual = "a local file has no POM" in failed.output, message = failed.output)
        assertTrue(
            actual = project.file(path = "app/build/vendor/gpl.zip").absolutePath in failed.output,
            message = failed.output,
        )
    }

    @Test
    fun `FV-05 a folder outside any build directory still fails`(
        @TempDir dir: File,
    ) {
        val fixture = LicenseFixture(dir = dir)
        val project = fixture.project()
        project.file(path = "app/libs/classes").mkdirs()
        project.useLocalFiles("libs/classes")

        val failed = project.gradle("verifyLicenses").buildAndFail()

        assertTrue(
            actual = project.file(path = "app/libs/classes").absolutePath in failed.output,
            message = failed.output,
        )
        assertTrue(actual = "a local file has no POM" in failed.output, message = failed.output)
    }
}

private fun TestProject.useLocalFiles(vararg paths: String) {
    write(
        path = "app/build.gradle.kts",
        text =
            """
            val runtimeClasspath = configurations.create("runtimeClasspath") {
                isCanBeConsumed = false
                isCanBeResolved = true
            }
            dependencies {
                add("runtimeClasspath", files(${paths.joinToString(separator = ", ") { "\"$it\"" }}))
            }
            """.trimIndent(),
    )
}
