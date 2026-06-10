package com.parsleyj.vektor.parser

/**
 * 1-indexed source location inside the input XML — pointing at the
 * column where the issue was detected.
 *
 * `null` source on [SvgIssue] means the issue is document-wide and
 * not tied to a specific position (e.g., "root element missing").
 */
data class SourceLoc(val line: Int, val column: Int)
