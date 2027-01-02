package com.parsleyj.vektor.parser.internal.inbound.svg.xml

import com.parsleyj.vektor.document.SourceLoc

/**
 * Finds the line and the column of a position in [text]. The lines are looked up once, for the first
 * position: a text without issues costs nothing, and one with many is not read again for each.
 */
internal class SourceMap(
    private val text: CharSequence,
) {
    /** Where each line starts. */
    private val lineStarts: List<Int> by lazy(mode = LazyThreadSafetyMode.NONE) {
        buildList {
            add(element = 0)
            for (index in text.indices) {
                if (text[index] == '\n') {
                    add(element = index + 1)
                }
            }
        }
    }

    /** The 1-indexed line and column of [pos], which is clamped to the text. A line ends after its `\n`. */
    internal fun locationOf(pos: Int): SourceLoc {
        val index = pos.coerceIn(minimumValue = 0, maximumValue = text.length)
        val found = lineStarts.binarySearch(element = index)
        val line =
            if (found < 0) {
                -found - 2
            } else {
                found
            }
        return SourceLoc(line = line + 1, column = index - lineStarts[line] + 1)
    }
}
