package knotary.buildlogic

import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DetektTasksTest {
    /** `FV-04`: a rule that is switched on but never fires says that all is well, and nobody notices. */
    @Test
    fun `TS-03 CT-02 CT-04 GL-01 K-09 K-12 K-14 KMP-01 every active rule finds its planted offence and nothing else`(
        @TempDir dir: File,
    ) {
        val project = TestProject(dir = dir, "planted")

        val output = project.gradle(":planted:detekt").buildAndFail().output

        val report = project.file(path = "planted/build/reports/detekt/detekt.txt")
        assertTrue(actual = report.exists(), message = output)
        val lines = report.readLines()
        val found =
            lines
                .mapNotNull { FINDING.find(input = it)?.destructured }
                .map { (file, line, rule) ->
                    "$file:$line $rule"
                }.sorted()
        assertEquals(
            expected = planted(module = project.file(path = "planted")).joinToString(separator = "\n"),
            actual = found.joinToString(separator = "\n"),
        )
        assertEquals(
            expected = emptyList(),
            actual = lines.filter { FINDING.containsMatchIn(input = it) && !LABEL.containsMatchIn(input = it) },
            message = "findings without their rule ID (K-18)",
        )
        assertTrue(actual = lines.any { "CyclomaticComplexMethod" in it && "[K-18 allowedComplexity=14]" in it })
        val config = project.file(path = "config/detekt/detekt.yml").readText()
        val switchedOn = SWITCHED_ON.findAll(input = config).map { it.groupValues[1] }.toSet()
        assertEquals(
            expected = emptySet(),
            actual = switchedOn - found.map { it.substringAfter(delimiter = ' ') }.toSet(),
            message = "rules without an offence",
        )
        val calls =
            config
                .substringAfter(
                    delimiter = "ForbiddenMethodCall:",
                ).substringBefore(delimiter = "\n# ---")
                .lines()
                .filter { "- value:" in it }
        val unfired =
            calls.map { it.substringAfter(delimiter = '\'').substringBefore(delimiter = '\'') }.filterNot { call ->
                lines.any { "`$call`" in it }
            }
        assertEquals(expected = emptyList(), actual = unfired, message = "forbidden calls that nothing finds")

        // it reads what detektRules writes, to label what it can't fix as detekt does: without, it would fail
        project.gradle(":planted:detektFix").build()
        project.gradle(":planted:detekt").buildAndFail()

        assertEquals(
            expected = emptyList(),
            actual =
                report.readLines().filter { "NamedCallArguments" in it || " MandatoryBraces: " in it },
            message = "left after detektFix",
        )
    }

    /** `FV-04`: without libraries Detekt knows no types. The rules that need them would rest, and nobody would see. */
    @Test
    fun `a compilation without its libraries fails`(
        @TempDir dir: File,
    ) {
        val project = TestProject(dir = dir, "planted")
        project.file(path = "planted/build.gradle.kts").appendText(
            text =
                """
                gradle.projectsEvaluated {
                    tasks.named<knotary.buildlogic.DetektRun>("detektCommonMain") { libraries.setFrom() }
                }
                """.trimIndent(),
        )

        val output = project.gradle(":planted:detektCommonMain").buildAndFail().output

        assertTrue(actual = "Detekt has no libraries" in output, message = output)
    }

    /**
     * `FV-04` `K-03`: Detekt loads no compiler plugins (detekt#7531), so a generated `Foo.serializer()` is
     * unresolved to it, and the failure names the library function that does resolve.
     */
    @Test
    fun `a generated serializer call fails Detekt with the hint to write the library function`(
        @TempDir dir: File,
    ) {
        val project = TestProject(dir = dir, "serialization")
        project.write(
            path = "serialization/src/main/kotlin/serialization/Foo.kt",
            text =
                """
                package serialization

                import kotlinx.serialization.KSerializer
                import kotlinx.serialization.Serializable

                @Serializable
                class Foo(val name: String)

                fun generated(): KSerializer<Foo> = Foo.serializer()
                """.trimIndent(),
        )
        // the serialization plugin generates serializer(), so the module compiles as it stands
        project.gradle(":serialization:compileKotlin").build()

        val output = project.gradle(":serialization:detekt").buildAndFail().output

        assertTrue(actual = "Detekt can't read this code as the compiler does" in output, message = output)
        assertTrue(actual = "unresolved reference 'serializer'" in output, message = output)
        assertTrue(actual = SERIALIZER_HINT in output, message = output)
        assertTrue(actual = "→ .claude/rules/kotlin-contracts.md" in output, message = output)
    }

    /**
     * `FV-04` `K-03`: the library function resolves, so Detekt reads the code and K-03 reports the unnamed argument.
     */
    @Test
    fun `the library serializer function resolves and K-03 reports the unnamed arguments`(
        @TempDir dir: File,
    ) {
        val project = TestProject(dir = dir, "serialization")
        project.write(
            path = "serialization/src/main/kotlin/serialization/Foo.kt",
            text =
                """
                package serialization

                import kotlinx.serialization.KSerializer
                import kotlinx.serialization.Serializable
                import kotlinx.serialization.serializer

                @Serializable
                class Foo(val name: String)

                fun describe(serializer: KSerializer<Foo>, foo: Foo): String =
                    serializer.descriptor.serialName + foo.name

                fun use(): String = describe(serializer<Foo>(), Foo(name = "a"))
                """.trimIndent(),
        )

        val output = project.gradle(":serialization:detekt").buildAndFail().output

        assertTrue(actual = "Detekt can't read this code" !in output, message = output)
        val report = project.file(path = "serialization/build/reports/detekt/detekt.txt").readText()
        assertTrue(actual = "NamedCallArguments" in report, message = report)
        assertTrue(actual = "[K-03]" in report, message = report)
    }

    /** `FV-04`: only the serializer line earns the hint; any other compiler error gets the plain failure. */
    @Test
    fun `an unrelated compiler error gets no hint`(
        @TempDir dir: File,
    ) {
        val project = TestProject(dir = dir, "serialization")
        project.write(
            path = "serialization/src/main/kotlin/serialization/Broken.kt",
            text =
                """
                package serialization

                fun broken(): String = missing()
                """.trimIndent(),
        )
        // the compilation fails on this file, so the run is asked for without it: Detekt still reads the file
        val output =
            project.gradle(":serialization:detektCompileKotlin", "-x", "compileKotlin").buildAndFail().output

        assertTrue(actual = "Detekt can't read this code as the compiler does" in output, message = output)
        assertTrue(actual = "unresolved reference 'missing'" in output, message = output)
        assertTrue(actual = SERIALIZER_HINT !in output, message = output)
    }

    /** Kotlin 2.5's unnamed local variables compile without a flag, and Detekt's compiler must read them too. */
    @Test
    fun `Detekt reads an unnamed local variable`(
        @TempDir dir: File,
    ) {
        val project = TestProject(dir = dir, "serialization")
        project.write(
            path = "serialization/src/main/kotlin/serialization/Unnamed.kt",
            text =
                """
                package serialization

                fun produce(value: Int): Int = value + 1

                fun discard(value: Int) {
                    val _ = produce(value = value)
                }
                """.trimIndent() + "\n",
        )

        val result = project.gradle(":serialization:detekt").run()

        assertEquals(
            expected = TaskOutcome.SUCCESS,
            actual = result.task(":serialization:detekt")?.outcome,
            message = result.output,
        )
        assertTrue(actual = "Detekt can't read this code" !in result.output, message = result.output)
    }

    /** GL-01 writes `is Round -> Unit`. In braces it's a value that nobody uses, which the compiler refuses. */
    @Test
    fun `ktlint puts no braces around a branch that does nothing`(
        @TempDir dir: File,
    ) {
        val project = TestProject(dir = dir, "planted")
        val file = project.file(path = "planted/src/commonMain/kotlin/planted/Sealed.kt")
        val before = file.readText()

        project.gradle(":planted:ktlintFormat").run()

        assertEquals(
            expected = before.replace(oldValue = "          else -> 0\n", newValue = "        else -> 0\n"),
            actual = file.readText(),
        )
    }

    /**
     * GL-03: ktlint judges code, `LongComments` the comments. Both let a line be that holds only a string, and
     * what is long or oddly named in a committed generated file (GV-03).
     */
    @Test
    fun `ktlint finds a long line of code, not a long string`(
        @TempDir dir: File,
    ) {
        val project = TestProject(dir = dir, "planted")
        val lines = project.file(path = "planted/src/commonMain/kotlin/planted/Lines.kt").readLines()

        val output = project.gradle(":planted:ktlintCheck").buildAndFail().output

        val found =
            Regex(pattern = """Lines\.kt:(\d+):\d+: .*max-line-length""")
                .findAll(input = output)
                .map { it.groupValues[1].toInt() }
                .toList()
        assertEquals(
            expected =
                listOf(
                    element =
                        lines.indexOfFirst { "fun longLine" in it } + 1,
                ),
            actual = found,
            message = output,
        )
        assertTrue(actual = Regex(pattern = """Style\.kt:\d+:\d+: .*class-naming""") in output, message = output)
        assertTrue(actual = "generated/" !in output, message = output)
        assertEquals(
            expected = listOf(element = "Lines.kt:${lines.indexOf(element = "import kotlin.math.abs") + 1}"),
            actual = UNUSED.findAll(input = output).map { it.groupValues[1] }.toList(),
            message = output,
        )
    }

    /** GL-03: the edit lane (FV-06) takes out an unused import, and leaves the imports that are used. */
    @Test
    fun `ktlintFormat takes out an unused import, and only that one`(
        @TempDir dir: File,
    ) {
        val project = TestProject(dir = dir, "planted")
        val lines = project.file(path = "planted/src/commonMain/kotlin/planted/Lines.kt")
        val runtime = project.file(path = "planted/src/commonMain/kotlin/planted/Runtime.kt")
        val imports = runtime.readLines().filter { it.startsWith(prefix = "import ") }

        project.gradle(":planted:ktlintFormat").run()

        assertTrue(actual = "import kotlin.math.abs" !in lines.readText(), message = lines.readText())
        assertEquals(expected = imports, actual = runtime.readLines().filter { it.startsWith(prefix = "import ") })
    }

    private fun planted(module: File): List<String> =
        module
            .walk()
            .filter { it.extension == "kt" }
            .flatMap { file ->
                file.readLines().withIndex().flatMap { (index, line) ->
                    val rules =
                        OFFENCES
                            .find(input = line)
                            ?.groupValues
                            ?.get(index = 1)
                            ?.split(" ")
                            .orEmpty()
                    rules.map { "${file.relativeTo(base = module)}:${index + 1} $it" }
                }
            }.sorted()
            .toList()

    private companion object {
        const val SERIALIZER_HINT = "Detekt can't see compiler-plugin code (detekt#7531)"
        val FINDING = Regex(pattern = """^(\S+\.kt):(\d+):\d+ ([\w/]+): """)
        val LABEL = Regex(pattern = """ \[[A-Z]{1,4}-\d{2}( \w+=[\d.]+)*] → \.claude/rules/[\w-]+\.md$""")
        val SWITCHED_ON = Regex(pattern = """(?m)^  ([\w/]+):.*\n    active: true""")
        val UNUSED = Regex(pattern = """(\w+\.kt:\d+):\d+: Unused import""")
        val OFFENCES = Regex(pattern = """\S.* // ((?:[A-Z][a-z]+[A-Z][\w/]+ ?)+)$""")
    }
}
