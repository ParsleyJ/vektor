package com.parsleyj.vektor.parser.internal.inbound.svg.xml

import com.parsleyj.vektor.core.SourceLoc
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Characterization tests for [sourceLocFor] — the pure
 * `(xml: String, pos: Int) -> SourceLoc` byte-offset-to-line/column
 * converter. These PIN the function's CURRENT behaviour (1-based
 * line/column, `pos` clamped to `xml.length`, the char at `pos` itself
 * NOT consumed because the count loop is `0 until end`). No production
 * change accompanies them.
 *
 * Note: despite the file name `SourceMap.kt`, there is no `SourceMap`
 * type — only this free function. The test class name follows the
 * issue's acceptance criterion; it exercises the function directly.
 */
class SourceMapTest {
    private val table: List<Triple<String, String, Pair<Int, SourceLoc>>> =
        listOf(
            Triple("start of input", "abc\ndef", 0 to SourceLoc(1, 1)),
            Triple("mid first line", "abc\ndef", 2 to SourceLoc(1, 3)),
            // The '\n' at index 3 is NOT consumed yet (loop is 0 until end),
            // so the location is still on line 1 at the column of the '\n'.
            Triple("at the newline char", "abc\ndef", 3 to SourceLoc(1, 4)),
            // The '\n' (index 3) IS consumed → line bumped, column reset to 1.
            Triple("first char of second line", "abc\ndef", 4 to SourceLoc(2, 1)),
            Triple("mid second line", "abc\ndef", 6 to SourceLoc(2, 3)),
            Triple("multi-line deep (last char)", "a\nbb\nccc", 7 to SourceLoc(3, 3)),
            Triple("empty string at pos 0", "", 0 to SourceLoc(1, 1)),
            // pos == length: just past the end, no clamp needed.
            Triple("pos equals length", "abc", 3 to SourceLoc(1, 4)),
            // pos > length: clamped to length 3 → same as pos==length.
            Triple("pos beyond length is clamped", "abc", 99 to SourceLoc(1, 4)),
            // Negative pos: end is negative → loop body never runs → (1,1).
            Triple("negative pos yields origin", "abc\ndef", -5 to SourceLoc(1, 1)),
            // Two newlines consumed before index 2 → line 3, column 1.
            Triple("consecutive newlines", "\n\nx", 2 to SourceLoc(3, 1)),
        )

    @Test
    fun `sourceLocFor pins current line and column behaviour`() {
        for (case in table) {
            val posToExpected = case.third
            assertEquals(posToExpected.second, sourceLocFor(case.second, posToExpected.first), case.first)
        }
    }
}
