package com.parsleyj.vektor.samples

import com.parsleyj.vektor.core.geometry.Point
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
    val pivot = midpoint(prevA, prevB)
    val zoomed = state.zoomAround(pivot, pinchFactor(prevA, prevB, a, b))
    val newMidpoint = remapPoint(midpoint(a, b), state.viewBox, zoomed.viewBox)
    val delta = Point(newMidpoint.x - pivot.x, newMidpoint.y - pivot.y)
    return zoomed.moveView(panView(zoomed.viewBox, delta))
}

/** Ratio of the distance between [a] and [b] to the distance between [prevA] and [prevB]. */
internal fun pinchFactor(
    prevA: Point,
    prevB: Point,
    a: Point,
    b: Point,
): Float {
    val before = distance(prevA, prevB)
    if (before < DEGENERATE_PINCH_DISTANCE) {
        return 1f
    }
    return distance(a, b) / before
}

/** The point halfway between [a] and [b]. */
internal fun midpoint(
    a: Point,
    b: Point,
): Point = Point((a.x + b.x) / 2f, (a.y + b.y) / 2f)

/** Straight-line distance between [a] and [b]. */
internal fun distance(
    a: Point,
    b: Point,
): Float {
    val dx = a.x - b.x
    val dy = a.y - b.y
    return sqrt(dx * dx + dy * dy)
}
