package com.parsleyj.vektor.core

/**
 * Severity of an [SvgIssue].
 *
 * Ordered informational → fatal. The parser's `strict = true` mode
 * throws on any [Error] issue; [Warning] and [Info] are only ever
 * collected, never raised. Runtime stages (use expansion, paint-server
 * resolution, asset loading) never throw regardless of severity — the
 * PRD's lenient-runtime contract.
 */
enum class Severity { Info, Warning, Error }

/**
 * A 1-based line/column position in the source XML a parse-time issue
 * points at.
 */
data class SourceLoc(
    val line: Int,
    val column: Int,
)

/**
 * One issue surfaced while parsing or processing an SVG document.
 *
 * Parse-time issues carry a [source] location into the XML text;
 * runtime issues (unresolved references, missing assets, decode
 * failures) have no source text to point at and carry `source = null`.
 */
data class SvgIssue(
    val severity: Severity,
    val message: String,
    val source: SourceLoc?,
)

/**
 * Receiver for runtime [SvgIssue]s emitted by pipeline stages under
 * the lenient-runtime contract: a stage that drops a node or falls
 * back (use cycle, unresolved href, missing asset) reports here and
 * continues instead of throwing.
 *
 * Callers observe via the `onIssue` parameters on the public render
 * surfaces; [NoopIssueSink] is the default when nobody listens.
 */
fun interface IssueSink {
    fun report(issue: SvgIssue)
}

/** Sink that drops every issue — the default when callers don't observe. */
val NoopIssueSink: IssueSink = IssueSink { }
