package com.parsleyj.vektor.parser.internal

import com.parsleyj.vektor.core.Affine
import com.parsleyj.vektor.core.Color
import com.parsleyj.vektor.core.Length
import com.parsleyj.vektor.core.Build
import com.parsleyj.vektor.core.ClipPathUnits
import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.Paint
import com.parsleyj.vektor.core.PathData
import com.parsleyj.vektor.core.Point
import com.parsleyj.vektor.core.PreserveAspectRatio
import com.parsleyj.vektor.core.Style
import com.parsleyj.vektor.core.SvgCircle
import com.parsleyj.vektor.core.SvgClipPath
import com.parsleyj.vektor.core.SvgDefs
import com.parsleyj.vektor.core.SvgDocument
import com.parsleyj.vektor.core.SvgEllipse
import com.parsleyj.vektor.core.SvgG
import com.parsleyj.vektor.core.SvgImage
import com.parsleyj.vektor.core.SvgLine
import com.parsleyj.vektor.core.SvgMetadata
import com.parsleyj.vektor.core.SvgNode
import com.parsleyj.vektor.core.SvgPath
import com.parsleyj.vektor.core.SvgPolygon
import com.parsleyj.vektor.core.SvgPolyline
import com.parsleyj.vektor.core.SvgRect
import com.parsleyj.vektor.core.SvgLinearGradient
import com.parsleyj.vektor.core.SvgRadialGradient
import com.parsleyj.vektor.core.SvgStop
import com.parsleyj.vektor.core.SvgSvg
import com.parsleyj.vektor.core.SvgSymbol
import com.parsleyj.vektor.core.SvgText
import com.parsleyj.vektor.core.SvgTextRun
import com.parsleyj.vektor.core.SvgUse
import com.parsleyj.vektor.parser.ParseResult
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SourceLoc
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.parser.UnknownPolicy
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

/**
 * Parses an SVG source string into a [SvgDocument], accumulating
 * parse issues rather than throwing on non-fatal errors.
 *
 * Supported elements: `<svg>`, `<g>`, `<defs>`, `<use>`, `<symbol>`, `<clipPath>`, `<path>`, `<circle>`, `<rect>`, `<ellipse>`,
 * `<line>`, `<polygon>`, `<polyline>`, `<title>`, `<desc>`, and
 * `<metadata>`. All other elements are handled under the configured
 * [UnknownPolicy] (drop or recurse into children).
 *
 * In strict mode any [Severity.Error]-level issue is rethrown as
 * [IllegalArgumentException]; otherwise all issues are collected in
 * the returned [ParseResult].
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
        // Read presentation attributes while the START event is still current;
        // parseContainerChildren advances the cursor past this element.
        val id = readIdAttr()
        val style = readStyleAttrs()
        val transform = readTransformAttr()
        val isSelfClose = pull.selfClose
        val children: List<SvgNode> = if (isSelfClose) emptyList() else parseContainerChildren("svg")
        return Build.svg(
            viewBox,
            children.toPersistentList(),
            preserveAspectRatio,
            style = style,
            transform = transform,
            id = id,
        )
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
        "g" -> listOf(parseG())
        "defs" -> listOf(parseDefs())
        "use" -> parseUse()?.let(::listOf) ?: emptyList()
        "image" -> parseImage()?.let(::listOf) ?: emptyList()
        "text" -> listOf(parseText())
        "symbol" -> listOf(parseSymbol())
        "linearGradient" -> listOf(parseLinearGradient())
        "radialGradient" -> listOf(parseRadialGradient())
        "clipPath" -> listOf(parseClipPath())
        "path" -> listOf(parsePath())
        "circle" -> listOf(parseCircle())
        "rect" -> listOf(parseRect())
        "ellipse" -> listOf(parseEllipse())
        "line" -> listOf(parseLine())
        "polygon" -> listOf(parsePolygon())
        "polyline" -> listOf(parsePolyline())
        "title" -> {
            val id = readIdAttr()
            listOf(Build.title(parseTextContent("title"), id = id))
        }
        "desc" -> {
            val id = readIdAttr()
            listOf(Build.desc(parseTextContent("desc"), id = id))
        }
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

    private fun parsePath(): SvgPath {
        val d = readPathDataAttr()
        val id = readIdAttr()
        val style = readStyleAttrs()
        val transform = readTransformAttr()
        if (!pull.selfClose) skipToMatchingEnd("path")
        return Build.path(d = d, style = style, transform = transform, id = id)
    }

    /**
     * Read the `d` attribute of the current `<path>`. A missing
     * attribute is valid (empty path, renders nothing). A malformed
     * value keeps the VALID PREFIX with a warning, per SVG §9.5.4 —
     * render up to but not including the first errored command.
     */
    private fun readPathDataAttr(): PathData {
        val raw = pull.attribute("d") ?: return PathData(persistentListOf())
        val parsed = parseSvgPathData(raw)
        if (!parsed.complete) {
            recordIssue(
                Severity.Warning,
                "malformed path data; rendering the first " +
                    "${parsed.data.commands.size} command(s)",
                source = currentLoc(),
            )
        }
        return parsed.data
    }

    private fun parseClipPath(): SvgClipPath {
        val id = readIdAttr()
        val units = pull.attribute("clipPathUnits")?.let { raw ->
            parseSvgClipPathUnits(raw) ?: run {
                recordIssue(
                    Severity.Warning,
                    "could not parse clipPathUnits=\"$raw\"; using userSpaceOnUse",
                    source = currentLoc(),
                )
                null
            }
        } ?: ClipPathUnits.USER_SPACE_ON_USE
        val style = readStyleAttrs()
        val transform = readTransformAttr()
        val isSelfClose = pull.selfClose
        val children: List<SvgNode> =
            if (isSelfClose) emptyList() else parseContainerChildren("clipPath")
        return Build.clipPath(
            children = children.toPersistentList(),
            id = id,
            units = units,
            style = style,
            transform = transform,
        )
    }

    private fun parseG(): SvgG {
        // Read attributes while the START event is current; recursing
        // into children advances the cursor past this element.
        val id = readIdAttr()
        val style = readStyleAttrs()
        val transform = readTransformAttr()
        val isSelfClose = pull.selfClose
        val children: List<SvgNode> = if (isSelfClose) emptyList() else parseContainerChildren("g")
        return Build.g(children.toPersistentList(), style, transform, id)
    }

    private fun parseDefs(): SvgDefs {
        val id = readIdAttr()
        val style = readStyleAttrs()
        val transform = readTransformAttr()
        val isSelfClose = pull.selfClose
        val children: List<SvgNode> = if (isSelfClose) emptyList() else parseContainerChildren("defs")
        return Build.defs(children.toPersistentList(), style, transform, id)
    }

    /**
     * Parse `<use>`. A use without any `href`/`xlink:href` cannot
     * reference anything — it is dropped with a warning. The leading
     * `#` of a local reference is stripped; a non-local href is kept
     * verbatim and will warn as unresolved at expansion time.
     */
    private fun parseUse(): SvgUse? {
        val rawHref = readHrefAttr()
        val x = readFloatAttr("x") ?: 0f
        val y = readFloatAttr("y") ?: 0f
        val width = readFloatAttr("width")
        val height = readFloatAttr("height")
        val id = readIdAttr()
        val style = readStyleAttrs()
        val transform = readTransformAttr()
        if (!pull.selfClose) skipToMatchingEnd("use")
        if (rawHref == null) {
            recordIssue(
                Severity.Warning,
                "<use> without href; element dropped",
                source = currentLoc(),
            )
            return null
        }
        return Build.use(
            href = rawHref.removePrefix("#"),
            x = x, y = y, width = width, height = height,
            style = style, transform = transform, id = id,
        )
    }

    /**
     * Parse `<image>`. The href stays an [ImageRef.Unresolved] —
     * resolution is the separate [loadAssets] pass. An image without
     * any `href`/`xlink:href` references nothing and is dropped with a
     * warning. Missing `width`/`height` stay null (SVG2 `auto`: the
     * intrinsic size of the resolved image).
     */
    private fun parseImage(): SvgImage? {
        val rawHref = readHrefAttr()
        val x = readFloatAttr("x") ?: 0f
        val y = readFloatAttr("y") ?: 0f
        val width = readFloatAttr("width")
        val height = readFloatAttr("height")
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
        val id = readIdAttr()
        val style = readStyleAttrs()
        val transform = readTransformAttr()
        if (!pull.selfClose) skipToMatchingEnd("image")
        if (rawHref == null) {
            recordIssue(
                Severity.Warning,
                "<image> without href; element dropped",
                source = currentLoc(),
            )
            return null
        }
        return Build.image(
            href = ImageRef.Unresolved(rawHref),
            x = x, y = y, width = width, height = height,
            preserveAspectRatio = preserveAspectRatio,
            style = style, transform = transform, id = id,
        )
    }

    /**
     * Parse `<text>`: character data and `<tspan>` children collect
     * into [SvgTextRun]s. `x`/`y` accept coordinate LISTS per spec;
     * v1 honours the first value. Leading/trailing whitespace of the
     * whole element is trimmed after the default XML collapse.
     */
    private fun parseText(): SvgText {
        val x = readAttr("x", ::parseSvgFirstNumber) ?: 0f
        val y = readAttr("y", ::parseSvgFirstNumber) ?: 0f
        val id = readIdAttr()
        val style = readStyleAttrs()
        val transform = readTransformAttr()
        val runs = if (pull.selfClose) emptyList() else parseTextRuns("text")
        return Build.text(
            x = x, y = y,
            runs = trimRunEdges(runs).toPersistentList(),
            style = style, transform = transform, id = id,
        )
    }

    /**
     * Collect [SvgTextRun]s until the matching end tag. Character
     * data goes through the SVG DEFAULT whitespace collapse
     * (newlines dropped, tabs to spaces, runs of spaces folded);
     * `xml:space="preserve"` is not modeled (documented best-effort).
     * Non-tspan child elements are skipped with an Info issue.
     */
    private fun parseTextRuns(parentName: String): List<SvgTextRun> {
        val runs = mutableListOf<SvgTextRun>()
        while (pull.next() != XmlEvent.EOF) {
            when (pull.event) {
                XmlEvent.TEXT -> {
                    val collapsed = collapseTextWhitespace(pull.text)
                    if (collapsed.isNotBlank()) runs += SvgTextRun.Text(collapsed)
                }
                XmlEvent.START -> when (pull.name) {
                    "tspan" -> runs += parseTspan()
                    else -> {
                        recordIssue(
                            Severity.Info,
                            "skipping <${pull.name}> inside <$parentName>",
                            source = currentLoc(),
                        )
                        if (!pull.selfClose) skipToMatchingEnd(pull.name)
                    }
                }
                XmlEvent.END -> return runs
                XmlEvent.EOF -> break
            }
        }
        recordIssue(
            Severity.Warning,
            "reached end of input without closing <$parentName>",
            source = currentLoc(),
        )
        return runs
    }

    private fun parseTspan(): SvgTextRun.Tspan {
        val x = readAttr("x", ::parseSvgFirstNumber)
        val y = readAttr("y", ::parseSvgFirstNumber)
        val dx = readAttr("dx", ::parseSvgFirstNumber) ?: 0f
        val dy = readAttr("dy", ::parseSvgFirstNumber) ?: 0f
        val style = readStyleAttrs()
        val runs = if (pull.selfClose) emptyList() else parseTextRuns("tspan")
        return SvgTextRun.Tspan(
            x = x, y = y, dx = dx, dy = dy,
            runs = runs.toPersistentList(),
            style = style,
        )
    }

    /** SVG default whitespace handling: drop newlines, tab→space, fold space runs. */
    private fun collapseTextWhitespace(raw: String): String =
        raw.replace("\n", "").replace("\r", "")
            .replace('\t', ' ')
            .replace(Regex(" {2,}"), " ")

    /** Trim the WHOLE element's leading/trailing space (first/last literal run). */
    private fun trimRunEdges(runs: List<SvgTextRun>): List<SvgTextRun> {
        if (runs.isEmpty()) return runs
        val out = runs.toMutableList()
        when (val first = out.first()) {
            is SvgTextRun.Text -> {
                val trimmed = first.content.trimStart()
                if (trimmed.isEmpty()) out.removeAt(0) else out[0] = SvgTextRun.Text(trimmed)
            }
            is SvgTextRun.Tspan -> Unit
        }
        if (out.isEmpty()) return out
        when (val last = out.last()) {
            is SvgTextRun.Text -> {
                val trimmed = last.content.trimEnd()
                if (trimmed.isEmpty()) {
                    out.removeAt(out.lastIndex)
                } else {
                    out[out.lastIndex] = SvgTextRun.Text(trimmed)
                }
            }
            is SvgTextRun.Tspan -> Unit
        }
        return out
    }

    private fun parseSymbol(): SvgSymbol {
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
        // The symbol viewport clips by default; `visible`/`auto` disable.
        val overflowVisible = when (pull.attribute("overflow")?.trim()) {
            "visible", "auto" -> true
            else -> false
        }
        val id = readIdAttr()
        val style = readStyleAttrs()
        val transform = readTransformAttr()
        val isSelfClose = pull.selfClose
        val children: List<SvgNode> =
            if (isSelfClose) emptyList() else parseContainerChildren("symbol")
        return Build.symbol(
            children = children.toPersistentList(),
            viewBox = viewBox,
            preserveAspectRatio = preserveAspectRatio,
            overflowVisible = overflowVisible,
            style = style,
            transform = transform,
            id = id,
        )
    }

    /** Read `href` with the legacy `xlink:href` spelling as fallback. */
    private fun readHrefAttr(): String? =
        pull.attribute("href") ?: pull.attribute("xlink:href")

    private fun parseLinearGradient(): SvgLinearGradient {
        val x1 = readLengthAttr("x1")
        val y1 = readLengthAttr("y1")
        val x2 = readLengthAttr("x2")
        val y2 = readLengthAttr("y2")
        val common = readGradientCommonAttrs()
        val stops = if (pull.selfClose) emptyList() else parseGradientStops("linearGradient")
        return Build.linearGradient(
            id = common.id,
            x1 = x1, y1 = y1, x2 = x2, y2 = y2,
            gradientUnits = common.units,
            gradientTransform = common.transform,
            spreadMethod = common.spread,
            href = common.href,
            stops = stops.toPersistentList(),
            color = common.color,
        )
    }

    private fun parseRadialGradient(): SvgRadialGradient {
        val cx = readLengthAttr("cx")
        val cy = readLengthAttr("cy")
        val r = readLengthAttr("r")
        val fx = readLengthAttr("fx")
        val fy = readLengthAttr("fy")
        val fr = readLengthAttr("fr")
        val common = readGradientCommonAttrs()
        val stops = if (pull.selfClose) emptyList() else parseGradientStops("radialGradient")
        return Build.radialGradient(
            id = common.id,
            cx = cx, cy = cy, r = r, fx = fx, fy = fy, fr = fr,
            gradientUnits = common.units,
            gradientTransform = common.transform,
            spreadMethod = common.spread,
            href = common.href,
            stops = stops.toPersistentList(),
            color = common.color,
        )
    }

    private class GradientCommonAttrs(
        val id: String?,
        val units: com.parsleyj.vektor.core.GradientUnits?,
        val transform: Affine?,
        val spread: com.parsleyj.vektor.core.SpreadMethod?,
        val href: String?,
        val color: com.parsleyj.vektor.core.Color?,
    )

    /** The attributes shared by both gradient elements. Unset stays null. */
    private fun readGradientCommonAttrs(): GradientCommonAttrs = GradientCommonAttrs(
        id = readIdAttr(),
        units = readAttr("gradientUnits", ::parseSvgGradientUnits),
        transform = pull.attribute("gradientTransform")?.let { raw ->
            parseSvgTransform(raw) ?: run {
                recordIssue(
                    Severity.Warning,
                    "could not parse gradientTransform=\"$raw\"; ignoring the attribute",
                    source = currentLoc(),
                )
                null
            }
        },
        spread = readAttr("spreadMethod", ::parseSvgSpreadMethod),
        href = readHrefAttr()?.removePrefix("#"),
        // Feeds stop-color="currentColor" resolution at the
        // definition site (the cascade rewrites the sentinel).
        color = readAttr("color", ::parseSvgColor),
    )

    /**
     * Read `<stop>` children until the gradient's end tag. Offsets are
     * clamped to `0..1` and made non-decreasing per the SVG stop-list
     * normalization. Non-stop children are skipped with an Info issue.
     */
    private fun parseGradientStops(parentName: String): List<SvgStop> {
        val stops = mutableListOf<SvgStop>()
        while (pull.next() != XmlEvent.EOF) {
            when (pull.event) {
                XmlEvent.START -> when (pull.name) {
                    "stop" -> {
                        stops += parseStop(floor = stops.lastOrNull()?.offset ?: 0f)
                        if (!pull.selfClose) skipToMatchingEnd("stop")
                    }
                    else -> {
                        recordIssue(
                            Severity.Info,
                            "skipping unsupported element <${pull.name}> inside <$parentName>",
                            source = currentLoc(),
                        )
                        if (!pull.selfClose) skipToMatchingEnd(pull.name)
                    }
                }
                XmlEvent.END -> return stops
                XmlEvent.TEXT -> Unit
                XmlEvent.EOF -> break
            }
        }
        recordIssue(
            Severity.Warning,
            "reached end of input without closing <$parentName>",
            source = currentLoc(),
        )
        return stops
    }

    /** One `<stop>`: offset (number or %), stop-color, stop-opacity, on both surfaces. */
    private fun parseStop(floor: Float): SvgStop {
        val offset = readAttr("offset", ::parseSvgOpacity) ?: 0f
        var color: Color? = readAttr("stop-color", ::parseSvgColor)
        var opacity: Float? = readAttr("stop-opacity", ::parseSvgOpacity)
        pull.attribute("style")?.let { styleRaw ->
            for (decl in parseStyleDeclarations(styleRaw)) {
                when (decl.property) {
                    "stop-color" -> color = coerceDecl("stop-color", decl.value, ::parseSvgColor) ?: color
                    "stop-opacity" -> opacity = coerceDecl("stop-opacity", decl.value, ::parseSvgOpacity) ?: opacity
                    else -> Unit
                }
            }
        }
        return SvgStop(
            offset = offset.coerceIn(0f, 1f).coerceAtLeast(floor),
            stopColor = color ?: Color.Resolved(0f, 0f, 0f, 1f),
            stopOpacity = opacity ?: 1f,
        )
    }

    private fun readLengthAttr(name: String): Length? = readAttr(name, ::parseSvgLength)

    private fun parseCircle(): SvgCircle {
        val cx = readFloatAttr("cx") ?: 0f
        val cy = readFloatAttr("cy") ?: 0f
        val r = readFloatAttr("r") ?: 0f
        val id = readIdAttr()
        val style = readStyleAttrs()
        val transform = readTransformAttr()
        val isSelfClose = pull.selfClose
        if (!isSelfClose) skipToMatchingEnd("circle")
        return Build.circle(cx = cx, cy = cy, r = r, style = style, transform = transform, id = id)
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
        val id = readIdAttr()
        val style = readStyleAttrs()
        val transform = readTransformAttr()
        if (!pull.selfClose) skipToMatchingEnd("rect")
        return Build.rect(
            x = x, y = y, width = width, height = height,
            rx = rx, ry = ry, style = style, transform = transform, id = id,
        )
    }

    private fun parseEllipse(): SvgEllipse {
        val cx = readFloatAttr("cx") ?: 0f
        val cy = readFloatAttr("cy") ?: 0f
        val rx = readFloatAttr("rx") ?: 0f
        val ry = readFloatAttr("ry") ?: 0f
        warnIfNegative("rx", rx)
        warnIfNegative("ry", ry)
        val id = readIdAttr()
        val style = readStyleAttrs()
        val transform = readTransformAttr()
        if (!pull.selfClose) skipToMatchingEnd("ellipse")
        return Build.ellipse(
            cx = cx, cy = cy, rx = rx, ry = ry,
            style = style, transform = transform, id = id,
        )
    }

    private fun parseLine(): SvgLine {
        val x1 = readFloatAttr("x1") ?: 0f
        val y1 = readFloatAttr("y1") ?: 0f
        val x2 = readFloatAttr("x2") ?: 0f
        val y2 = readFloatAttr("y2") ?: 0f
        val id = readIdAttr()
        val style = readStyleAttrs()
        val transform = readTransformAttr()
        if (!pull.selfClose) skipToMatchingEnd("line")
        return Build.line(
            x1 = x1, y1 = y1, x2 = x2, y2 = y2,
            style = style, transform = transform, id = id,
        )
    }

    private fun parsePolygon(): SvgPolygon {
        val points = readPointsAttr()
        val id = readIdAttr()
        val style = readStyleAttrs()
        val transform = readTransformAttr()
        if (!pull.selfClose) skipToMatchingEnd("polygon")
        return Build.polygon(
            points = points.toPersistentList(),
            style = style, transform = transform, id = id,
        )
    }

    private fun parsePolyline(): SvgPolyline {
        val points = readPointsAttr()
        val id = readIdAttr()
        val style = readStyleAttrs()
        val transform = readTransformAttr()
        if (!pull.selfClose) skipToMatchingEnd("polyline")
        return Build.polyline(
            points = points.toPersistentList(),
            style = style, transform = transform, id = id,
        )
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
        val id = readIdAttr()
        if (pull.selfClose) return Build.metadata("", id = id)
        val contentStart = pull.scanOffset
        skipToMatchingEnd("metadata")
        // On EOF, eventOffset sits at end-of-input — the capture
        // degrades to "everything that was there".
        return Build.metadata(xml.substring(contentStart, pull.eventOffset), id = id)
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
     * Folds one declared value for a single presentation property onto a
     * [Style]. [described] is the human-readable form used in warnings
     * (`fill="red"` for a presentation attribute, `fill: red` for a
     * style declaration), so one handler serves both surfaces.
     */
    private class StyleDeclHandler(
        val cssName: String,
        val apply: (acc: Style, value: String, described: String) -> Style,
    )

    /**
     * A handler whose value parses with [parse] and writes through [set].
     * `inherit` and an unparseable value both unset the property (the
     * cascade then resolves it to the parent's); only the latter warns.
     */
    private fun <T> styleProp(
        cssName: String,
        set: (Style, T?) -> Style,
        parse: (String) -> T?,
    ) = StyleDeclHandler(cssName) { acc, value, described ->
        if (isInherit(value)) {
            set(acc, null)
        } else {
            val parsed = parse(value)
            if (parsed == null) warnUnparseable(described)
            set(acc, parsed)
        }
    }

    /**
     * The `fill`/`stroke` paint handler — like [styleProp] but adds the
     * `url()`-fallback warning that [parseSvgPaint] surfaces.
     */
    private fun paintProp(cssName: String, set: (Style, Paint?) -> Style) =
        StyleDeclHandler(cssName) { acc, value, described ->
            if (isInherit(value)) {
                set(acc, null)
            } else {
                val result = parseSvgPaint(value)
                if (result.ignoredFallback) {
                    recordIssue(
                        Severity.Warning,
                        "ignoring url() fallback in $described; unsupported until paint servers land",
                        source = currentLoc(),
                    )
                }
                if (result.paint == null) warnUnparseable(described)
                set(acc, result.paint)
            }
        }

    /**
     * The `clip-path` handler: `url(#id)` keeps the bare id, `none` (and
     * `inherit`) unsets without warning, anything else warns and unsets.
     */
    private fun clipProp(cssName: String, set: (Style, String?) -> Style) =
        StyleDeclHandler(cssName) { acc, value, described ->
            if (isInherit(value)) {
                set(acc, null)
            } else when (val parsed = parseSvgClipRef(value)) {
                is ClipRefParse.Ref -> set(acc, parsed.id)
                ClipRefParse.None -> set(acc, null)
                ClipRefParse.Invalid -> {
                    warnUnparseable(described)
                    set(acc, null)
                }
            }
        }

    private fun warnUnparseable(described: String) {
        recordIssue(
            Severity.Warning,
            "could not parse $described; treating as unset",
            source = currentLoc(),
        )
    }

    /**
     * Every stylable presentation property, described ONCE for both the
     * presentation-attribute and the `style=""` surfaces — the single
     * source of truth that [readStyleAttrs] and [applyStyleDeclarations]
     * both iterate. Adding a property is one new entry here.
     */
    private val styleHandlers: List<StyleDeclHandler> = listOf(
        paintProp("fill") { s, v -> s.copy(fill = v) },
        paintProp("stroke") { s, v -> s.copy(stroke = v) },
        styleProp("stroke-width", { s, v -> s.copy(strokeWidth = v) }, ::parseSvgNumber),
        styleProp("stroke-linecap", { s, v -> s.copy(strokeLineCap = v) }, ::parseSvgLineCap),
        styleProp("stroke-linejoin", { s, v -> s.copy(strokeLineJoin = v) }, ::parseSvgLineJoin),
        styleProp("stroke-miterlimit", { s, v -> s.copy(strokeMiterLimit = v) }, ::parseSvgNumber),
        styleProp("stroke-dasharray", { s, v -> s.copy(strokeDashArray = v) }, ::parseSvgDashArray),
        styleProp("stroke-dashoffset", { s, v -> s.copy(strokeDashOffset = v) }, ::parseSvgNumber),
        styleProp("fill-opacity", { s, v -> s.copy(fillOpacity = v) }, ::parseSvgOpacity),
        styleProp("stroke-opacity", { s, v -> s.copy(strokeOpacity = v) }, ::parseSvgOpacity),
        styleProp("opacity", { s, v -> s.copy(opacity = v) }, ::parseSvgOpacity),
        styleProp("fill-rule", { s, v -> s.copy(fillRule = v) }, ::parseSvgFillRule),
        // `none`/`url(...)` are not valid <color> values (they warn-unset);
        // `currentColor` is valid.
        styleProp("color", { s, v -> s.copy(color = v) }, ::parseSvgColor),
        clipProp("clip-path") { s, v -> s.copy(clipPath = v) },
        styleProp("clip-rule", { s, v -> s.copy(clipRule = v) }, ::parseSvgFillRule),
        styleProp("font-family", { s, v -> s.copy(fontFamily = v) }, ::parseSvgFontFamily),
        styleProp("font-size", { s, v -> s.copy(fontSize = v) }, ::parseSvgFontSize),
        styleProp("font-weight", { s, v -> s.copy(fontWeight = v) }, ::parseSvgFontWeight),
        styleProp("font-style", { s, v -> s.copy(fontStyle = v) }, ::parseSvgFontStyle),
        styleProp("text-anchor", { s, v -> s.copy(textAnchor = v) }, ::parseSvgTextAnchor),
    )

    private val styleHandlersByName: Map<String, StyleDeclHandler> =
        styleHandlers.associateBy { it.cssName }

    /**
     * Read the full presentation-attribute surface of the current
     * element into a [Style], then fold in the `style=""` declarations,
     * which **override** matching presentation attributes (CSS: a
     * `style` attribute outranks a presentation attribute). `inherit`
     * unsets a property; an unparseable value is ignored (unset) with a
     * warning, per spec.
     */
    private fun readStyleAttrs(): Style {
        var style = Style()
        for (handler in styleHandlers) {
            val raw = pull.attribute(handler.cssName) ?: continue
            style = handler.apply(style, raw, "${handler.cssName}=\"$raw\"")
        }
        val styleRaw = pull.attribute("style") ?: return style
        return applyStyleDeclarations(style, styleRaw)
    }

    /**
     * Fold [styleRaw] declarations onto [base], overriding each
     * matching presentation-attribute property. The `style` attribute
     * wins over presentation attributes on every property it names; last
     * duplicate declaration wins; unknown property names warn and are
     * skipped; `inherit` unsets the property.
     *
     * @param base the [Style] built from presentation attributes.
     * @param styleRaw the raw `style=""` attribute value.
     * @return a new [Style] with [styleRaw] declarations overlaid.
     */
    private fun applyStyleDeclarations(base: Style, styleRaw: String): Style {
        var acc = base
        for (decl in parseStyleDeclarations(styleRaw)) {
            val handler = styleHandlersByName[decl.property]
            acc = if (handler != null) {
                handler.apply(acc, decl.value, "${decl.property}: ${decl.value}")
            } else {
                recordIssue(
                    Severity.Warning,
                    "unknown style property '${decl.property}'; skipped",
                    source = currentLoc(),
                )
                acc
            }
        }
        return acc
    }

    // ---------------------------------------------------------------------------
    // Warn-and-parse helpers for the NON-style attribute surfaces (element
    // geometry, gradient attributes, `<stop>`): honour `inherit`, delegate to a
    // parse function, warn on failure. The style-property surface uses the
    // `styleHandlers` table above instead.
    // ---------------------------------------------------------------------------

    /**
     * Read a presentation attribute by [name], apply [parse], and warn on failure.
     * Returns `null` when the attribute is absent, when the value is `inherit`, or
     * when [parse] returns `null` (warning recorded in the last case).
     */
    private fun <T> readAttr(name: String, parse: (String) -> T?): T? {
        val raw = pull.attribute(name) ?: return null
        if (isInherit(raw)) return null
        return parse(raw) ?: run {
            recordIssue(
                Severity.Warning,
                "could not parse $name=\"$raw\"; treating as unset",
                source = currentLoc(),
            )
            null
        }
    }

    /**
     * Coerce a CSS style-declaration [value] for [name], apply [parse], and warn
     * on failure. Returns `null` on `inherit` or when [parse] returns `null`
     * (warning recorded in the last case).
     */
    private fun <T> coerceDecl(name: String, value: String, parse: (String) -> T?): T? {
        if (isInherit(value)) return null
        return parse(value) ?: run {
            recordIssue(
                Severity.Warning,
                "could not parse $name: $value; treating as unset",
                source = currentLoc(),
            )
            null
        }
    }

    /** The `inherit` keyword unsets a property (case-sensitive, lowercase per SVG). */
    private fun isInherit(raw: String): Boolean = raw.trim() == "inherit"

    /**
     * Read the `transform` attribute of the current element. Returns
     * [Affine.identity] when absent. On a parse error the WHOLE
     * attribute is ignored with a warning (no valid-prefix recovery —
     * see `parseSvgTransform`), so the element renders untransformed.
     */
    private fun readTransformAttr(): Affine {
        val raw = pull.attribute("transform") ?: return Affine.identity()
        return parseSvgTransform(raw) ?: run {
            recordIssue(
                Severity.Warning,
                "could not parse transform=\"$raw\"; ignoring the attribute",
                source = currentLoc(),
            )
            Affine.identity()
        }
    }

    /**
     * Read the SVG `id=` attribute of the current element verbatim.
     * Any non-empty string is a legal id at this layer; uniqueness is
     * resolved at lookup (first occurrence wins).
     */
    private fun readIdAttr(): String? = pull.attribute("id")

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
