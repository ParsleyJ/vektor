package com.parsleyj.vektor.parser.internal.inbound.svg.xml

/**
 * Shared character cursor for the path-data and transform mini-language
 * scanners. Holds the input and the read position, plus the whitespace
 * and char-matching primitives the two grammars share (SVG `wsp`
 * production: space, tab, LF, CR). Subclasses add their own
 * grammar-specific `read*`/`skip*` methods, advancing the same [i]
 * cursor over the inherited [s].
 *
 * Gotcha: `skipCommaWsp` and `readNumber` are deliberately NOT pulled up
 * here — they fork per scanner and stay in the subclasses. The path side
 * tolerates a doubled comma and splits packed numbers by grammar
 * (`1.5.5`, `10-20`); the transform side rejects a doubled comma and
 * scans the longest number run (so `10-20` is one invalid token). Merging
 * either would change parse behaviour; keep them per-subclass.
 */
internal abstract class CharCursor(
    protected val s: String,
) {
    /** Read position into [s]; advanced by the shared and subclass `read*`/`skip*` methods. */
    protected var i: Int = 0

    /** True once the cursor has consumed the whole input. */
    internal val atEnd: Boolean get() = i >= s.length

    /** The current char, or `null` at end of input — never advances. */
    internal fun peek(): Char? =
        if (atEnd) {
            null
        } else {
            s[i]
        }

    /** Skip a run of SVG `wsp` characters (space, tab, LF, CR). */
    internal fun skipWsp() {
        while (!atEnd && s[i].isCursorWsp()) {
            i++
        }
    }

    /** Consume the current char iff it equals [c]; return whether it did (advances only on a match). */
    internal fun consume(c: Char): Boolean {
        if (atEnd || s[i] != c) {
            return false
        }
        i++
        return true
    }
}

/** SVG `wsp`: space, tab, LF, CR. */
private fun Char.isCursorWsp(): Boolean = this == ' ' || this == '\t' || this == '\n' || this == '\r'
