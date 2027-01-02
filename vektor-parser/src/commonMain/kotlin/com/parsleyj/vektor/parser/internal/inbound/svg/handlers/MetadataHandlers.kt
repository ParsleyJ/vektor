package com.parsleyj.vektor.parser.internal.inbound.svg.handlers

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.model.SvgMetadata
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.parser.CssPolicy
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.STYLE_ELEMENT
import com.parsleyj.vektor.parser.internal.inbound.svg.css.CssRule
import com.parsleyj.vektor.parser.internal.inbound.svg.css.MediaConditions
import com.parsleyj.vektor.parser.internal.inbound.svg.css.parseStyleSheet
import com.parsleyj.vektor.parser.internal.inbound.svg.xml.XmlEvent

private const val CSS_MEDIA_TYPE = "text/css"

// Document-metadata handlers (split from ElementHandlers.kt):
// `<title>`, `<desc>`, `<metadata>`, and the `<style>` block — the elements
// that carry text or markup rather than geometry.

/**
 * `<title>`. Reads `id` BEFORE the text content (the content read advances
 * the cursor past the START), preserving the old arm's ordering literally —
 * which is why it is its own handler rather than an inlined lambda.
 */
internal fun parseTitle(ctx: ParseContext): SvgNode {
    val id = ctx.readIdAttr()
    return Build.title(text = parseTextContent(ctx = ctx, startName = "title"), id = id)
}

/**
 * `<desc>`. Reads `id` BEFORE the text content, mirroring [parseTitle].
 */
internal fun parseDesc(ctx: ParseContext): SvgNode {
    val id = ctx.readIdAttr()
    return Build.desc(text = parseTextContent(ctx = ctx, startName = "desc"), id = id)
}

/**
 * Collect the text content of the current (non-self-closing)
 * element until its matching end tag, skipping any nested markup,
 * and trim surrounding whitespace. Used for `<title>`/`<desc>`.
 */
private fun parseTextContent(
    ctx: ParseContext,
    startName: String,
): String {
    if (ctx.pull.selfClose) {
        return ""
    }
    val sb = StringBuilder()
    var depth = 1
    while (ctx.pull.next() != XmlEvent.EOF) {
        when (ctx.pull.event) {
            XmlEvent.TEXT -> {
                sb.append(ctx.pull.text)
            }

            XmlEvent.START -> {
                if (!ctx.pull.selfClose) {
                    depth++
                }
            }

            XmlEvent.END -> {
                depth--
                if (depth == 0) {
                    return sb.toString().trim()
                }
            }

            XmlEvent.EOF -> {
                break
            }
        }
    }
    return sb.toString().trim()
}

/**
 * Handle a `<style>` block according to the active [CssPolicy].
 *
 * Deliberately NOT in [elementHandlersList] — [ParseContext.parseStartTag]
 * checks for `"style"` before the table lookup so [CssPolicy.None]
 * emits the standard "skipping unsupported element" Info issue (identical to
 * the pre-CSS behaviour) without the table registering a separate entry.
 *
 * Under [CssPolicy.Inline]: collects the block's
 * text/CDATA content, parses it into [CssRule]s, and appends them to
 * [ParseContext.cssRules] with source-order indices that are globally monotone
 * across all `<style>` blocks in document order. A block of another type than CSS,
 * or whose `media` attribute doesn't fit [ParseContext.media], is dropped.
 *
 * Under [CssPolicy.None]: records an Info issue
 * and drops the block, producing output byte-identical to the pre-CSS parser.
 */
internal fun handleStyle(ctx: ParseContext): List<SvgNode> {
    val situation = ctx.media ?: return ctx.handleUnknownStart()
    val typeAttr = ctx.pull.attribute(name = "type")
    val mediaAttr = ctx.pull.attribute(name = "media").orEmpty()
    val source = ctx.currentLoc()
    val text = parseTextContent(ctx = ctx, startName = STYLE_ELEMENT)
    val media =
        MediaConditions(
            situation = situation,
        ) { message -> ctx.recordIssue(severity = Severity.Warning, message = message, source = source) }
    // A non-CSS MIME type drops the block without an issue.
    if (isCssStyleType(type = typeAttr) && media.allowSheet(attribute = mediaAttr)) {
        val startOrder = ctx.peekCssSourceOrder()
        val rules =
            parseStyleSheet(
                text = text,
                startOrder = startOrder,
                media = media,
                levelsLeft = MAX_NESTING_LEVELS,
                onTooDeep = ctx::reportTooDeep,
            )
        ctx.advanceCssSourceOrder(n = rules.size)
        ctx.recordCssRules(rules = rules)
    }
    return emptyList()
}

/**
 * Returns `true` when a `<style>` element's `type` attribute designates a CSS
 * stylesheet and so its content should be parsed as author CSS.
 *
 * SVG/HTML treat an absent `type`, an empty/blank `type`, and `text/css`
 * (case-insensitively, ignoring surrounding whitespace) as CSS; any other
 * MIME type (e.g. `text/vnd.example`, `not-a-css`) marks a non-CSS
 * stylesheet that must be dropped without parsing.
 */
private fun isCssStyleType(type: String?): Boolean {
    if (type == null) {
        return true
    }
    val trimmed = type.trim()
    return trimmed.isEmpty() || trimmed.equals(other = CSS_MEDIA_TYPE, ignoreCase = true)
}

/**
 * Capture the inner XML of `<metadata>` verbatim: slice the raw
 * source between the end of the start tag and the start of the
 * matching end tag (no re-serialization, no entity decoding).
 *
 * [name] is the element name the dispatch table matched on, used to skip to
 * the matching end tag without re-spelling the literal here.
 */
internal fun parseMetadata(
    ctx: ParseContext,
    name: String,
): SvgMetadata {
    val id = ctx.readIdAttr()
    if (ctx.pull.selfClose) {
        return Build.metadata(rawXml = "", id = id)
    }
    val contentStart = ctx.pull.scanOffset
    ctx.skipToMatchingEnd(startName = name)
    // On EOF, eventOffset sits at end-of-input — the capture
    // degrades to "everything that was there".
    return Build.metadata(
        rawXml = ctx.xml.substring(startIndex = contentStart, endIndex = ctx.pull.eventOffset),
        id = id,
    )
}
