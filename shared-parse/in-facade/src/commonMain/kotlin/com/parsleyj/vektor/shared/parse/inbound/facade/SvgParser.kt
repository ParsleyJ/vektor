package com.parsleyj.vektor.shared.parse.inbound.facade

/** Parses one SVG source into a [ParseOutcome]. */
public fun interface SvgParser {
    /** Runs the parse and returns the document with its issues. */
    public fun parse(): ParseOutcome
}
