package com.parsleyj.vektor.parser.internal.inbound.svg.xml

import com.parsleyj.vektor.document.SourceLoc
import kotlin.test.Test
import kotlin.test.assertEquals

/** The line and column (from 1) of a position; the character at the position is not counted. */
class SourceMapTest {
    private val table: List<Triple<String, String, Pair<Int, SourceLoc>>> =
        listOf(
            Triple(first = "start of input", second = "abc\ndef", third = 0 to SourceLoc(line = 1, column = 1)),
            Triple(first = "mid first line", second = "abc\ndef", third = 2 to SourceLoc(line = 1, column = 3)),
            // A '\n' is the last character of its line.
            Triple(first = "at the newline char", second = "abc\ndef", third = 3 to SourceLoc(line = 1, column = 4)),
            Triple(
                first = "first char of second line",
                second = "abc\ndef",
                third =
                    4 to SourceLoc(line = 2, column = 1),
            ),
            Triple(first = "mid second line", second = "abc\ndef", third = 6 to SourceLoc(line = 2, column = 3)),
            Triple(
                first = "multi-line deep (last char)",
                second = "a\nbb\nccc",
                third =
                    7 to SourceLoc(line = 3, column = 3),
            ),
            Triple(first = "empty string at pos 0", second = "", third = 0 to SourceLoc(line = 1, column = 1)),
            // pos == length: just past the end, no clamp needed.
            Triple(first = "pos equals length", second = "abc", third = 3 to SourceLoc(line = 1, column = 4)),
            // pos > length: clamped to length 3 → same as pos==length.
            Triple(
                first = "pos beyond length is clamped",
                second = "abc",
                third = 99 to SourceLoc(line = 1, column = 4),
            ),
            Triple(
                first = "negative pos yields origin",
                second = "abc\ndef",
                third =
                    -5 to SourceLoc(line = 1, column = 1),
            ),
            Triple(first = "consecutive newlines", second = "\n\nx", third = 2 to SourceLoc(line = 3, column = 1)),
            Triple(first = "after a trailing newline", second = "abc\n", third = 4 to SourceLoc(line = 2, column = 1)),
            // A '\r' counts as a character of its line.
            Triple(
                first = "at the carriage return",
                second = "abc\r\ndef",
                third = 3 to SourceLoc(line = 1, column = 4),
            ),
            Triple(
                first = "at the newline after it",
                second = "abc\r\ndef",
                third =
                    4 to SourceLoc(line = 1, column = 5),
            ),
            Triple(
                first = "line after a carriage return",
                second = "abc\r\ndef",
                third =
                    5 to SourceLoc(line = 2, column = 1),
            ),
        )

    @Test
    fun `a position is found on its line`() {
        for (case in table) {
            val posToExpected = case.third
            assertEquals(
                expected = posToExpected.second,
                actual = SourceMap(text = case.second).locationOf(pos = posToExpected.first),
                message = case.first,
            )
        }
    }

    @Test
    fun `the text is read once and only for the first position`() {
        val text = CountingText(text = "ab\n".repeat(n = 100))
        val map = SourceMap(text = text)
        assertEquals(expected = 0, actual = text.reads)
        for (line in listOf(100, 1, 50, 100, 2)) {
            assertEquals(
                expected = SourceLoc(line = line, column = 2),
                actual = map.locationOf(pos = (line - 1) * 3 + 1),
            )
        }
        assertEquals(expected = text.length, actual = text.reads)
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
