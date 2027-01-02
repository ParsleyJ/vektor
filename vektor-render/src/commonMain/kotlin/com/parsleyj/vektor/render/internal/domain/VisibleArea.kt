package com.parsleyj.vektor.render.internal.domain

import com.parsleyj.vektor.document.geometry.Rect
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** The blur of the platform reads this many sigmas around a pixel. */
private const val PLATFORM_BLUR_REACH: Float = 3f

/** The part of this rectangle that lies in [other]; empty where they don't meet. */
internal fun Rect.partIn(other: Rect): Rect {
    val left = max(a = x, b = other.x)
    val top = max(a = y, b = other.y)
    val right = min(a = farEdge(start = x, length = width), b = farEdge(start = other.x, length = other.width))
    val bottom = min(a = farEdge(start = y, length = height), b = farEdge(start = other.y, length = other.height))
    return Rect(x = left, y = top, width = max(a = 0f, b = right - left), height = max(a = 0f, b = bottom - top))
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
    val reachX = layerBlurReach(sigma = sigmaX)
    val reachY = layerBlurReach(sigma = sigmaY)
    return Rect(
        x = x - reachX - max(a = shadowDx, b = 0f),
        y = y - reachY - max(a = shadowDy, b = 0f),
        width = width + 2f * reachX + abs(x = shadowDx),
        height = height + 2f * reachY + abs(x = shadowDy),
    )
}

/** Pixels around a pixel that its blur reads, on the CPU ([blurReach]) or on the GPU. */
private fun layerBlurReach(sigma: Float): Float =
    max(
        a = blurReach(sigma = sigma).toFloat(),
        b =
            ceil(x = PLATFORM_BLUR_REACH * min(a = sigma, b = MAX_BLUR_SIGMA)) + 1f,
    )
