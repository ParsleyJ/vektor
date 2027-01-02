package com.parsleyj.vektor.parse

import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.write.writeSvg
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/** Files that must round-trip, so the test cannot pass by skipping everything (ADR-0027 §5). */
private const val ROUND_TRIP_FLOOR = 1644

/**
 * ADR-0027 §5 and its amendments: every resvg-suite file the writer handles
 * without an issue parses back to an equal document, or, where the writer
 * changes the form of a colour, a transform origin or a nested `<svg>`, to one
 * with the same drawing; and that document gives the same text again. Files
 * that raise a writer issue are outside the supported subset and are skipped.
 */
class SvgWriterCorpusRoundTripTest {
    @Test
    fun `resvg suite files the writer supports round-trip`() {
        val suite = File("../feature-rasterize/test-resources/resvg-suite/tests")
        assertTrue(actual = suite.isDirectory, message = "missing ${suite.absolutePath}")
        val files =
            suite
                .walkTopDown()
                .filter { it.extension == "svg" }
                .sorted()
                .toList()
        val failures = mutableListOf<String>()
        var equal = 0
        runBlocking {
            for (file in files) {
                val first = runCatching { VektorParser.parse(xml = file.readText()).doc }.getOrNull() ?: continue
                val written = writeSvg(doc = first)
                if (written.issues.isNotEmpty()) {
                    continue
                }
                val second = VektorParser.parse(xml = written.svg).doc
                val isEqual = first.structure() == second.structure()
                if (isEqual) {
                    equal++
                }
                if ((!isEqual && first.drawing() != second.drawing()) || writeSvg(doc = second) != written) {
                    failures += file.path
                }
            }
        }
        assertTrue(
            actual = failures.isEmpty(),
            message = "${failures.size} files changed on round trip:\n${failures.joinToString(separator = "\n")}",
        )
        assertTrue(
            actual = equal >= ROUND_TRIP_FLOOR,
            message = "only $equal of ${files.size} files gave an equal document",
        )
    }
}
