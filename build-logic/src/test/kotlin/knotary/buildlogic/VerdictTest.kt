package knotary.buildlogic

import knotary.buildlogic.rules.judgmentCase
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

class VerdictTest {
    @Test
    fun `TS-03 GV-01 findings task rejects missing or blank inputs`(
        @TempDir dir: File,
    ) {
        val project = lanes(dir = dir)
        val repository = File(System.getProperty("knotary.repository"))
        val script = File(repository, "architecture-tests/build.gradle.kts").readText()
        val task =
            script
                .substringAfter(
                    delimiter = "tasks.register<Test>(\"verdictFindings\") {",
                ).substringBefore(delimiter = "\n}\n")
        project.write(
            path = "build.gradle.kts",
            text = "plugins { java }\ntasks.register<Test>(\"verdictFindings\") {$task\n}",
        )
        project.write(path = "src/test/java/Fixture.java", text = "public class Fixture {}")
        val values =
            mapOf(
                "KNOTARY_VERDICT_RULE" to "K-06",
                "KNOTARY_VERDICT_PLACE" to "file",
                "KNOTARY_VERDICT_FINDINGS" to "output",
            )
        for (name in values.keys) {
            for (value in listOf(null, "  ")) {
                val environment =
                    values - name +
                        if (value == null) {
                            emptyMap()
                        } else {
                            mapOf(pair = name to value)
                        }
                val output = project.gradle("verdictFindings", environment = environment).buildAndFail().output
                assertContains(charSequence = output, other = name)
            }
        }
    }

    @Test
    fun `TS-03 GV-01 case can be captured without writing a verdict`(
        @TempDir dir: File,
    ) {
        val project = lanes(dir = dir)
        project.write(path = "sample.kt", text = "class Sample")
        val output = project.gradle("verdict", "--rule", "K-06", "--place", "sample.kt").build().output
        assertContains(charSequence = output, other = "case:")
    }

    @Test
    fun `TS-03 GV-01 a stale case cannot write a verdict`(
        @TempDir dir: File,
    ) {
        val project = lanes(dir = dir)
        project.write(path = "sample.kt", text = "class Sample")
        val output =
            project
                .gradle(
                    "verdict",
                    "--rule",
                    "K-06",
                    "--place",
                    "sample.kt",
                    "--reason",
                    "finding",
                    "--case",
                    "000000000000",
                ).buildAndFail()
                .output
        assertContains(charSequence = output, other = "case must be judged again")
    }

    @Test
    fun `TS-03 GV-01 verdict refuses a rule without a judgment trigger`(
        @TempDir dir: File,
    ) {
        val project = lanes(dir = dir)
        val output =
            project
                .gradle("verdict", "--rule", "K-02", "--place", "sample.kt", "--reason", "finding")
                .buildAndFail()
                .output
        assertContains(charSequence = output, other = "K-02")
        assertContains(charSequence = output, other = "judgment trigger")
    }

    @Test
    fun `TS-03 GV-01 verdict writes the exact count from the trigger`(
        @TempDir dir: File,
    ) {
        val project = lanes(dir = dir, ":architecture-tests")
        project.write(path = "sample.kt", text = "class Sample")
        project.write(
            path = "gradlew",
            text = "#!/bin/sh\nprintf 'Zmlyc3Q=\\nc2Vjb25k\\n' > \"\$KNOTARY_VERDICT_FINDINGS\"\n",
        )
        project.file(path = "gradlew").setExecutable(true)
        val ledger = "architecture-tests/src/test/kotlin/knotary/architecture/KnownEntries.kt"
        project.write(
            path = ledger,
            text =
                "package knotary.architecture\npublic object KnownEntries {\n" +
                    "    public val byRule: Map<String, Known> = emptyMap()\n}\n",
        )
        val hash = judgmentCase(root = dir, rule = "K-06", place = "sample.kt")
        project
            .gradle(
                "verdict",
                "--rule",
                "K-06",
                "--place",
                "sample.kt",
                "--reason",
                "finding",
                "--case",
                hash,
            ).build()
        val written = project.file(path = ledger).readText()
        assertContains(charSequence = written, other = "count = 2")
        assertContains(charSequence = written, other = "approved by judge:knotary-arch-decision-judge")
        assertEquals(expected = 1, actual = Regex(pattern = """"sample\.kt"""").findAll(input = written).count())
    }
}
