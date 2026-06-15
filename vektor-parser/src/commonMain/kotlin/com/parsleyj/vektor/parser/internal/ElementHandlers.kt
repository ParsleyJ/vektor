package com.parsleyj.vektor.parser.internal

import com.parsleyj.vektor.core.Affine
import com.parsleyj.vektor.core.Build
import com.parsleyj.vektor.core.ClipPathUnits
import com.parsleyj.vektor.core.Color
import com.parsleyj.vektor.core.GradientUnits
import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.Point
import com.parsleyj.vektor.core.PreserveAspectRatio
import com.parsleyj.vektor.core.Rect
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SpreadMethod
import com.parsleyj.vektor.core.SvgCircle
import com.parsleyj.vektor.core.SvgClipPath
import com.parsleyj.vektor.core.SvgDefs
import com.parsleyj.vektor.core.SvgEllipse
import com.parsleyj.vektor.core.SvgG
import com.parsleyj.vektor.core.SvgImage
import com.parsleyj.vektor.core.SvgLine
import com.parsleyj.vektor.core.SvgLinearGradient
import com.parsleyj.vektor.core.SvgMetadata
import com.parsleyj.vektor.core.SvgNode
import com.parsleyj.vektor.core.SvgPath
import com.parsleyj.vektor.core.SvgPolygon
import com.parsleyj.vektor.core.SvgPolyline
import com.parsleyj.vektor.core.SvgRadialGradient
import com.parsleyj.vektor.core.SvgRect
import com.parsleyj.vektor.core.SvgStop
import com.parsleyj.vektor.core.SvgSvg
import com.parsleyj.vektor.core.SvgSymbol
import com.parsleyj.vektor.core.SvgText
import com.parsleyj.vektor.core.SvgTextRun
import com.parsleyj.vektor.core.SvgUse
import kotlinx.collections.immutable.toPersistentList

/**
 * One entry in the element-dispatch table: the element [name] and the
 * [handle] that consumes the current START event from a [ParseContext]
 * and returns the produced node(s).
 *
 * Most elements yield exactly one node; `<use>`/`<image>` yield 0..1;
 * unknown/nested-`<svg>` under `RecurseChildren` may yield many.
 */
internal class ElementHandler(
    val name: String,
    val handle: (ctx: ParseContext) -> List<SvgNode>,
)

/**
 * Single source of truth for element dispatch — replaces the giant
 * `when (pull.name)` in the old parser.
 *
 * Gotcha: the `"svg"` key is the *nested*-`<svg>` handler (warn + fall
 * through to the unknown policy), NOT the real `parseSvg`. The document
 * root is dispatched directly from `SvgParser.parse()` via `parseSvg(ctx)`,
 * never through this table, so any in-tree `<svg>` hits the nested path —
 * exactly reproducing the old `"svg" -> { recordIssue(…); handleUnknownStart() }`
 * arm.
 *
 * Adding an element is one entry here plus one `parseX(ctx)` body.
 */
internal val elementHandlersList: List<ElementHandler> =
    listOf(
        // nested <svg>: warn + fall through to the unknown policy, as today.
        ElementHandler("svg") { ctx -> handleNestedSvg(ctx) },
        ElementHandler("g") { ctx -> listOf(parseG(ctx)) },
        ElementHandler("defs") { ctx -> listOf(parseDefs(ctx)) },
        ElementHandler("use") { ctx -> parseUse(ctx)?.let(::listOf) ?: emptyList() },
        ElementHandler("image") { ctx -> parseImage(ctx)?.let(::listOf) ?: emptyList() },
        ElementHandler("text") { ctx -> listOf(parseText(ctx)) },
        ElementHandler("symbol") { ctx -> listOf(parseSymbol(ctx)) },
        ElementHandler("linearGradient") { ctx -> listOf(parseLinearGradient(ctx)) },
        ElementHandler("radialGradient") { ctx -> listOf(parseRadialGradient(ctx)) },
        ElementHandler("clipPath") { ctx -> listOf(parseClipPath(ctx)) },
        ElementHandler("path") { ctx -> listOf(parsePath(ctx)) },
        ElementHandler("circle") { ctx -> listOf(parseCircle(ctx)) },
        ElementHandler("rect") { ctx -> listOf(parseRect(ctx)) },
        ElementHandler("ellipse") { ctx -> listOf(parseEllipse(ctx)) },
        ElementHandler("line") { ctx -> listOf(parseLine(ctx)) },
        ElementHandler("polygon") { ctx -> listOf(parsePolygon(ctx)) },
        ElementHandler("polyline") { ctx -> listOf(parsePolyline(ctx)) },
        ElementHandler("title") { ctx -> listOf(parseTitle(ctx)) },
        ElementHandler("desc") { ctx -> listOf(parseDesc(ctx)) },
        ElementHandler("metadata") { ctx -> listOf(parseMetadata(ctx)) },
    )

/** Element-name index over [elementHandlersList], for `parseStartTag` lookup. */
internal val elementHandlers: Map<String, ElementHandler> =
    elementHandlersList.associateBy { it.name }

// ===========================================================================
// Element handler bodies. Each takes its [ParseContext] explicitly and reads
// the current START's attributes through `ctx`. Handlers are grouped by kind:
// containers, references (<use>/<image>), shapes, gradients, text, and
// document metadata (<title>/<desc>/<metadata>); shared attribute readers
// live at the foot of the file.
// ===========================================================================

// --- containers ------------------------------------------------------------

/**
 * Nested `<svg>`: record the "nested <svg> not yet supported" Warning,
 * then fall through to the unknown policy. Preserves both the warning AND
 * the policy-driven recursion/drop, exactly as the old `"svg"` arm did.
 * Do NOT route to [parseSvg].
 */
internal fun handleNestedSvg(ctx: ParseContext): List<SvgNode> {
    ctx.recordIssue(
        Severity.Warning,
        "nested <svg> not yet supported; treating as unknown",
        source = ctx.currentLoc(),
    )
    return ctx.handleUnknownStart()
}

/**
 * The document-root `<svg>`. Called directly from `SvgParser.parse()`, NOT
 * via the dispatch table (the `"svg"` table key is [handleNestedSvg]).
 */
internal fun parseSvg(ctx: ParseContext): SvgSvg {
    // pull.event = START, pull.name = "svg"
    val viewBox = readViewBoxAttr(ctx)
    val preserveAspectRatio = readPreserveAspectRatioAttr(ctx)
    // Read presentation attributes while the START event is still current;
    // parseContainerChildren advances the cursor past this element.
    val id = ctx.readIdAttr()
    val style = ctx.readStyleAttrs()
    val transform = ctx.readTransformAttr()
    val isSelfClose = ctx.pull.selfClose
    val children: List<SvgNode> = if (isSelfClose) emptyList() else ctx.parseContainerChildren("svg")
    return Build.svg(
        viewBox,
        children.toPersistentList(),
        preserveAspectRatio,
        style = style,
        transform = transform,
        id = id,
    )
}

internal fun parseG(ctx: ParseContext): SvgG {
    // Read attributes while the START event is current; recursing
    // into children advances the cursor past this element.
    val id = ctx.readIdAttr()
    val style = ctx.readStyleAttrs()
    val transform = ctx.readTransformAttr()
    val isSelfClose = ctx.pull.selfClose
    val children: List<SvgNode> = if (isSelfClose) emptyList() else ctx.parseContainerChildren("g")
    return Build.g(children.toPersistentList(), style, transform, id)
}

internal fun parseDefs(ctx: ParseContext): SvgDefs {
    val id = ctx.readIdAttr()
    val style = ctx.readStyleAttrs()
    val transform = ctx.readTransformAttr()
    val isSelfClose = ctx.pull.selfClose
    val children: List<SvgNode> = if (isSelfClose) emptyList() else ctx.parseContainerChildren("defs")
    return Build.defs(children.toPersistentList(), style, transform, id)
}

internal fun parseSymbol(ctx: ParseContext): SvgSymbol {
    val viewBox = readViewBoxAttr(ctx)
    val preserveAspectRatio = readPreserveAspectRatioAttr(ctx)
    // The symbol viewport clips by default; `visible`/`auto` disable.
    val overflowVisible =
        when (ctx.pull.attribute("overflow")?.trim()) {
            "visible", "auto" -> true
            else -> false
        }
    val id = ctx.readIdAttr()
    val style = ctx.readStyleAttrs()
    val transform = ctx.readTransformAttr()
    val isSelfClose = ctx.pull.selfClose
    val children: List<SvgNode> =
        if (isSelfClose) emptyList() else ctx.parseContainerChildren("symbol")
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

internal fun parseClipPath(ctx: ParseContext): SvgClipPath {
    val id = ctx.readIdAttr()
    val units =
        ctx.pull.attribute("clipPathUnits")?.let { raw ->
            parseSvgClipPathUnits(raw) ?: run {
                ctx.recordIssue(
                    Severity.Warning,
                    "could not parse clipPathUnits=\"$raw\"; using userSpaceOnUse",
                    source = ctx.currentLoc(),
                )
                null
            }
        } ?: ClipPathUnits.USER_SPACE_ON_USE
    val style = ctx.readStyleAttrs()
    val transform = ctx.readTransformAttr()
    val isSelfClose = ctx.pull.selfClose
    val children: List<SvgNode> =
        if (isSelfClose) emptyList() else ctx.parseContainerChildren("clipPath")
    return Build.clipPath(
        children = children.toPersistentList(),
        id = id,
        units = units,
        style = style,
        transform = transform,
    )
}

// --- references (<use> / <image>) ------------------------------------------

/**
 * Parse `<use>`. A use without any `href`/`xlink:href` cannot
 * reference anything — it is dropped with a warning. The leading
 * `#` of a local reference is stripped; a non-local href is kept
 * verbatim and will warn as unresolved at expansion time.
 */
internal fun parseUse(ctx: ParseContext): SvgUse? {
    val rawHref = ctx.readHrefAttr()
    val x = ctx.readFloatAttr("x") ?: 0f
    val y = ctx.readFloatAttr("y") ?: 0f
    val width = ctx.readFloatAttr("width")
    val height = ctx.readFloatAttr("height")
    val id = ctx.readIdAttr()
    val style = ctx.readStyleAttrs()
    val transform = ctx.readTransformAttr()
    if (!ctx.pull.selfClose) ctx.skipToMatchingEnd("use")
    if (rawHref == null) {
        ctx.recordIssue(
            Severity.Warning,
            "<use> without href; element dropped",
            source = ctx.currentLoc(),
        )
        return null
    }
    return Build.use(
        href = rawHref.removePrefix("#"),
        x = x,
        y = y,
        width = width,
        height = height,
        style = style,
        transform = transform,
        id = id,
    )
}

/**
 * Parse `<image>`. The href stays an [ImageRef.Unresolved] —
 * resolution is the separate [loadAssets] pass. An image without
 * any `href`/`xlink:href` references nothing and is dropped with a
 * warning. Missing `width`/`height` stay null (SVG2 `auto`: the
 * intrinsic size of the resolved image).
 */
internal fun parseImage(ctx: ParseContext): SvgImage? {
    val rawHref = ctx.readHrefAttr()
    val x = ctx.readFloatAttr("x") ?: 0f
    val y = ctx.readFloatAttr("y") ?: 0f
    val width = ctx.readFloatAttr("width")
    val height = ctx.readFloatAttr("height")
    val preserveAspectRatio = readPreserveAspectRatioAttr(ctx)
    val id = ctx.readIdAttr()
    val style = ctx.readStyleAttrs()
    val transform = ctx.readTransformAttr()
    if (!ctx.pull.selfClose) ctx.skipToMatchingEnd("image")
    if (rawHref == null) {
        ctx.recordIssue(
            Severity.Warning,
            "<image> without href; element dropped",
            source = ctx.currentLoc(),
        )
        return null
    }
    return Build.image(
        href = ImageRef.Unresolved(rawHref),
        x = x,
        y = y,
        width = width,
        height = height,
        preserveAspectRatio = preserveAspectRatio,
        style = style,
        transform = transform,
        id = id,
    )
}

// --- gradients -------------------------------------------------------------

internal fun parseLinearGradient(ctx: ParseContext): SvgLinearGradient {
    val x1 = ctx.readLengthAttr("x1")
    val y1 = ctx.readLengthAttr("y1")
    val x2 = ctx.readLengthAttr("x2")
    val y2 = ctx.readLengthAttr("y2")
    val common = readGradientCommonAttrs(ctx)
    val stops = if (ctx.pull.selfClose) emptyList() else parseGradientStops(ctx, "linearGradient")
    return Build.linearGradient(
        id = common.id,
        x1 = x1,
        y1 = y1,
        x2 = x2,
        y2 = y2,
        gradientUnits = common.units,
        gradientTransform = common.transform,
        spreadMethod = common.spread,
        href = common.href,
        stops = stops.toPersistentList(),
        color = common.color,
    )
}

internal fun parseRadialGradient(ctx: ParseContext): SvgRadialGradient {
    val cx = ctx.readLengthAttr("cx")
    val cy = ctx.readLengthAttr("cy")
    val r = ctx.readLengthAttr("r")
    val fx = ctx.readLengthAttr("fx")
    val fy = ctx.readLengthAttr("fy")
    val fr = ctx.readLengthAttr("fr")
    val common = readGradientCommonAttrs(ctx)
    val stops = if (ctx.pull.selfClose) emptyList() else parseGradientStops(ctx, "radialGradient")
    return Build.radialGradient(
        id = common.id,
        cx = cx,
        cy = cy,
        r = r,
        fx = fx,
        fy = fy,
        fr = fr,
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
    val units: GradientUnits?,
    val transform: Affine?,
    val spread: SpreadMethod?,
    val href: String?,
    val color: Color?,
)

/** The attributes shared by both gradient elements. Unset stays null. */
private fun readGradientCommonAttrs(ctx: ParseContext): GradientCommonAttrs =
    GradientCommonAttrs(
        id = ctx.readIdAttr(),
        units = ctx.readAttr("gradientUnits", ::parseSvgGradientUnits),
        transform =
            ctx.pull.attribute("gradientTransform")?.let { raw ->
                parseSvgTransform(raw) ?: run {
                    ctx.recordIssue(
                        Severity.Warning,
                        "could not parse gradientTransform=\"$raw\"; ignoring the attribute",
                        source = ctx.currentLoc(),
                    )
                    null
                }
            },
        spread = ctx.readAttr("spreadMethod", ::parseSvgSpreadMethod),
        href = ctx.readHrefAttr()?.removePrefix("#"),
        // Feeds stop-color="currentColor" resolution at the
        // definition site (the cascade rewrites the sentinel).
        color = ctx.readAttr("color", ::parseSvgColor),
    )

/**
 * Read `<stop>` children until the gradient's end tag. Offsets are
 * clamped to `0..1` and made non-decreasing per the SVG stop-list
 * normalization. Non-stop children are skipped with an Info issue.
 */
private fun parseGradientStops(
    ctx: ParseContext,
    parentName: String,
): List<SvgStop> {
    val stops = mutableListOf<SvgStop>()
    while (ctx.pull.next() != XmlEvent.EOF) {
        when (ctx.pull.event) {
            XmlEvent.START -> {
                when (ctx.pull.name) {
                    "stop" -> {
                        stops += parseStop(ctx, floor = stops.lastOrNull()?.offset ?: 0f)
                        if (!ctx.pull.selfClose) ctx.skipToMatchingEnd("stop")
                    }

                    else -> {
                        ctx.recordIssue(
                            Severity.Info,
                            "skipping unsupported element <${ctx.pull.name}> inside <$parentName>",
                            source = ctx.currentLoc(),
                        )
                        if (!ctx.pull.selfClose) ctx.skipToMatchingEnd(ctx.pull.name)
                    }
                }
            }

            XmlEvent.END -> {
                return stops
            }

            XmlEvent.TEXT -> {
                Unit
            }

            XmlEvent.EOF -> {
                break
            }
        }
    }
    ctx.recordIssue(
        Severity.Warning,
        "reached end of input without closing <$parentName>",
        source = ctx.currentLoc(),
    )
    return stops
}

/** One `<stop>`: offset (number or %), stop-color, stop-opacity, on both surfaces. */
private fun parseStop(
    ctx: ParseContext,
    floor: Float,
): SvgStop {
    val offset = ctx.readAttr("offset", ::parseSvgOpacity) ?: 0f
    var color: Color? = ctx.readAttr("stop-color", ::parseSvgColor)
    var opacity: Float? = ctx.readAttr("stop-opacity", ::parseSvgOpacity)
    ctx.pull.attribute("style")?.let { styleRaw ->
        for (decl in parseStyleDeclarations(styleRaw)) {
            when (decl.property) {
                "stop-color" -> color = ctx.coerceDecl("stop-color", decl.value, ::parseSvgColor) ?: color
                "stop-opacity" -> opacity = ctx.coerceDecl("stop-opacity", decl.value, ::parseSvgOpacity) ?: opacity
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

// --- shapes ----------------------------------------------------------------

internal fun parsePath(ctx: ParseContext): SvgPath {
    val d = ctx.readPathDataAttr()
    val id = ctx.readIdAttr()
    val style = ctx.readStyleAttrs()
    val transform = ctx.readTransformAttr()
    if (!ctx.pull.selfClose) ctx.skipToMatchingEnd("path")
    return Build.path(d = d, style = style, transform = transform, id = id)
}

internal fun parseCircle(ctx: ParseContext): SvgCircle {
    val cx = ctx.readFloatAttr("cx") ?: 0f
    val cy = ctx.readFloatAttr("cy") ?: 0f
    val r = ctx.readFloatAttr("r") ?: 0f
    val id = ctx.readIdAttr()
    val style = ctx.readStyleAttrs()
    val transform = ctx.readTransformAttr()
    val isSelfClose = ctx.pull.selfClose
    if (!isSelfClose) ctx.skipToMatchingEnd("circle")
    return Build.circle(cx = cx, cy = cy, r = r, style = style, transform = transform, id = id)
}

internal fun parseRect(ctx: ParseContext): SvgRect {
    val x = ctx.readFloatAttr("x") ?: 0f
    val y = ctx.readFloatAttr("y") ?: 0f
    val width = ctx.readFloatAttr("width") ?: 0f
    val height = ctx.readFloatAttr("height") ?: 0f
    ctx.warnIfNegative("width", width)
    ctx.warnIfNegative("height", height)
    val rx = ctx.readFloatAttr("rx")
    val ry = ctx.readFloatAttr("ry")
    val id = ctx.readIdAttr()
    val style = ctx.readStyleAttrs()
    val transform = ctx.readTransformAttr()
    if (!ctx.pull.selfClose) ctx.skipToMatchingEnd("rect")
    return Build.rect(
        x = x,
        y = y,
        width = width,
        height = height,
        rx = rx,
        ry = ry,
        style = style,
        transform = transform,
        id = id,
    )
}

internal fun parseEllipse(ctx: ParseContext): SvgEllipse {
    val cx = ctx.readFloatAttr("cx") ?: 0f
    val cy = ctx.readFloatAttr("cy") ?: 0f
    val rx = ctx.readFloatAttr("rx") ?: 0f
    val ry = ctx.readFloatAttr("ry") ?: 0f
    ctx.warnIfNegative("rx", rx)
    ctx.warnIfNegative("ry", ry)
    val id = ctx.readIdAttr()
    val style = ctx.readStyleAttrs()
    val transform = ctx.readTransformAttr()
    if (!ctx.pull.selfClose) ctx.skipToMatchingEnd("ellipse")
    return Build.ellipse(
        cx = cx,
        cy = cy,
        rx = rx,
        ry = ry,
        style = style,
        transform = transform,
        id = id,
    )
}

internal fun parseLine(ctx: ParseContext): SvgLine {
    val x1 = ctx.readFloatAttr("x1") ?: 0f
    val y1 = ctx.readFloatAttr("y1") ?: 0f
    val x2 = ctx.readFloatAttr("x2") ?: 0f
    val y2 = ctx.readFloatAttr("y2") ?: 0f
    val id = ctx.readIdAttr()
    val style = ctx.readStyleAttrs()
    val transform = ctx.readTransformAttr()
    if (!ctx.pull.selfClose) ctx.skipToMatchingEnd("line")
    return Build.line(
        x1 = x1,
        y1 = y1,
        x2 = x2,
        y2 = y2,
        style = style,
        transform = transform,
        id = id,
    )
}

internal fun parsePolygon(ctx: ParseContext): SvgPolygon {
    val points = readPointsAttr(ctx)
    val id = ctx.readIdAttr()
    val style = ctx.readStyleAttrs()
    val transform = ctx.readTransformAttr()
    if (!ctx.pull.selfClose) ctx.skipToMatchingEnd("polygon")
    return Build.polygon(
        points = points.toPersistentList(),
        style = style,
        transform = transform,
        id = id,
    )
}

internal fun parsePolyline(ctx: ParseContext): SvgPolyline {
    val points = readPointsAttr(ctx)
    val id = ctx.readIdAttr()
    val style = ctx.readStyleAttrs()
    val transform = ctx.readTransformAttr()
    if (!ctx.pull.selfClose) ctx.skipToMatchingEnd("polyline")
    return Build.polyline(
        points = points.toPersistentList(),
        style = style,
        transform = transform,
        id = id,
    )
}

private fun readPointsAttr(ctx: ParseContext): List<Point> {
    val raw = ctx.pull.attribute("points") ?: return emptyList()
    val parsed = parseSvgPoints(raw)
    if (!parsed.complete) {
        ctx.recordIssue(
            Severity.Warning,
            "malformed points list; rendering the first ${parsed.points.size} point(s)",
            source = ctx.currentLoc(),
        )
    }
    return parsed.points
}

// --- text ------------------------------------------------------------------

/**
 * Parse `<text>`: character data and `<tspan>` children collect
 * into [SvgTextRun]s. `x`/`y` accept coordinate LISTS per spec;
 * v1 honours the first value. Leading/trailing whitespace of the
 * whole element is trimmed after the default XML collapse.
 */
internal fun parseText(ctx: ParseContext): SvgText {
    val x = ctx.readAttr("x", ::parseSvgFirstNumber) ?: 0f
    val y = ctx.readAttr("y", ::parseSvgFirstNumber) ?: 0f
    val id = ctx.readIdAttr()
    val style = ctx.readStyleAttrs()
    val transform = ctx.readTransformAttr()
    val runs = if (ctx.pull.selfClose) emptyList() else parseTextRuns(ctx, "text")
    return Build.text(
        x = x,
        y = y,
        runs = trimRunEdges(runs).toPersistentList(),
        style = style,
        transform = transform,
        id = id,
    )
}

/**
 * Collect [SvgTextRun]s until the matching end tag. Character
 * data goes through the SVG DEFAULT whitespace collapse
 * (newlines dropped, tabs to spaces, runs of spaces folded);
 * `xml:space="preserve"` is not modeled (documented best-effort).
 * Non-tspan child elements are skipped with an Info issue.
 */
private fun parseTextRuns(
    ctx: ParseContext,
    parentName: String,
): List<SvgTextRun> {
    val runs = mutableListOf<SvgTextRun>()
    while (ctx.pull.next() != XmlEvent.EOF) {
        when (ctx.pull.event) {
            XmlEvent.TEXT -> {
                val collapsed = collapseTextWhitespace(ctx.pull.text)
                if (collapsed.isNotBlank()) runs += SvgTextRun.Text(collapsed)
            }

            XmlEvent.START -> {
                when (ctx.pull.name) {
                    "tspan" -> {
                        runs += parseTspan(ctx)
                    }

                    else -> {
                        ctx.recordIssue(
                            Severity.Info,
                            "skipping <${ctx.pull.name}> inside <$parentName>",
                            source = ctx.currentLoc(),
                        )
                        if (!ctx.pull.selfClose) ctx.skipToMatchingEnd(ctx.pull.name)
                    }
                }
            }

            XmlEvent.END -> {
                return runs
            }

            XmlEvent.EOF -> {
                break
            }
        }
    }
    ctx.recordIssue(
        Severity.Warning,
        "reached end of input without closing <$parentName>",
        source = ctx.currentLoc(),
    )
    return runs
}

private fun parseTspan(ctx: ParseContext): SvgTextRun.Tspan {
    val x = ctx.readAttr("x", ::parseSvgFirstNumber)
    val y = ctx.readAttr("y", ::parseSvgFirstNumber)
    val dx = ctx.readAttr("dx", ::parseSvgFirstNumber) ?: 0f
    val dy = ctx.readAttr("dy", ::parseSvgFirstNumber) ?: 0f
    val style = ctx.readStyleAttrs()
    val runs = if (ctx.pull.selfClose) emptyList() else parseTextRuns(ctx, "tspan")
    return SvgTextRun.Tspan(
        x = x,
        y = y,
        dx = dx,
        dy = dy,
        runs = runs.toPersistentList(),
        style = style,
    )
}

/** SVG default whitespace handling: drop newlines, tab→space, fold space runs. */
private fun collapseTextWhitespace(raw: String): String =
    raw
        .replace("\n", "")
        .replace("\r", "")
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

        is SvgTextRun.Tspan -> {
            Unit
        }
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

        is SvgTextRun.Tspan -> {
            Unit
        }
    }
    return out
}

// --- document metadata (<title> / <desc> / <metadata>) ---------------------

/**
 * `<title>`. Reads `id` BEFORE the text content (the content read advances
 * the cursor past the START), preserving the old arm's ordering literally —
 * which is why it is its own handler rather than an inlined lambda.
 */
internal fun parseTitle(ctx: ParseContext): SvgNode {
    val id = ctx.readIdAttr()
    return Build.title(parseTextContent(ctx, "title"), id = id)
}

/**
 * `<desc>`. Reads `id` BEFORE the text content, mirroring [parseTitle].
 */
internal fun parseDesc(ctx: ParseContext): SvgNode {
    val id = ctx.readIdAttr()
    return Build.desc(parseTextContent(ctx, "desc"), id = id)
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
    if (ctx.pull.selfClose) return ""
    val sb = StringBuilder()
    var depth = 1
    while (ctx.pull.next() != XmlEvent.EOF) {
        when (ctx.pull.event) {
            XmlEvent.TEXT -> {
                sb.append(ctx.pull.text)
            }

            XmlEvent.START -> {
                if (!ctx.pull.selfClose) depth++
            }

            XmlEvent.END -> {
                depth--
                if (depth == 0) return sb.toString().trim()
            }

            XmlEvent.EOF -> {
                break
            }
        }
    }
    ctx.recordIssue(
        Severity.Warning,
        "reached end of input without closing <$startName>",
        source = ctx.currentLoc(),
    )
    return sb.toString().trim()
}

/**
 * Capture the inner XML of `<metadata>` verbatim: slice the raw
 * source between the end of the start tag and the start of the
 * matching end tag (no re-serialization, no entity decoding).
 */
internal fun parseMetadata(ctx: ParseContext): SvgMetadata {
    val id = ctx.readIdAttr()
    if (ctx.pull.selfClose) return Build.metadata("", id = id)
    val contentStart = ctx.pull.scanOffset
    ctx.skipToMatchingEnd("metadata")
    // On EOF, eventOffset sits at end-of-input — the capture
    // degrades to "everything that was there".
    return Build.metadata(ctx.xml.substring(contentStart, ctx.pull.eventOffset), id = id)
}

// --- shared viewport attribute readers -------------------------------------

/**
 * Read the optional `viewBox` of the current viewport element
 * (`<svg>`/`<symbol>`). A malformed value is dropped with a Warning,
 * so the element falls back to no explicit view box.
 */
private fun readViewBoxAttr(ctx: ParseContext): Rect? =
    ctx.pull.attribute("viewBox")?.let { raw ->
        parseSvgViewBox(raw) ?: run {
            ctx.recordIssue(
                Severity.Warning,
                "could not parse viewBox=\"$raw\"; dropped",
                source = ctx.currentLoc(),
            )
            null
        }
    }

/**
 * Read the `preserveAspectRatio` of the current viewport element
 * (`<svg>`/`<symbol>`/`<image>`). Absent or malformed values fall back
 * to [PreserveAspectRatio.DEFAULT] (a malformed value also warns).
 */
private fun readPreserveAspectRatioAttr(ctx: ParseContext): PreserveAspectRatio =
    ctx.pull.attribute("preserveAspectRatio")?.let { raw ->
        parseSvgPreserveAspectRatio(raw) ?: run {
            ctx.recordIssue(
                Severity.Warning,
                "could not parse preserveAspectRatio=\"$raw\"; using default",
                source = ctx.currentLoc(),
            )
            null
        }
    } ?: PreserveAspectRatio.DEFAULT
