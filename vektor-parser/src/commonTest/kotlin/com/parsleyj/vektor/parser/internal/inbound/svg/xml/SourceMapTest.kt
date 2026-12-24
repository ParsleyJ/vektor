package com.parsleyj.vektor.parser.internal.inbound.svg.xml

import com.parsleyj.vektor.core.SourceLoc
import kotlin.test.Test
import kotlin.test.assertEquals

/** The line and column (from 1) of a position; the character at the position is not counted. */
class SourceMapTest {
    private val table: List<Triple<String, String, Pair<Int, SourceLoc>>> =
        listOf(
            Triple("start of input", "abc\ndef", 0 to SourceLoc(1, 1)),
            Triple("mid first line", "abc\ndef", 2 to SourceLoc(1, 3)),
            // A '\n' is the last character of its line.
            Triple("at the newline char", "abc\ndef", 3 to SourceLoc(1, 4)),
            Triple("first char of second line", "abc\ndef", 4 to SourceLoc(2, 1)),
            Triple("mid second line", "abc\ndef", 6 to SourceLoc(2, 3)),
            Triple("multi-line deep (last char)", "a\nbb\nccc", 7 to SourceLoc(3, 3)),
            Triple("empty string at pos 0", "", 0 to SourceLoc(1, 1)),
            // pos == length: just past the end, no clamp needed.
            Triple("pos equals length", "abc", 3 to SourceLoc(1, 4)),
            // pos > length: clamped to length 3 → same as pos==length.
            Triple("pos beyond length is clamped", "abc", 99 to SourceLoc(1, 4)),
            Triple("negative pos yields origin", "abc\ndef", -5 to SourceLoc(1, 1)),
            Triple("consecutive newlines", "\n\nx", 2 to SourceLoc(3, 1)),
            Triple("after a trailing newline", "abc\n", 4 to SourceLoc(2, 1)),
            // A '\r' counts as a character of its line.
            Triple("at the carriage return", "abc\r\ndef", 3 to SourceLoc(1, 4)),
            Triple("at the newline after it", "abc\r\ndef", 4 to SourceLoc(1, 5)),
            Triple("line after a carriage return", "abc\r\ndef", 5 to SourceLoc(2, 1)),
        )

    @Test
    fun `a position is found on its line`() {
        for (case in table) {
            val posToExpected = case.third
            assertEquals(posToExpected.second, SourceMap(case.second).locationOf(posToExpected.first), case.first)
        }
    }

    @Test
    fun `the text is read once and only for the first position`() {
        val text = CountingText("ab\n".repeat(100))
        val map = SourceMap(text)
        assertEquals(0, text.reads)
        for (line in listOf(100, 1, 50, 100, 2)) {
            assertEquals(SourceLoc(line, 2), map.locationOf((line - 1) * 3 + 1))
        }
        assertEquals(text.length, text.reads)
    }
}

/** A text that counts how many of its characters were read. */
private class CountingText(
    private val text: String,
) : CharSequence by text {
    var reads = 0

    override fun get(index: Int): Char {
        reads++
        return text[index]
    }
}
