package knotary.buildlogic.detekt

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** K-08: no destructuring in `:domain`, except a `for` loop or a lambda over a `Map.Entry`. */
class DomainDestructuringTest {
    @Test
    fun `TS-03 K-08 every destructuring form is reported`(
        @TempDir temp: File,
    ) {
        val file = source(temp = temp, text = OFFENCES)

        val output = cli(dir = file.parentFile).check()

        val found = findings(output = output)
        assertEquals(expected = markedLines(text = OFFENCES), actual = found.map { it.line }, message = output)
        assertTrue(actual = found.all { "K-08: no destructuring in :domain" in it.message }, message = output)
    }

    @Test
    fun `TS-03 K-08 a for loop or a lambda over a Map Entry passes, and a when condition is no lambda`(
        @TempDir temp: File,
    ) {
        val file = source(temp = temp, text = CLEAN)

        val output = cli(dir = file.parentFile).check()

        assertEquals(expected = emptyList(), actual = findings(output = output), message = output)
    }

    @Test
    fun `TS-03 K-08 only the files of a domain module are checked`(
        @TempDir temp: File,
    ) {
        val root = File(temp, "module")
        val domain = File(root, "domain/src/commonMain/kotlin/domain/Value.kt")
        val other = File(root, "in-presentation/src/commonMain/kotlin/ui/Value.kt")
        for ((file, name) in listOf(domain to "domain", other to "ui")) {
            file.parentFile.mkdirs()
            file.writeText(
                text =
                    """
                    |package $name
                    |
                    |fun size(pair: Pair<Int, Int>): Int {
                    |    val (a, b) = pair
                    |    return a + b
                    |}
                    """.trimMargin(),
            )
        }

        val output =
            DetektCli(
                dir = root,
                config = "knotary:\n  DomainDestructuring:\n    active: true\n    includes: ['**/domain/src/**']\n",
            ).check()

        assertEquals(
            expected = listOf(element = 4),
            actual = findings(output = output).map { it.line },
            message = output,
        )
        assertTrue(
            actual =
                findings(output = output)
                    .single()
                    .path
                    .endsWith(suffix = "domain/src/commonMain/kotlin/domain/Value.kt"),
            message = output,
        )
    }

    private fun source(
        temp: File,
        text: String,
    ): File = File(temp, "src/Code.kt").apply { parentFile.mkdirs() }.apply { writeText(text = text) }

    private fun cli(dir: File): DetektCli =
        DetektCli(dir = dir, config = "knotary:\n  DomainDestructuring:\n    active: true\n")

    private fun findings(output: String): List<Found> =
        FINDING
            .findAll(input = output)
            .map {
                Found(
                    path = it.groupValues[1],
                    line = it.groupValues[2].toInt(),
                    message = it.groupValues[4],
                )
            }.toList()

    private fun markedLines(text: String): List<Int> =
        text
            .lines()
            .withIndex()
            .filter { (_, line) -> "// DomainDestructuring" in line }
            .map { (index, _) -> index + 1 }

    private data class Found(
        val path: String,
        val line: Int,
        val message: String,
    )

    private companion object {
        val FINDING = Regex(pattern = """(?m)^e: (.+):(\d+):(\d+) (.+) \[DomainDestructuring]$""")

        val OFFENCES =
            """
            |package domain
            |
            |class Value {
            |    fun forms(
            |        pair: Pair<Int, Int>,
            |        rows: List<Pair<Int, Int>>,
            |    ): Int {
            |        val (width, height) = pair // DomainDestructuring
            |        val (only) = pair // DomainDestructuring
            |        val [squareA, squareB] = pair // DomainDestructuring
            |        val (typedWidth: Int, typedHeight: Int) = pair // DomainDestructuring
            |        val ( // DomainDestructuring
            |            multiA,
            |            multiB,
            |        ) = pair
            |        for ((a, b) in rows) { println(a + b) } // DomainDestructuring
            |        for ([a, b] in rows) { println(a + b) } // DomainDestructuring
            |        for ((item) in rows) { println(item) } // DomainDestructuring
            |        rows.map { (a, b) -> a + b } // DomainDestructuring
            |        rows.map { [a, b] -> a + b } // DomainDestructuring
            |        rows.fold(0) { acc, (a, b) -> acc + a + b } // DomainDestructuring
            |        rows.forEachIndexed { i, (a, b) -> println(i + a + b) } // DomainDestructuring
            |        rows.fold(0) { acc, (a, b), -> acc + a + b } // DomainDestructuring
            |        val destructured = pair.also { (a, b) -> println(a + b) } // DomainDestructuring
            |        val firstDestructured = withPair { (a, b), c -> a + b + c } // DomainDestructuring
            |        return width + height + only + squareA + squareB + typedWidth + typedHeight + multiA + multiB +
            |            destructured.first + firstDestructured
            |    }
            |
            |    fun withPair(block: (Pair<Int, Int>, Int) -> Int): Int = block(Pair(1, 2), 3)
            |
            |    fun first(rows: List<Pair<Int, Int>>): Int {
            |        var sum = 0
            |        for ((x, y) in rows) { sum += x + y } // DomainDestructuring
            |        return sum
            |    }
            |
            |    fun second(rows: Map<String, Int>): Int {
            |        var sum = 0
            |        for ((x, y) in rows) { sum += y }
            |        return sum
            |    }
            |}
            """.trimMargin()

        val CLEAN =
            """
            |package domain
            |
            |data class Note(val id: String)
            |
            |class Node(val uniforms: Map<String, Int>) {
            |    fun uniforms(): Map<String, Int> = uniforms
            |}
            |
            |class Value {
            |    val scores: Map<String, Int> = mapOf()
            |
            |    fun total(
            |        map: Map<String, Int>,
            |        notes: List<Note>,
            |        node: Node,
            |        ready: Boolean,
            |    ): Int {
            |        var sum = 0
            |        for ((k, v) in map) { sum += v }
            |        for ((name, points) in scores) { sum += points }
            |        for ((k, v) in map.entries) { sum += v }
            |        for ((k, v) in mapOf("a" to 1)) { sum += v }
            |        val byId = notes.associateBy { it.id }
            |        for ((id, note) in byId) { println(id + note) }
            |        val grouped = notes.groupBy { it.id }
            |        for ((id, list) in grouped) { println(id + list) }
            |        for ((name, values) in node.uniforms) { sum += values }
            |        for ((name, values) in node.uniforms()) { sum += values }
            |        for ((k, v) in map.entries.asSequence()) { sum += v }
            |        map.forEach { (k, v) -> println(k + v) }
            |        map.forEach { (k) -> println(k) }
            |        map.mapValues { (k, v) -> k.length + v }
            |        map.mapKeys { (k, v) -> k.length + v }
            |        map.entries.forEach { (k, v) -> println(k + v) }
            |        node.uniforms.forEach { (name, values) -> println(name + values) }
            |        map
            |            .entries
            |            .forEach { (k, v) ->
            |                println(k + v)
            |            }
            |        when {
            |            (ready) -> println()
            |            else -> println()
            |        }
            |        val plain = listOf(1).map { it + 1 }
            |        val folded = listOf(1).fold(0) { acc, value -> acc + value }
            |        val pair: Pair<Int, Int> = 1 to 2
            |        return sum + plain.size + folded + pair.first
            |    }
            |}
            """.trimMargin()
    }
}
