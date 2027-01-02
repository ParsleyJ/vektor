package knotary.architecture

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import knotary.buildlogic.ModuleDeclarations
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

internal object ClockReadChecks {
    /** The module whose helpers are the only clock a test may read (TS-01). */
    const val CLOCK_MODULE: String = "test-clock/"

    private val CLOCK_READ: Regex =
        Regex(
            pattern =
                """\b(?:(?:measureTimedValue|measureTimeMillis|measureNanoTime|measureTime|TimeSource\.Monotonic|""" +
                    """System\.nanoTime|System\.currentTimeMillis|Clock\.System|Clock\.system\w+|Instant\.now|""" +
                    """Local(?:Date|Time|DateTime)\.now|SystemClock\.\w+)\b|Date\(\))""",
        )

    /** `import a.b.Name as Alias`: the name, then the alias. */
    private val ALIAS: Regex =
        Regex(pattern = """^\s*import\s+(?:\w+\.)*(\w+)\s+as\s+(\w+)""", option = RegexOption.MULTILINE)

    /** `measured`, by import or full name: its times decide nothing, so only a device test may report them. */
    private val MEASURED: Regex = Regex(pattern = """\bknotary\.testclock\.measured\b""")

    /** The source sets of tests that run on a device, which no lane of the gate runs. */
    private val DEVICE_TESTS: Set<String> = setOf("androidDeviceTest", "androidInstrumentedTest", "androidTest")

    /**
     * Each clock read in a test source set outside [CLOCK_MODULE], and each `measured` outside [DEVICE_TESTS]. A name
     * counts under its import alias and in the `${ }` templates of strings; other comments and strings don't count.
     */
    fun checkClockReads(files: List<KoFileDeclaration>): List<Offence> =
        files
            .filter { ScopeHelpers.isTestFile(file = it) }
            .filterNot { ScopeHelpers.pathInRoot(file = it).startsWith(prefix = CLOCK_MODULE) }
            .flatMap { file ->
                val code = unaliased(code = Blank.strip(source = file.text, keepTemplates = true))
                val reads =
                    CLOCK_READ
                        .findAll(
                            input = code,
                        ).map { "'${it.value}' at line ${lineOf(code = code, match = it)}" }
                val measured =
                    MEASURED
                        .findAll(input = code)
                        .filterNot { ScopeHelpers.sourceSet(file = file) in DEVICE_TESTS }
                        .map { "'measured' at line ${lineOf(code = code, match = it)}: use speedTest" }
                (reads + measured).map { Offence(path = ScopeHelpers.relPath(file = file), what = it) }.toList()
            }

    /** [code] with each import alias written as the name it stands for, on the same lines. */
    private fun unaliased(code: String): String =
        ALIAS.findAll(input = code).fold(initial = code) { text, alias ->
            val (name, short) = alias.destructured
            text.replace(regex = Regex(pattern = """\b$short\b"""), replacement = name)
        }

    private fun lineOf(
        code: String,
        match: MatchResult,
    ): Int = Blank.lineOf(source = code, offset = match.range.first)
}

class ClockReadTest {
    @Test
    fun `TS-01 no test reads the clock outside the helpers of test-clock`() {
        assertNone(
            rule = "TS-01: A test reads the clock only through speedTest, giveUpAfter or, in a device test, measured",
            offences =
                ClockReadChecks.checkClockReads(
                    files = ScopeHelpers.testFiles() + ScopeHelpers.buildLogicFiles(),
                ),
            where = ".claude/rules/tests.md",
        )
    }

    @Test
    fun `TS-03 TS-01 flags each way of reading the clock in a test, and nothing in test-clock`(
        @TempDir dir: File,
    ) {
        val reads =
            listOf(
                "measureTime" to "measureTime { }",
                "measureTimedValue" to "measureTimedValue { }",
                "measureTimeMillis" to "measureTimeMillis { }",
                "measureNanoTime" to "measureNanoTime { }",
                "TimeSource.Monotonic" to "TimeSource.Monotonic.markNow()",
                "System.nanoTime" to "System.nanoTime()",
                "System.currentTimeMillis" to "System.currentTimeMillis()",
                "Clock.System" to "Clock.System.now()",
                "Instant.now" to "Instant.now()",
                "LocalDate.now" to "LocalDate.now()",
                "LocalTime.now" to "LocalTime.now()",
                "LocalDateTime.now" to "LocalDateTime.now()",
                "Clock.systemUTC" to "java.time.Clock.systemUTC()",
                "Date()" to "java.util.Date()",
                "SystemClock.uptimeMillis" to "SystemClock.uptimeMillis()",
                "System.nanoTime" to "\"tmp-\${System.nanoTime()}\"",
            )
        val code = reads.joinToString(separator = "\n") { "val a = ${it.second}" }
        val harmless =
            "// measureTime { }\nval text = \"System.nanoTime() \$name\"\nval clock = fakeClock.now()\n" +
                "val source = TestTimeSource()\nval day = LocalDate(2026, 1, 1)\n"
        write(file = dir.resolve(relative = "core-a/src/commonTest/kotlin/ReadsTest.kt"), text = code)
        write(file = dir.resolve(relative = "core-a/src/commonTest/kotlin/AliasTest.kt"), text = ALIASES)
        write(file = dir.resolve(relative = "core-a/src/commonTest/kotlin/FineTest.kt"), text = harmless)
        write(
            file = dir.resolve(relative = "core-a/src/testFixtures/kotlin/Fixture.kt"),
            text = "val a = measureTime { }",
        )
        write(file = dir.resolve(relative = "test-clock/src/commonMain/kotlin/Clock.kt"), text = code)
        write(file = dir.resolve(relative = "test-clock/src/commonTest/kotlin/ClockTest.kt"), text = code)
        writeFixture(root = dir, module = "core-a", path = "Main.kt", content = code)
        dir.resolve(relative = ModuleDeclarations.PATH).writeText(text = ":test-clock\ttier=testing\n")

        assertEquals(
            expected =
                (
                    reads.mapIndexed { index, (name, _) -> "ReadsTest.kt: '$name' at line ${index + 1}" } +
                        listOf(
                            "AliasTest.kt: 'Clock.System' at line 5",
                            "AliasTest.kt: 'TimeSource.Monotonic' at line 6",
                            "AliasTest.kt: 'Instant.now' at line 7",
                            "Fixture.kt: 'measureTime' at line 1",
                        )
                ).sorted(),
            actual = found(dir = dir, path = { it.substringAfterLast(delimiter = '/') }),
        )
    }

    @Test
    fun `TS-03 TS-01 allows measured only in a device test`(
        @TempDir dir: File,
    ) {
        val sourceSets =
            listOf("androidDeviceTest", "androidInstrumentedTest", "androidTest", "commonTest", "desktopTest")
        for (sourceSet in sourceSets) {
            write(
                file = dir.resolve(relative = "core-a/src/$sourceSet/kotlin/SpeedTest.kt"),
                text = "import knotary.testclock.measured\n\nval times = measured(tries = 3) { }\n",
            )
        }
        write(
            file = dir.resolve(relative = "core-a/src/commonTest/kotlin/FullNameTest.kt"),
            text = "val times = knotary.testclock.measured(tries = 3) { }\n",
        )
        writeFixture(root = dir, module = "core-a", path = "Main.kt", content = "")
        dir.resolve(relative = ModuleDeclarations.PATH).writeText(text = ":test-clock\ttier=testing\n")

        assertEquals(
            expected =
                listOf(
                    "commonTest/kotlin/FullNameTest.kt: 'measured' at line 1: use speedTest",
                    "commonTest/kotlin/SpeedTest.kt: 'measured' at line 1: use speedTest",
                    "desktopTest/kotlin/SpeedTest.kt: 'measured' at line 1: use speedTest",
                ),
            actual = found(dir = dir, path = { it.substringAfter(delimiter = "/src/") }),
        )
    }

    private fun found(
        dir: File,
        path: (String) -> String,
    ): List<String> =
        ClockReadChecks
            .checkClockReads(files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files)
            .map { "${path(it.path)}: ${it.what}" }
            .sorted()

    private companion object {
        const val ALIASES =
            "import java.time.Instant as Moment\nimport kotlin.time.Clock as Wall\n" +
                "import kotlin.time.TimeSource as Source\n\n" +
                "val a = Wall.System.now()\nval b = Source.Monotonic.markNow()\nval c = Moment.now()\n"
    }
}

private fun write(
    file: File,
    text: String,
) {
    file.parentFile.mkdirs()
    file.writeText(text = text)
}
