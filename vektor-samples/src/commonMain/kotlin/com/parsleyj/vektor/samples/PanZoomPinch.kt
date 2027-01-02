package com.parsleyj.vektor.samples

import com.parsleyj.vektor.document.geometry.Point
import kotlin.math.sqrt

/** Two pinch points closer than this give no usable scale factor, so the pinch leaves zoom alone. */
private const val DEGENERATE_PINCH_DISTANCE: Float = 1e-3f

/**
 * One pinch step between two pointers. [prevA] and [prevB] are where they were, [a] and [b] where they
 * are now, all in the frame of [state]'s viewBox. The step zooms by the change in their distance about
 * their previous midpoint, then pans so that midpoint lands under the new one.
 */
internal fun pinch(
    state: PanZoomState,
    prevA: Point,
    prevB: Point,
    a: Point,
    b: Point,
): PanZoomState {
    val pivot = midpoint(a = prevA, b = prevB)
    val zoomed = state.zoomAround(pivot = pivot, factor = pinchFactor(prevA = prevA, prevB = prevB, a = a, b = b))
    val newMidpoint = remapPoint(point = midpoint(a = a, b = b), from = state.viewBox, to = zoomed.viewBox)
    val delta = Point(x = newMidpoint.x - pivot.x, y = newMidpoint.y - pivot.y)
    return zoomed.moveView(view = panView(view = zoomed.viewBox, delta = delta))
}

/** Ratio of the distance between [a] and [b] to the distance between [prevA] and [prevB]. */
internal fun pinchFactor(
    prevA: Point,
    prevB: Point,
    a: Point,
    b: Point,
): Float {
    val before = distance(a = prevA, b = prevB)
    if (before < DEGENERATE_PINCH_DISTANCE) {
        return 1f
    }
    return distance(a = a, b = b) / before
}

/** The point halfway between [a] and [b]. */
internal fun midpoint(
    a: Point,
    b: Point,
): Point = Point(x = (a.x + b.x) / 2f, y = (a.y + b.y) / 2f)

/** Straight-line distance between [a] and [b]. */
internal fun distance(
    a: Point,
    b: Point,
): Float {
    val dx = a.x - b.x
    val dy = a.y - b.y
    return sqrt(x = dx * dx + dy * dy)
}
