package com.parsleyj.vektor.parser.internal

import com.parsleyj.vektor.core.Build
import com.parsleyj.vektor.core.Color
import com.parsleyj.vektor.core.Paint
import com.parsleyj.vektor.core.Style
import com.parsleyj.vektor.core.SvgCircle
import com.parsleyj.vektor.core.SvgDocument
import com.parsleyj.vektor.core.SvgNode
import com.parsleyj.vektor.core.SvgSvg
import com.parsleyj.vektor.parser.ParseResult
import com.parsleyj.vektor.parser.Severity
import com.parsleyj.vektor.parser.SourceLoc
import com.parsleyj.vektor.parser.SvgIssue
import com.parsleyj.vektor.parser.UnknownPolicy
import kotlinx.collections.immutable.toPersistentList

/**
 * Drives [XmlPull] over the SVG source, accumulating issues and
 * building a [SvgDocument] via the public [Build] factories.
 *
 * The recursive-parse shape:
 *
 * * `parse()` advances to the first `<svg>` then dispatches to
 *   [parseSvg].
 * * [parseSvg] reads its attributes, then (unless self-closing) lets
 *   [parseContainerChildren] consume children until the matching
 *   `</svg>`.
 * * [parseContainerChildren] runs a per-event loop. Each START is
 *   dispatched via [parseStartTag], which returns a *list* of
 *   children — typically one node, empty for `Drop`-policy unknown,
 *   and possibly many for `RecurseChildren`-policy unknown.
 *
 * The current surface supports only `<svg>` and `<circle>`. Other
 * elements route through [handleUnknownStart] under the configured
 * [UnknownPolicy].
 */
internal class SvgParser(
    private val xml: String,
    private val strict: Boolean,
    private val unknown: UnknownPolicy,
) {
    private val pull = XmlPull(xml)
    private val issues = mutableListOf<SvgIssue>()

    fun parse(): ParseResult {
        advanceToFirstStart()
        if (pull.event != XmlEvent.START || pull.name != "svg") {
            recordIssue(
                Severity.Error,
                "expected root <svg>, got ${describeCurrent()}",
                source = currentLoc(),
            )
            return finalize(SvgDocument.placeholder())
        }
        val root = parseSvg()
        return finalize(Build.document(root))
    }

    private fun advanceToFirstStart() {
        while (pull.next() != XmlEvent.EOF) {
            if (pull.event == XmlEvent.START) return
        }
    }

    private fun parseSvg(): SvgSvg {
        // pull.event = START, pull.name = "svg"
        val viewBox = pull.attribute("viewBox")?.let { raw ->
            parseSvgViewBox(raw) ?: run {
                recordIssue(
                    Severity.Warning,
                    "could not parse viewBox=\"$raw\"; dropped",
                    source = currentLoc(),
                )
                null
            }
        }
        val isSelfClose = pull.selfClose
        val children: List<SvgNode> = if (isSelfClose) emptyList() else parseContainerChildren("svg")
        return Build.svg(viewBox, children.toPersistentList())
    }

    private fun parseContainerChildren(parentName: String): List<SvgNode> {
        val out = mutableListOf<SvgNode>()
        while (pull.next() != XmlEvent.EOF) {
            when (pull.event) {
                XmlEvent.START -> out.addAll(parseStartTag())
                XmlEvent.END -> {
                    if (pull.name == parentName) return out
                    recordIssue(
                        Severity.Warning,
                        "unexpected </${pull.name}> inside <$parentName>",
                        source = currentLoc(),
                    )
                    return out
                }
                XmlEvent.TEXT -> { /* ignore whitespace and text between elements */ }
                XmlEvent.EOF -> break
            }
        }
        recordIssue(
            Severity.Warning,
            "reached end of input without closing <$parentName>",
            source = currentLoc(),
        )
        return out
    }

    private fun parseStartTag(): List<SvgNode> = when (pull.name) {
        "circle" -> listOf(parseCircle())
        "svg" -> {
            recordIssue(
                Severity.Warning,
                "nested <svg> not yet supported; treating as unknown",
                source = currentLoc(),
            )
            handleUnknownStart()
        }
        else -> handleUnknownStart()
    }

    private fun parseCircle(): SvgCircle {
        val cx = readFloatAttr("cx") ?: 0f
        val cy = readFloatAttr("cy") ?: 0f
        val r = readFloatAttr("r") ?: 0f
        val style = readStyleAttrs()
        val isSelfClose = pull.selfClose
        if (!isSelfClose) skipToMatchingEnd("circle")
        return Build.circle(cx = cx, cy = cy, r = r, style = style)
    }

    /**
     * Read the presentation attributes the current slice supports
     * (only `fill` until issue 09's cascade work). Unspecified or
     * unparseable values stay unset (`null`) so the cascade — or,
     * today, the projection's initial-value fallback — decides the
     * effective value; per spec, an invalid presentation attribute is
     * ignored rather than substituted.
     */
    private fun readStyleAttrs(): Style = Style(fill = readPaintAttr("fill"))

    /**
     * Parse a paint-valued attribute: `none`, `currentColor`, or any
     * CSS3 color form. `url(#id)` paint-server references land with
     * gradients (issue 11). Unparseable → warning + `null` (unset).
     */
    private fun readPaintAttr(name: String): Paint? {
        val raw = pull.attribute(name) ?: return null
        if (raw.trim().equals("none", ignoreCase = true)) return Paint.None
        return when (val color = parseSvgColor(raw)) {
            null -> {
                recordIssue(
                    Severity.Warning,
                    "could not parse $name=\"$raw\"; treating as unset",
                    source = currentLoc(),
                )
                null
            }
            Color.CurrentColor -> Paint.CurrentColor
            is Color.Resolved -> Paint.Solid(color)
        }
    }

    private fun readFloatAttr(name: String): Float? {
        val raw = pull.attribute(name) ?: return null
        val parsed = parseSvgFloat(raw)
        if (parsed == null) {
            recordIssue(
                Severity.Warning,
                "could not parse $name=\"$raw\"; using default",
                source = currentLoc(),
            )
        }
        return parsed
    }

    private fun handleUnknownStart(): List<SvgNode> {
        val name = pull.name
        val isSelfClose = pull.selfClose
        recordIssue(
            Severity.Info,
            "skipping unsupported element <$name>",
            source = currentLoc(),
        )
        return when (unknown) {
            UnknownPolicy.Drop -> {
                if (!isSelfClose) skipToMatchingEnd(name)
                emptyList()
            }
            UnknownPolicy.RecurseChildren -> {
                if (isSelfClose) emptyList()
                else parseContainerChildren(name)
            }
        }
    }

    /**
     * Consume tokens until the matching `</[startName]>` is reached.
     * Tracks nested-open count so nested same-named tags are handled
     * correctly.
     */
    private fun skipToMatchingEnd(startName: String) {
        var depth = 1
        while (pull.next() != XmlEvent.EOF) {
            when (pull.event) {
                XmlEvent.START -> if (!pull.selfClose) depth++
                XmlEvent.END -> {
                    depth--
                    if (depth == 0) return
                }
                else -> {}
            }
        }
    }

    private fun currentLoc(): SourceLoc = sourceLocFor(xml, pull.eventOffset)

    private fun describeCurrent(): String = when (pull.event) {
        XmlEvent.START -> "<${pull.name}>"
        XmlEvent.END -> "</${pull.name}>"
        XmlEvent.TEXT -> "text"
        XmlEvent.EOF -> "end of input"
    }

    private fun recordIssue(severity: Severity, message: String, source: SourceLoc?) {
        issues.add(SvgIssue(severity, message, source))
    }

    private fun finalize(doc: SvgDocument): ParseResult {
        if (strict) {
            val firstError = issues.firstOrNull { it.severity == Severity.Error }
            if (firstError != null) {
                throw IllegalArgumentException(
                    "parse failed in strict mode: ${firstError.message}" +
                        (firstError.source?.let { " (line ${it.line}, column ${it.column})" } ?: "")
                )
            }
        }
        return ParseResult(doc, issues.toList())
    }
}
