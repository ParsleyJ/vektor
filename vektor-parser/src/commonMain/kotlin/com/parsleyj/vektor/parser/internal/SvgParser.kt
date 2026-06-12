package com.parsleyj.vektor.parser.internal

import com.parsleyj.vektor.core.Build
import com.parsleyj.vektor.core.Color
import com.parsleyj.vektor.core.Paint
import com.parsleyj.vektor.core.Point
import com.parsleyj.vektor.core.PreserveAspectRatio
import com.parsleyj.vektor.core.Style
import com.parsleyj.vektor.core.SvgCircle
import com.parsleyj.vektor.core.SvgDocument
import com.parsleyj.vektor.core.SvgEllipse
import com.parsleyj.vektor.core.SvgLine
import com.parsleyj.vektor.core.SvgMetadata
import com.parsleyj.vektor.core.SvgNode
import com.parsleyj.vektor.core.SvgPolygon
import com.parsleyj.vektor.core.SvgPolyline
import com.parsleyj.vektor.core.SvgRect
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
 * The current surface supports `<svg>`, `<circle>`, `<rect>`, `<ellipse>`,
 * `<line>`, `<polygon>`, `<polyline>`, `<title>`, `<desc>`, and `<metadata>`.
 * All other elements route through [handleUnknownStart] under the configured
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
        val preserveAspectRatio = pull.attribute("preserveAspectRatio")?.let { raw ->
            parseSvgPreserveAspectRatio(raw) ?: run {
                recordIssue(
                    Severity.Warning,
                    "could not parse preserveAspectRatio=\"$raw\"; using default",
                    source = currentLoc(),
                )
                null
            }
        } ?: PreserveAspectRatio.DEFAULT
        val isSelfClose = pull.selfClose
        val children: List<SvgNode> = if (isSelfClose) emptyList() else parseContainerChildren("svg")
        return Build.svg(viewBox, children.toPersistentList(), preserveAspectRatio)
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
        "rect" -> listOf(parseRect())
        "ellipse" -> listOf(parseEllipse())
        "line" -> listOf(parseLine())
        "polygon" -> listOf(parsePolygon())
        "polyline" -> listOf(parsePolyline())
        "title" -> listOf(Build.title(parseTextContent("title")))
        "desc" -> listOf(Build.desc(parseTextContent("desc")))
        "metadata" -> listOf(parseMetadata())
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

    private fun parseRect(): SvgRect {
        val x = readFloatAttr("x") ?: 0f
        val y = readFloatAttr("y") ?: 0f
        val width = readFloatAttr("width") ?: 0f
        val height = readFloatAttr("height") ?: 0f
        warnIfNegative("width", width)
        warnIfNegative("height", height)
        val rx = readFloatAttr("rx")
        val ry = readFloatAttr("ry")
        val style = readStyleAttrs()
        if (!pull.selfClose) skipToMatchingEnd("rect")
        return Build.rect(x = x, y = y, width = width, height = height, rx = rx, ry = ry, style = style)
    }

    private fun parseEllipse(): SvgEllipse {
        val cx = readFloatAttr("cx") ?: 0f
        val cy = readFloatAttr("cy") ?: 0f
        val rx = readFloatAttr("rx") ?: 0f
        val ry = readFloatAttr("ry") ?: 0f
        warnIfNegative("rx", rx)
        warnIfNegative("ry", ry)
        val style = readStyleAttrs()
        if (!pull.selfClose) skipToMatchingEnd("ellipse")
        return Build.ellipse(cx = cx, cy = cy, rx = rx, ry = ry, style = style)
    }

    private fun parseLine(): SvgLine {
        val x1 = readFloatAttr("x1") ?: 0f
        val y1 = readFloatAttr("y1") ?: 0f
        val x2 = readFloatAttr("x2") ?: 0f
        val y2 = readFloatAttr("y2") ?: 0f
        val style = readStyleAttrs()
        if (!pull.selfClose) skipToMatchingEnd("line")
        return Build.line(x1 = x1, y1 = y1, x2 = x2, y2 = y2, style = style)
    }

    private fun parsePolygon(): SvgPolygon {
        val points = readPointsAttr()
        val style = readStyleAttrs()
        if (!pull.selfClose) skipToMatchingEnd("polygon")
        return Build.polygon(points = points.toPersistentList(), style = style)
    }

    private fun parsePolyline(): SvgPolyline {
        val points = readPointsAttr()
        val style = readStyleAttrs()
        if (!pull.selfClose) skipToMatchingEnd("polyline")
        return Build.polyline(points = points.toPersistentList(), style = style)
    }

    private fun readPointsAttr(): List<Point> {
        val raw = pull.attribute("points") ?: return emptyList()
        val parsed = parseSvgPoints(raw)
        if (!parsed.complete) {
            recordIssue(
                Severity.Warning,
                "malformed points list; rendering the first ${parsed.points.size} point(s)",
                source = currentLoc(),
            )
        }
        return parsed.points
    }

    /**
     * Collect the text content of the current (non-self-closing)
     * element until its matching end tag, skipping any nested markup,
     * and trim surrounding whitespace. Used for `<title>`/`<desc>`.
     */
    private fun parseTextContent(startName: String): String {
        if (pull.selfClose) return ""
        val sb = StringBuilder()
        var depth = 1
        while (pull.next() != XmlEvent.EOF) {
            when (pull.event) {
                XmlEvent.TEXT -> sb.append(pull.text)
                XmlEvent.START -> if (!pull.selfClose) depth++
                XmlEvent.END -> {
                    depth--
                    if (depth == 0) return sb.toString().trim()
                }
                XmlEvent.EOF -> break
            }
        }
        recordIssue(
            Severity.Warning,
            "reached end of input without closing <$startName>",
            source = currentLoc(),
        )
        return sb.toString().trim()
    }

    /**
     * Capture the inner XML of `<metadata>` verbatim: slice the raw
     * source between the end of the start tag and the start of the
     * matching end tag (no re-serialization, no entity decoding).
     */
    private fun parseMetadata(): SvgMetadata {
        if (pull.selfClose) return Build.metadata("")
        val contentStart = pull.scanOffset
        skipToMatchingEnd("metadata")
        // On EOF, eventOffset sits at end-of-input — the capture
        // degrades to "everything that was there".
        return Build.metadata(xml.substring(contentStart, pull.eventOffset))
    }

    private fun warnIfNegative(name: String, value: Float) {
        if (value < 0f) {
            recordIssue(
                Severity.Warning,
                "negative $name=\"$value\"; element will not render",
                source = currentLoc(),
            )
        }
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
