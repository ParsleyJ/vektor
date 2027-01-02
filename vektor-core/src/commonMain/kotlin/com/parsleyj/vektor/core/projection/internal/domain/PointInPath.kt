package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.style.FillRule

/** Floats per chord in a flattened chord list: x0, y0, x1, y1. */
private const val FLOATS_PER_CHORD: Int = 4
private const val OFFSET_Y0: Int = 1
private const val OFFSET_X1: Int = 2
private const val OFFSET_Y1: Int = 3

/**
 * Whether [point] lies inside the closed outline made of [chords] under [fillRule].
 *
 * [chords] is a flattened outline (see `flattenedChords(closeSubpaths = true)`),
 * so every subpath is already closed. A point on the outline itself is not
 * specified; hit testing treats it as whatever the crossing test yields.
 *
 * Non-zero winding counts the signed crossings; even-odd uses the parity of
 * the same count, which is the parity of the signed winding too.
 */
internal fun pointInChords(
    chords: List<Float>,
    point: Point,
    fillRule: FillRule,
): Boolean {
    var winding = 0
    for (i in 0 until chords.size step FLOATS_PER_CHORD) {
        val x0 = chords[i]
        val y0 = chords[i + OFFSET_Y0]
        val x1 = chords[i + OFFSET_X1]
        val y1 = chords[i + OFFSET_Y1]
        val side = (x1 - x0) * (point.y - y0) - (point.x - x0) * (y1 - y0)
        if (y0 <= point.y) {
            if (y1 > point.y && side > 0f) {
                winding++
            }
        } else if (y1 <= point.y && side < 0f) {
            winding--
        }
    }
    return when (fillRule) {
        FillRule.NonZero -> winding != 0
        FillRule.EvenOdd -> winding % 2 != 0
    }
}

/**
 * Whether [point] is within [radius] of any chord in [chords]. Used for the
 * stroke band of a path, where [radius] is half the stroke width.
 */
internal fun anyChordWithin(
    chords: List<Float>,
    point: Point,
    radius: Float,
): Boolean {
    val limit = radius * radius
    for (i in 0 until chords.size step FLOATS_PER_CHORD) {
        val start = Point(x = chords[i], y = chords[i + OFFSET_Y0])
        val end = Point(x = chords[i + OFFSET_X1], y = chords[i + OFFSET_Y1])
        if (segmentDistanceSquared(start = start, end = end, point = point) <= limit) {
            return true
        }
    }
    return false
}

/** Squared distance from [point] to the segment [start]-[end]; the endpoint when degenerate. */
private fun segmentDistanceSquared(
    start: Point,
    end: Point,
    point: Point,
): Float {
    val dx = end.x - start.x
    val dy = end.y - start.y
    val lengthSquared = dx * dx + dy * dy
    val t =
        if (lengthSquared > 0f) {
            (((point.x - start.x) * dx + (point.y - start.y) * dy) / lengthSquared).coerceIn(
                minimumValue = 0f,
                maximumValue = 1f,
            )
        } else {
            0f
        }
    val nearestX = start.x + t * dx - point.x
    val nearestY = start.y + t * dy - point.y
    return nearestX * nearestX + nearestY * nearestY
}
