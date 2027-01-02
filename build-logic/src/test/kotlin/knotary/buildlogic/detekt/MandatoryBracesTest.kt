package knotary.buildlogic.detekt

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals

/** K-10: `detektFix` puts in the braces that `MandatoryBraces` asks for; `ktlintFormat` indents them after. */
class MandatoryBracesTest {
    @Test
    fun `the braces and line breaks go in, and nothing else changes`(
        @TempDir temp: File,
    ) {
        val file = source(temp = temp, statements = BEFORE)

        cli(dir = file.parentFile, correct = true).fix()

        assertEquals(expected = code(statements = AFTER), actual = file.readText())
        val again = cli(dir = file.parentFile, correct = false).check()
        assertEquals(
            expected = emptyList(),
            actual = again.lines().filter { ": error: " in it || "MandatoryBraces]" in it },
            message = "the corrected code",
        )
    }

    @Test
    fun `TS-03 K-10 without auto-correct each one is reported`(
        @TempDir temp: File,
    ) {
        val file = source(temp = temp, statements = "if (on) println(on) else println(!on)")

        val output = cli(dir = file.parentFile, correct = false).check()

        assertEquals(
            expected = listOf("This if has no braces.", "This else has no braces."),
            actual = MESSAGE.findAll(input = output).map { it.groupValues[1] }.toList(),
            message = output,
        )
    }

    private fun source(
        temp: File,
        statements: String,
    ): File =
        File(
            temp,
            "src/Code.kt",
        ).apply { parentFile.mkdirs() }.apply { writeText(text = code(statements = statements)) }

    private fun code(statements: String): String =
        "fun f(on: Boolean, xs: List<Int>): Int {\n    $statements\n    return 0\n}\n"

    private fun cli(
        dir: File,
        correct: Boolean,
    ): DetektCli =
        DetektCli(dir = dir, config = "knotary:\n  MandatoryBraces:\n    active: true\n    autoCorrect: $correct\n")

    private companion object {
        val MESSAGE = Regex(pattern = """(?m)^e: \S+ (.+) \[MandatoryBraces]$""")

        val BEFORE =
            """
            |if (on) println(on)
            |    val v = if (on) 1 else if (xs.isEmpty()) 2 else 3
            |    for (a in xs) for (b in xs) println(a + b)
            |    for (x in xs)
            |        println(x)
            |    while (on) { println(on) }
            |    do println(on) while (!on)
            |    if (on) {
            |        println(on)
            |    } else /* none */ println(xs)
            |    if (on) // why
            |        println(on)
            |    if (on)
            |        // why
            |        println(on)
            |    if (on) {
            |        println(on)
            |    } else // why
            |        println(xs)
            """.trimMargin()

        val AFTER =
            """
            |if (on) {
            |println(on)
            |}
            |    val v = if (on) {
            |1
            |} else if (xs.isEmpty()) {
            |2
            |} else {
            |3
            |}
            |    for (a in xs) {
            |for (b in xs) {
            |println(a + b)
            |}
            |}
            |    for (x in xs) {
            |        println(x)
            |}
            |    while (on) {
            | println(on)
            | }
            |    do {
            |println(on)
            |} while (!on)
            |    if (on) {
            |        println(on)
            |    } else /* none */ {
            |println(xs)
            |}
            |    if (on) { // why
            |        println(on)
            |}
            |    if (on) {
            |        // why
            |        println(on)
            |}
            |    if (on) {
            |        println(on)
            |    } else { // why
            |        println(xs)
            |}
            """.trimMargin()
    }
}
