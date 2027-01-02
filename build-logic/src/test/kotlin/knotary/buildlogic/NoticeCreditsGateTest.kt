package knotary.buildlogic

import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** FV-05: a project's optional hand-kept NOTICE credits. */
class NoticeCreditsGateTest {
    @Test
    fun `FV-05 writeNotice appends project credits and verifyLicenses compares the whole NOTICE`(
        @TempDir dir: File,
    ) {
        val fixture = LicenseFixture(dir = dir)
        fixture.artifact(artifact = "clean", license = license(name = "MIT"))
        val project = fixture.project()
        fixture.depend(project = project, coordinate = "org.knotary.fixture:clean:1.0")
        val credits = "Mermaid: MIT\nCopyright (c) Mermaid\n"
        project.write(path = LicenseCheck.NOTICE_CREDITS, text = credits)

        val written = project.gradle("writeNotice", "--offline").build()

        assertEquals(
            expected = TaskOutcome.SUCCESS,
            actual = written.task(":writeNotice")?.outcome,
            message = written.output,
        )
        assertEquals(
            expected =
                LicenseCheck.NOTICE_HEADER +
                    "\n" +
                    "# Third-party dependencies\n" +
                    "org.knotary.fixture:clean:1.0 MIT\n" +
                    LicenseCheck.NOTICE_CREDITS_HEADING +
                    "\n" +
                    credits,
            actual = project.file(path = "NOTICE").readText(),
        )
        assertEquals(
            expected = TaskOutcome.SUCCESS,
            actual =
                project
                    .gradle("verifyLicenses", "--offline")
                    .build()
                    .task(":verifyLicenses")
                    ?.outcome,
        )

        project.write(path = LicenseCheck.NOTICE_CREDITS, text = "changed\n")
        val failed = project.gradle("verifyLicenses", "--offline").buildAndFail()
        assertTrue(actual = "NOTICE is out of date" in failed.output, message = failed.output)
    }
}
