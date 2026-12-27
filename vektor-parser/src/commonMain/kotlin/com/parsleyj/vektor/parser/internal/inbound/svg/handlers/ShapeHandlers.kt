package com.parsleyj.vektor.parser.internal.inbound.svg.handlers

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgEllipse
import com.parsleyj.vektor.core.model.SvgLine
import com.parsleyj.vektor.core.model.SvgPath
import com.parsleyj.vektor.core.model.SvgPolygon
import com.parsleyj.vektor.core.model.SvgPolyline
import com.parsleyj.vektor.core.model.SvgRect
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
        ctx.skipToMatchingEnd(name)
    }
    val node = Build.path(d = d, style = common.style, transform = common.transform, id = common.id)
    ctx.record(node.nodeId, name, common)
    return node
}

internal fun parseCircle(
    ctx: ParseContext,
    name: String,
): SvgCircle {
    val cx = ctx.readCoordAttr("cx", ViewportAxis.HORIZONTAL) ?: 0f
    val cy = ctx.readCoordAttr("cy", ViewportAxis.VERTICAL) ?: 0f
    val r = ctx.readCoordAttr("r", ViewportAxis.DIAGONAL) ?: 0f
    val common = ctx.readCommonStylable()
    if (!ctx.pull.selfClose) {
        ctx.skipToMatchingEnd(name)
    }
    val node = Build.circle(cx = cx, cy = cy, r = r, style = common.style, transform = common.transform, id = common.id)
    ctx.record(node.nodeId, name, common)
    return node
}

internal fun parseRect(
    ctx: ParseContext,
    name: String,
): SvgRect {
    val x = ctx.readCoordAttr("x", ViewportAxis.HORIZONTAL) ?: 0f
    val y = ctx.readCoordAttr("y", ViewportAxis.VERTICAL) ?: 0f
    val width = ctx.readCoordAttr("width", ViewportAxis.HORIZONTAL) ?: 0f
    val height = ctx.readCoordAttr("height", ViewportAxis.VERTICAL) ?: 0f
    ctx.warnIfNegative("width", width)
    ctx.warnIfNegative("height", height)
    val rx = ctx.readCoordAttr("rx", ViewportAxis.HORIZONTAL)
    val ry = ctx.readCoordAttr("ry", ViewportAxis.VERTICAL)
    val common = ctx.readCommonStylable()
    if (!ctx.pull.selfClose) {
        ctx.skipToMatchingEnd(name)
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
    ctx.record(node.nodeId, name, common)
    return node
}

internal fun parseEllipse(
    ctx: ParseContext,
    name: String,
): SvgEllipse {
    val cx = ctx.readCoordAttr("cx", ViewportAxis.HORIZONTAL) ?: 0f
    val cy = ctx.readCoordAttr("cy", ViewportAxis.VERTICAL) ?: 0f
    // An absent rx/ry stays null = auto: the radius mirrors the other axis at
    // projection time (SVG2 §10.4). Only an explicitly-present negative radius
    // is an authoring error worth warning about — the auto default is legitimate.
    val rx = ctx.readCoordAttr("rx", ViewportAxis.HORIZONTAL)
    val ry = ctx.readCoordAttr("ry", ViewportAxis.VERTICAL)
    rx?.let { ctx.warnIfNegative("rx", it) }
    ry?.let { ctx.warnIfNegative("ry", it) }
    val common = ctx.readCommonStylable()
    if (!ctx.pull.selfClose) {
        ctx.skipToMatchingEnd(name)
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
    ctx.record(node.nodeId, name, common)
    return node
}

internal fun parseLine(
    ctx: ParseContext,
    name: String,
): SvgLine {
    val x1 = ctx.readCoordAttr("x1", ViewportAxis.HORIZONTAL) ?: 0f
    val y1 = ctx.readCoordAttr("y1", ViewportAxis.VERTICAL) ?: 0f
    val x2 = ctx.readCoordAttr("x2", ViewportAxis.HORIZONTAL) ?: 0f
    val y2 = ctx.readCoordAttr("y2", ViewportAxis.VERTICAL) ?: 0f
    val common = ctx.readCommonStylable()
    if (!ctx.pull.selfClose) {
        ctx.skipToMatchingEnd(name)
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
    ctx.record(node.nodeId, name, common)
    return node
}

internal fun parsePolygon(
    ctx: ParseContext,
    name: String,
): SvgPolygon {
    val points = readPointsAttr(ctx)
    val common = ctx.readCommonStylable()
    if (!ctx.pull.selfClose) {
        ctx.skipToMatchingEnd(name)
    }
    val node =
        Build.polygon(
            points = points.toPersistentList(),
            style = common.style,
            transform = common.transform,
            id = common.id,
        )
    ctx.record(node.nodeId, name, common)
    return node
}

internal fun parsePolyline(
    ctx: ParseContext,
    name: String,
): SvgPolyline {
    val points = readPointsAttr(ctx)
    val common = ctx.readCommonStylable()
    if (!ctx.pull.selfClose) {
        ctx.skipToMatchingEnd(name)
    }
    val node =
        Build.polyline(
            points = points.toPersistentList(),
            style = common.style,
            transform = common.transform,
            id = common.id,
        )
    ctx.record(node.nodeId, name, common)
    return node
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
