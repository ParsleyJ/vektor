package com.parsleyj.vektor.parser.internal.inbound.svg.handlers

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgEllipse
import com.parsleyj.vektor.document.model.SvgLine
import com.parsleyj.vektor.document.model.SvgPath
import com.parsleyj.vektor.document.model.SvgPolygon
import com.parsleyj.vektor.document.model.SvgPolyline
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.ViewportAxis
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgPoints
import kotlinx.collections.immutable.toPersistentList

// Shape handlers (split from ElementHandlers.kt): the leaf geometry
// elements — `<path>`, `<circle>`, `<rect>`, `<ellipse>`, `<line>`,
// `<polygon>`, `<polyline>` — plus the shared `points` reader.

internal fun parsePath(
    ctx: ParseContext,
    name: String,
): SvgPath {
    val d = ctx.readPathDataAttr()
    val common = ctx.readCommonStylable()
    if (!ctx.pull.selfClose) {
        ctx.skipToMatchingEnd(startName = name)
    }
    val node = Build.path(d = d, style = common.style, transform = common.transform, id = common.id)
    ctx.record(nodeId = node.nodeId, tag = name, common = common)
    return node
}

internal fun parseCircle(
    ctx: ParseContext,
    name: String,
): SvgCircle {
    val cx = ctx.readCoordAttr(name = "cx", axis = ViewportAxis.HORIZONTAL) ?: 0f
    val cy = ctx.readCoordAttr(name = "cy", axis = ViewportAxis.VERTICAL) ?: 0f
    val r = ctx.readCoordAttr(name = "r", axis = ViewportAxis.DIAGONAL) ?: 0f
    val common = ctx.readCommonStylable()
    if (!ctx.pull.selfClose) {
        ctx.skipToMatchingEnd(startName = name)
    }
    val node = Build.circle(cx = cx, cy = cy, r = r, style = common.style, transform = common.transform, id = common.id)
    ctx.record(nodeId = node.nodeId, tag = name, common = common)
    return node
}

internal fun parseRect(
    ctx: ParseContext,
    name: String,
): SvgRect {
    val x = ctx.readCoordAttr(name = "x", axis = ViewportAxis.HORIZONTAL) ?: 0f
    val y = ctx.readCoordAttr(name = "y", axis = ViewportAxis.VERTICAL) ?: 0f
    val width = ctx.readCoordAttr(name = "width", axis = ViewportAxis.HORIZONTAL) ?: 0f
    val height = ctx.readCoordAttr(name = "height", axis = ViewportAxis.VERTICAL) ?: 0f
    ctx.warnIfNegative(name = "width", value = width)
    ctx.warnIfNegative(name = "height", value = height)
    val rx = ctx.readCoordAttr(name = "rx", axis = ViewportAxis.HORIZONTAL)
    val ry = ctx.readCoordAttr(name = "ry", axis = ViewportAxis.VERTICAL)
    val common = ctx.readCommonStylable()
    if (!ctx.pull.selfClose) {
        ctx.skipToMatchingEnd(startName = name)
    }
    val node =
        Build.rect(
            x = x,
            y = y,
            width = width,
            height = height,
            rx = rx,
            ry = ry,
            style = common.style,
            transform = common.transform,
            id = common.id,
        )
    ctx.record(nodeId = node.nodeId, tag = name, common = common)
    return node
}

internal fun parseEllipse(
    ctx: ParseContext,
    name: String,
): SvgEllipse {
    val cx = ctx.readCoordAttr(name = "cx", axis = ViewportAxis.HORIZONTAL) ?: 0f
    val cy = ctx.readCoordAttr(name = "cy", axis = ViewportAxis.VERTICAL) ?: 0f
    // An absent rx/ry stays null = auto: the radius mirrors the other axis at
    // projection time (SVG2 §10.4). Only an explicitly-present negative radius
    // is an authoring error worth warning about — the auto default is legitimate.
    val rx = ctx.readCoordAttr(name = "rx", axis = ViewportAxis.HORIZONTAL)
    val ry = ctx.readCoordAttr(name = "ry", axis = ViewportAxis.VERTICAL)
    rx?.let { ctx.warnIfNegative(name = "rx", value = it) }
    ry?.let { ctx.warnIfNegative(name = "ry", value = it) }
    val common = ctx.readCommonStylable()
    if (!ctx.pull.selfClose) {
        ctx.skipToMatchingEnd(startName = name)
    }
    val node =
        Build.ellipse(
            cx = cx,
            cy = cy,
            rx = rx,
            ry = ry,
            style = common.style,
            transform = common.transform,
            id = common.id,
        )
    ctx.record(nodeId = node.nodeId, tag = name, common = common)
    return node
}

internal fun parseLine(
    ctx: ParseContext,
    name: String,
): SvgLine {
    val x1 = ctx.readCoordAttr(name = "x1", axis = ViewportAxis.HORIZONTAL) ?: 0f
    val y1 = ctx.readCoordAttr(name = "y1", axis = ViewportAxis.VERTICAL) ?: 0f
    val x2 = ctx.readCoordAttr(name = "x2", axis = ViewportAxis.HORIZONTAL) ?: 0f
    val y2 = ctx.readCoordAttr(name = "y2", axis = ViewportAxis.VERTICAL) ?: 0f
    val common = ctx.readCommonStylable()
    if (!ctx.pull.selfClose) {
        ctx.skipToMatchingEnd(startName = name)
    }
    val node =
        Build.line(
            x1 = x1,
            y1 = y1,
            x2 = x2,
            y2 = y2,
            style = common.style,
            transform = common.transform,
            id = common.id,
        )
    ctx.record(nodeId = node.nodeId, tag = name, common = common)
    return node
}

internal fun parsePolygon(
    ctx: ParseContext,
    name: String,
): SvgPolygon {
    val points = readPointsAttr(ctx = ctx)
    val common = ctx.readCommonStylable()
    if (!ctx.pull.selfClose) {
        ctx.skipToMatchingEnd(startName = name)
    }
    val node =
        Build.polygon(
            points = points.toPersistentList(),
            style = common.style,
            transform = common.transform,
            id = common.id,
        )
    ctx.record(nodeId = node.nodeId, tag = name, common = common)
    return node
}

internal fun parsePolyline(
    ctx: ParseContext,
    name: String,
): SvgPolyline {
    val points = readPointsAttr(ctx = ctx)
    val common = ctx.readCommonStylable()
    if (!ctx.pull.selfClose) {
        ctx.skipToMatchingEnd(startName = name)
    }
    val node =
        Build.polyline(
            points = points.toPersistentList(),
            style = common.style,
            transform = common.transform,
            id = common.id,
        )
    ctx.record(nodeId = node.nodeId, tag = name, common = common)
    return node
}

private fun readPointsAttr(ctx: ParseContext): List<Point> {
    val raw = ctx.pull.attribute(name = "points") ?: return emptyList()
    val parsed = parseSvgPoints(raw = raw)
    if (!parsed.complete) {
        ctx.recordIssue(
            severity = Severity.Warning,
            message = "malformed points list; rendering the first ${parsed.points.size} point(s)",
            source = ctx.currentLoc(),
        )
    }
    return parsed.points
}
