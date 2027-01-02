package com.parsleyj.vektor.document

/**
 * Severity of an [SvgIssue].
 *
 * Ordered informational → fatal. The parser's `strict = true` mode
 * throws on any [Error] issue; [Warning] and [Info] are only ever
 * collected, never raised. Runtime stages (use expansion, paint-server
 * resolution, asset loading) never throw regardless of severity — the
 * lenient-runtime contract.
 */
public enum class Severity {
    /** Informational note; never affects parsing. */
    Info,

    /** Recoverable problem; collected but never thrown. */
    Warning,

    /** Fatal problem; thrown by the parser only in `strict = true` mode. */
    Error,
}

/**
 * A 1-based line/column position in the source XML a parse-time issue
 * points at.
 *
 * @property line 1-based line number.
 * @property column 1-based column number.
 */
public data class SourceLoc(
    val line: Int,
    val column: Int,
)

/**
 * One issue surfaced while parsing or processing an SVG document.
 *
 * Parse-time issues carry a [source] location into the XML text;
 * runtime issues (unresolved references, missing assets, decode
 * failures) have no source text to point at and carry `source = null`.
 *
 * @property severity how serious the issue is.
 * @property message human-readable description, for people: its wording may change between
 *   releases, so do not parse it. The library cuts a long value from the
 *   file at 60 characters and leaves out the encoded data of a data URI. Text in a
 *   data URI that is not encoded (SVG or CSS source), or that follows a scheme written
 *   with CSS escapes, can still show in pieces of up to 60 characters.
 * @property source source location for parse-time issues, or `null` for runtime issues.
 * @property unsupportedFeature stable name of the SVG feature this issue reports as not
 *   supported, such as `element:foreignObject`, or `null`. Code may store and compare it
 *   across releases. The parser sets it when it skips an element it does not support; an
 *   unknown filter primitive or an unknown child of a text element is reported without it,
 *   and so is everything the later stages report.
 */
public data class SvgIssue(
    val severity: Severity,
    val message: String,
    val source: SourceLoc?,
    val unsupportedFeature: String? = null,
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
public fun interface IssueSink {
    /** Report a single [issue] to this sink. */
    public fun report(issue: SvgIssue)
}

/** Sink that drops every issue — the default when callers don't observe. */
public val NoopIssueSink: IssueSink = IssueSink { }
