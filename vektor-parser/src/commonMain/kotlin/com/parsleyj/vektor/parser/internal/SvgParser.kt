package com.parsleyj.vektor.parser.internal

import com.parsleyj.vektor.core.Build
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgStylable
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.core.model.set
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.parser.CssPolicy
import com.parsleyj.vektor.parser.ParseResult
import com.parsleyj.vektor.parser.UnknownPolicy

/**
 * Parses an SVG source string into a [SvgDocument], accumulating
 * parse issues rather than throwing on non-fatal errors.
 *
 * Supported elements: `<svg>`, `<g>`, `<defs>`, `<use>`, `<image>`,
 * `<text>`, `<symbol>`, `<linearGradient>`, `<radialGradient>`,
 * `<clipPath>`, `<path>`, `<circle>`, `<rect>`, `<ellipse>`, `<line>`,
 * `<polygon>`, `<polyline>`, `<title>`, `<desc>`, `<metadata>`. All
 * other elements are handled under the configured [UnknownPolicy] (drop
 * or recurse into children). Nested `<svg>` elements warn and are treated
 * as unknown.
 *
 * In strict mode any [Severity.Error]-level issue is rethrown as
 * [IllegalArgumentException]; otherwise all issues are collected in
 * the returned [ParseResult].
 */
internal class SvgParser(
    xml: String,
    strict: Boolean,
    unknown: UnknownPolicy,
    // Trailing defaulted (= today's behavior) so existing three-arg call sites
    // compile unchanged.
    css: CssPolicy = CssPolicy.None,
) {
    private val ctx = ParseContext(xml, strict, unknown, css)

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
        val styled = if (ctx.css == CssPolicy.None) root else applyCssCascade(ctx, root)
        return finalize(Build.document(styled))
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

/**
 * Apply the author CSS rules accumulated in [ctx] to every stylable node
 * in [root], returning a rewritten tree.
 *
 * Non-[com.parsleyj.vektor.core.model.SvgStylable] nodes (accessibility nodes:
 * `<title>`, `<desc>`, `<metadata>`) are skipped — they carry no style surface
 * and are never matched against author rules.
 *
 * For each matched stylable node the resolved [com.parsleyj.vektor.core.style.Style]
 * is applied via [com.parsleyj.vektor.core.model.SvgDocument.set], which preserves all
 * [com.parsleyj.vektor.core.model.NodeId]s. When the cascaded style is identical to
 * the node's existing style, the node instance is kept as-is (structural sharing).
 *
 * Returns [root] unchanged when both [ParseContext.cssRules] and
 * [ParseContext.matchKeys] are empty (no `<style>` blocks were parsed, or no
 * stylable elements were encountered).
 */
internal fun applyCssCascade(
    ctx: ParseContext,
    root: SvgSvg,
): SvgSvg {
    val rules = ctx.cssRules
    if (rules.isEmpty() && ctx.matchKeys.isEmpty()) return root

    // Collect nodeIds to update in a first walk, then apply.
    val updates = mutableListOf<CascadeUpdate>()
    val doc = Build.document(root)
    doc.walk { node ->
        if (node !is SvgStylable) return@walk
        val key = ctx.matchKeys[node.nodeId] ?: return@walk
        val merged =
            matchAndMerge(
                rules = rules,
                key = key,
                reader = ctx.styleReader,
                warn = { msg ->
                    ctx.recordIssue(
                        Severity.Warning,
                        msg,
                        source = null,
                    )
                },
            )
        if (merged != node.style) {
            updates.add(CascadeUpdate(node.nodeId, merged))
        }
    }

    if (updates.isEmpty()) return root

    var current = doc
    for (update in updates) {
        current = current.set(update.nodeId, Attributes.Style, update.style)
    }
    return current.root
}

/** Holds the node and its merged style for a deferred cascade rewrite. */
private class CascadeUpdate(
    val nodeId: NodeId,
    val style: Style,
)
