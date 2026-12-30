package com.parsleyj.vektor.parser.internal.inbound.svg.xml

/**
 * Shared character cursor for the attribute scanners. Holds the input and
 * the read position, plus the whitespace and char-matching primitives the
 * grammars share (SVG `wsp` production: space, tab, LF, CR). Subclasses add
 * their own `read*`/`skip*` methods, advancing the same [i] cursor over the
 * inherited [s].
 */
internal abstract class CharCursor(
    protected val s: String,
) {
    /** Read position into [s]; advanced by the shared and subclass `read*`/`skip*` methods. */
    protected var i: Int = 0

    /** True once the cursor has consumed the whole input. */
    internal val atEnd: Boolean get() = i >= s.length

    /** True when the current char is SVG `wsp`. */
    protected val atWsp: Boolean get() = !atEnd && s[i].isCursorWsp()

    /** The current char, or `null` at end of input — never advances. */
    internal fun peek(): Char? =
        if (atEnd) {
            null
        } else {
            s[i]
        }

    /** Skip a run of SVG `wsp` characters (space, tab, LF, CR). */
    internal fun skipWsp() {
        while (atWsp) {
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
