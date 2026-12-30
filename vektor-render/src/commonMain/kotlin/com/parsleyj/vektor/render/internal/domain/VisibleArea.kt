package com.parsleyj.vektor.render.internal.domain

import com.parsleyj.vektor.core.geometry.Rect
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** The blur of the platform reads this many sigmas around a pixel. */
private const val PLATFORM_BLUR_REACH: Float = 3f

/** The part of this rectangle that lies in [other]; empty where they don't meet. */
internal fun Rect.partIn(other: Rect): Rect {
    val left = max(x, other.x)
    val top = max(y, other.y)
    val right = min(farEdge(x, width), farEdge(other.x, other.width))
    val bottom = min(farEdge(y, height), farEdge(other.y, other.height))
    return Rect(left, top, max(0f, right - left), max(0f, bottom - top))
}

/** The end of an edge. One that starts at minus infinity and is infinitely long has none, and `+` gives NaN for it. */
private fun farEdge(
    start: Float,
    length: Float,
): Float {
    val end = start + length
    return if (end.isNaN()) {
        Float.POSITIVE_INFINITY
    } else {
        end
    }
}

/**
 * This visible area with everything that a blur of [sigmaX] × [sigmaY] and a shadow moved by
 * ([shadowDx], [shadowDy]) read to draw it. All in pixels of the canvas.
 */
internal fun Rect.grownByEffect(
    sigmaX: Float,
    sigmaY: Float,
    shadowDx: Float = 0f,
    shadowDy: Float = 0f,
): Rect {
    val reachX = layerBlurReach(sigmaX)
    val reachY = layerBlurReach(sigmaY)
    return Rect(
        x = x - reachX - max(shadowDx, 0f),
        y = y - reachY - max(shadowDy, 0f),
        width = width + 2f * reachX + abs(shadowDx),
        height = height + 2f * reachY + abs(shadowDy),
    )
}

/** Pixels around a pixel that its blur reads, on the CPU ([blurReach]) or on the GPU. */
private fun layerBlurReach(sigma: Float): Float =
    max(blurReach(sigma).toFloat(), ceil(PLATFORM_BLUR_REACH * min(sigma, MAX_BLUR_SIGMA)) + 1f)
