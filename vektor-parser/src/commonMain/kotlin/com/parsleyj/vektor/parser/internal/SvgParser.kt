package com.parsleyj.vektor.parser.internal

import com.parsleyj.vektor.core.Build
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgDocument
import com.parsleyj.vektor.core.document
import com.parsleyj.vektor.parser.ParseResult
import com.parsleyj.vektor.parser.UnknownPolicy

/**
 * Parses an SVG source string into a [SvgDocument], accumulating
 * parse issues rather than throwing on non-fatal errors.
 *
 * Lifecycle shell: it owns one [ParseContext] (the shared cursor,
 * issue sink, style reader, and config) and delegates all element
 * parsing to the table-driven dispatch in [ParseContext.parseStartTag]
 * via the [elementHandlers] table. The document root `<svg>` is parsed
 * by a direct [parseSvg] call (NOT through the table — the `"svg"` table
 * key is the nested-`<svg>` handler).
 *
 * The set of supported elements is the [elementHandlers] table (its
 * keys: `<svg>`, `<g>`, `<defs>`, `<use>`, `<image>`, `<text>`,
 * `<symbol>`, `<linearGradient>`, `<radialGradient>`, `<clipPath>`,
 * `<path>`, `<circle>`, `<rect>`, `<ellipse>`, `<line>`, `<polygon>`,
 * `<polyline>`, `<title>`, `<desc>`, `<metadata>`). All other elements
 * are handled under the configured [UnknownPolicy] (drop or recurse
 * into children).
 *
 * In strict mode any [Severity.Error]-level issue is rethrown as
 * [IllegalArgumentException]; otherwise all issues are collected in
 * the returned [ParseResult].
 */
internal class SvgParser(
    xml: String,
    strict: Boolean,
    unknown: UnknownPolicy,
) {
    private val ctx = ParseContext(xml, strict, unknown)

    fun parse(): ParseResult {
        advanceToFirstStart()
        if (ctx.pull.event != XmlEvent.START || ctx.pull.name != "svg") {
            ctx.recordIssue(
                Severity.Error,
                "expected root <svg>, got ${ctx.describeCurrent()}",
                source = ctx.currentLoc(),
            )
            return finalize(SvgDocument.placeholder())
        }
        val root = parseSvg(ctx)
        return finalize(Build.document(root))
    }

    private fun advanceToFirstStart() {
        while (ctx.pull.next() != XmlEvent.EOF) {
            if (ctx.pull.event == XmlEvent.START) return
        }
    }

    private fun finalize(doc: SvgDocument): ParseResult {
        if (ctx.strict) {
            val firstError = ctx.firstError()
            if (firstError != null) {
                throw IllegalArgumentException(
                    "parse failed in strict mode: ${firstError.message}" +
                        (firstError.source?.let { " (line ${it.line}, column ${it.column})" } ?: ""),
                )
            }
        }
        return ParseResult(doc, ctx.issuesSnapshot())
    }
}
