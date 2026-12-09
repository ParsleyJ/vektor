package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.writeSvg
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/** Files that must round-trip, so the test cannot pass by skipping everything (ADR-0027 §5). */
private const val ROUND_TRIP_FLOOR = 900

/**
 * ADR-0027 §5: every resvg-suite file the writer handles without an issue
 * parses back to an equal document. Files that raise a writer issue are
 * outside the supported subset and are skipped.
 */
class SvgWriterCorpusRoundTripTest {
    @Test
    fun `resvg suite files the writer supports round-trip to equal documents`() {
        val suite = File("../vektor-render/test-resources/resvg-suite/tests")
        assertTrue(suite.isDirectory, "missing ${suite.absolutePath}")
        val files =
            suite
                .walkTopDown()
                .filter { it.extension == "svg" }
                .sorted()
                .toList()
        val failures = mutableListOf<String>()
        var roundTripped = 0
        runBlocking {
            for (file in files) {
                val first = runCatching { VektorParser.parse(file.readText()).doc }.getOrNull() ?: continue
                val written = writeSvg(first)
                if (written.issues.isNotEmpty()) {
                    continue
                }
                val second = VektorParser.parse(written.svg).doc
                if (first.structure() == second.structure()) {
                    roundTripped++
                } else {
                    failures += file.path
                }
            }
        }
        assertTrue(failures.isEmpty(), "${failures.size} files changed on round trip:\n${failures.joinToString("\n")}")
        assertTrue(roundTripped >= ROUND_TRIP_FLOOR, "only $roundTripped of ${files.size} files round-tripped")
    }
}
