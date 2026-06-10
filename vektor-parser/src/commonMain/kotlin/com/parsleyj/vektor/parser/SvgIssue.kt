package com.parsleyj.vektor.parser

/**
 * One issue surfaced during parsing.
 *
 * Issues with [Severity.Error] cause `parse(strict = true)` to throw;
 * in non-strict mode every issue is just collected into
 * [ParseResult.issues] so the caller can log or surface them.
 */
data class SvgIssue(
    val severity: Severity,
    val message: String,
    val source: SourceLoc?,
)
