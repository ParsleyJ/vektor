package com.parsleyj.vektor.core

import kotlin.math.sqrt

/**
 * Compute a COVERING axis-aligned bounding box for [data] in path-local
 * space, or `null` when the path has no geometry (no commands, or only
 * [PathCommand.Close]).
 *
 * Covering, not tight: Bézier segments contribute their control-point
 * hull (a curve never leaves it), and an [PathCommand.ArcTo]
 * contributes the FULL rotated-ellipse box around its computed center
 * — both can exceed the drawn geometry but never undershoot it. That
 * is the contract consumers rely on (the renderer's `saveLayer` rect
 * clips to bounds; container unions and slot bounds want supersets).
 * Tightening to curve extrema is a documented follow-up.
 */
internal fun pathBounds(data: PathData): Rect? {
    var minX = Float.POSITIVE_INFINITY
    var minY = Float.POSITIVE_INFINITY
    var maxX = Float.NEGATIVE_INFINITY
    var maxY = Float.NEGATIVE_INFINITY
    var any = false
    fun pt(x: Float, y: Float) {
        any = true
        if (x < minX) minX = x
        if (y < minY) minY = y
        if (x > maxX) maxX = x
        if (y > maxY) maxY = y
    }

    // Current point and subpath start; (0,0) until the first MoveTo —
    // drawing commands include it defensively so a MoveTo-less DSL path
    // is still covered.
    var cx = 0f
    var cy = 0f
    var sx = 0f
    var sy = 0f
    for (cmd in data.commands) {
        when (cmd) {
            is PathCommand.MoveTo -> {
                pt(cmd.x, cmd.y)
                cx = cmd.x; cy = cmd.y
                sx = cmd.x; sy = cmd.y
            }
            is PathCommand.LineTo -> {
                pt(cx, cy); pt(cmd.x, cmd.y)
                cx = cmd.x; cy = cmd.y
            }
            is PathCommand.CubicTo -> {
                pt(cx, cy); pt(cmd.x1, cmd.y1); pt(cmd.x2, cmd.y2); pt(cmd.x, cmd.y)
                cx = cmd.x; cy = cmd.y
            }
            is PathCommand.QuadTo -> {
                pt(cx, cy); pt(cmd.x1, cmd.y1); pt(cmd.x, cmd.y)
                cx = cmd.x; cy = cmd.y
            }
            is PathCommand.ArcTo -> {
                pt(cx, cy); pt(cmd.x, cmd.y)
                val center = arcCenterParameterization(cx, cy, cmd)
                if (center != null) {
                    // Extents of the rotated ellipse: the box that covers
                    // any sweep of it.
                    val rxCos = center.rx * center.cosPhi
                    val rxSin = center.rx * center.sinPhi
                    val ryCos = center.ry * center.cosPhi
                    val rySin = center.ry * center.sinPhi
                    val ex = sqrt(rxCos * rxCos + rySin * rySin)
                    val ey = sqrt(rxSin * rxSin + ryCos * ryCos)
                    pt(center.cx - ex, center.cy - ey)
                    pt(center.cx + ex, center.cy + ey)
                }
                cx = cmd.x; cy = cmd.y
            }
            PathCommand.Close -> {
                cx = sx; cy = sy
            }
        }
    }
    return if (any) Rect(minX, minY, maxX - minX, maxY - minY) else null
}
