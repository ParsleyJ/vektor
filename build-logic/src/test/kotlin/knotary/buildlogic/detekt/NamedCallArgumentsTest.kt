package knotary.buildlogic.detekt

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertContains
import kotlin.test.assertEquals

class NamedCallArgumentsTest {
    @Test
    fun `TS-03 K-03 every argument gets its name and nothing else changes`(
        @TempDir temp: File,
    ) {
        assertCorrected(
            temp = temp,
            "two(1, \"a\")" to "two(first = 1, second = \"a\")",
            "two(/* one */ 1, /* two */ \"b\") // end" to "two(/* one */ first = 1, /* two */ second = \"b\") // end",
            "two(\n        1, // the first\n        \"c\",\n    )" to
                "two(\n        first = 1, // the first\n        second = \"c\",\n    )",
            "two(first = 1, \"d\")" to "two(first = 1, second = \"d\")",
            "two((1), if (true) \"a\" else \"b\")" to "two(first = (1), second = if (true) \"a\" else \"b\")",
            "two(@Suppress(\"X\") 1, here@ \"b\")" to "two(first = @Suppress(\"X\") 1, second = here@ \"b\")",
            "println(\"x \${two(1, \"in\")} y\")" to "println(message = \"x \${two(first = 1, second = \"in\")} y\")",
            "odd(1, 2, 3)" to "odd(`in` = 1, `two words` = 2, value = 3)",
            "two(1, \"a\").let { check(it !in listOf(\"b\", \"c\")) }" to
                "two(first = 1, second = \"a\").let { check(value = it !in listOf(\"b\", \"c\")) }",
            "Child(1)" to "Child(x = 1)",
            "object : Base(2) {}" to "object : Base(a = 2) {}",
            "Regex(\"a\").replace(\"a\", \"b\")" to
                "Regex(pattern = \"a\").replace(input = \"a\", replacement = \"b\")",
        )
    }

    @Test
    fun `varargs, trailing lambdas, function values, Java, infix calls and parameters with two names take no names`(
        @TempDir temp: File,
    ) {
        assertCorrected(
            temp = temp,
            "many(1, \"a\", \"b\")" to "many(first = 1, \"a\", \"b\")",
            "many(1, *arrayOf(\"a\", \"b\"))" to "many(first = 1, *arrayOf(\"a\", \"b\"))",
            "listOf(1, 2)" to "listOf(1, 2)",
            "listOf(1 !in listOf(2, 3), true)" to "listOf(1 !in listOf(2, 3), true)",
            "block(2) { it + 1 }" to "block(times = 2) { it + 1 }",
            "block(2, { it * 2 })" to "block(times = 2, body = { it * 2 })",
            "f(1, \"a\")" to "f(1, \"a\")",
            "f.invoke(1, \"a\")" to "f.invoke(1, \"a\")",
            "named(1, \"a\")" to "named(1, \"a\")",
            "named.invoke(1, \"a\")" to "named.invoke(1, \"a\")",
            "val add = { name: String, by: Int -> name + by }; add(\"a\", 1)" to
                "val add = { name: String, by: Int -> name + by }; add(\"a\", 1)",
            "Holder(named).action(1, \"a\")" to "Holder(action = named).action(1, \"a\")",
            "java.math.BigDecimal(\"1\").add(java.math.BigDecimal.ONE)" to
                "java.math.BigDecimal(\"1\").add(java.math.BigDecimal.ONE)",
            "both.sum(1, 2)" to "both.sum(1, same = 2)",
            "1 shl 2" to "1 shl 2",
            "1.shl(2)" to "1.shl(bitCount = 2)",
        )
    }

    @Test
    fun `constructors that call another one and enum entries get names`(
        @TempDir temp: File,
    ) {
        val file =
            source(
                temp = temp,
                text =
                    "class A(val a: Int) { constructor(t: String) : this(t.length) }\n" +
                        "enum class E(val c: Int) { X(1) }\n",
            )

        cli(file = file).fix()

        assertEquals(
            expected =
                "class A(val a: Int) { constructor(t: String) : this(a = t.length) }\n" +
                    "enum class E(val c: Int) { X(c = 1) }\n",
            actual = file.readText(),
        )
    }

    @Test
    fun `a call that can't be understood is reported and left alone`(
        @TempDir temp: File,
    ) {
        val file = source(temp = temp, text = "val a = missing(1)\n")

        val output = cli(file = file).fix()

        assertContains(charSequence = output, other = "Can't tell the names of these arguments, so they need yours: 1")
        assertEquals(expected = "val a = missing(1)\n", actual = file.readText())
    }

    private fun assertCorrected(
        temp: File,
        vararg calls: Pair<String, String>,
    ) {
        val file = source(temp = temp, text = code(calls = calls.map { it.first }))

        cli(file = file).fix()

        assertEquals(expected = code(calls = calls.map { it.second }), actual = file.readText())
        val again = cli(file = file).check()
        assertEquals(
            expected = emptyList(),
            actual =
                again.lines().filter {
                    ": error: " in it ||
                        "NamedCallArguments]" in it
                },
            message = "the corrected code",
        )
    }

    private fun source(
        temp: File,
        text: String,
    ): File = File(temp, "src/Code.kt").apply { parentFile.mkdirs() }.apply { writeText(text = text) }

    private fun cli(file: File): DetektCli =
        DetektCli(
            dir = file.parentFile,
            config = "knotary:\n  NamedCallArguments:\n    active: true\n    autoCorrect: true\n",
        )

    private fun code(calls: List<String>): String =
        """
        |fun two(first: Int, second: String): String = second + first
        |fun many(first: Int, vararg rest: String): Int = first + rest.size
        |fun odd(`in`: Int, `two words`: Int, value: Int): Int = `in` + `two words` + value
        |fun block(times: Int, body: (Int) -> Int): Int = body(times)
        |open class Base(val a: Int)
        |class Child(x: Int) : Base(a = x)
        |class Holder(val action: (count: Int, text: String) -> Unit)
        |interface Left { fun sum(a: Int, same: Int): Int }
        |interface Right { fun sum(b: Int, same: Int): Int }
        |interface Both : Left, Right
        |fun use(f: (Int, String) -> Unit, named: (count: Int, text: String) -> Unit, both: Both) {
        |    ${calls.joinToString(separator = "\n    ")}
        |}
        |
        """.trimMargin()
}
