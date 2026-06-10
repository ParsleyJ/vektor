package com.parsleyj.vektor.parser.internal

import com.parsleyj.vektor.parser.SourceLoc

/**
 * Convert a byte offset into the input XML into a 1-indexed
 * [SourceLoc] by counting newlines from the start of the source.
 *
 * O(pos) per call — adequate for issue 04 where issues are rare.
 * A later phase can swap in a precomputed line-start index if
 * issue emission becomes a hot path.
 */
internal fun sourceLocFor(xml: String, pos: Int): SourceLoc {
    val end = pos.coerceAtMost(xml.length)
    var line = 1
    var column = 1
    for (i in 0 until end) {
        if (xml[i] == '\n') {
            line++
            column = 1
        } else {
            column++
        }
    }
    return SourceLoc(line, column)
}
