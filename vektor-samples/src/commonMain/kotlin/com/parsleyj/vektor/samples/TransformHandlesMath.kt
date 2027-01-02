package com.parsleyj.vektor.samples

import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import kotlin.math.abs
import kotlin.math.atan2

/**
 * Distance from the top edge of a selection box up to its rotate handle, in the shape's own units. The
 * on-screen distance therefore scales with the shape's matrix and the zoom; on a very small shape the
 * rotate handle can fall inside the North handle's slop, and the nearer of the two wins.
 */
internal const val ROTATE_HANDLE_OFFSET: Float = 20f

/** Smallest magnitude a resize factor may take, so a resized matrix never becomes singular. */
internal const val MIN_SCALE_FACTOR: Float = 0.05f

/** A handle span below this leaves its axis unscaled: the handle sits on its anchor line. */
private const val DEGENERATE_SPAN: Float = 1e-6f

/**
 * The grab points of a selection box. [xSign] and [ySign] name the side of the box a handle sits on:
 * -1 low edge, 0 middle, 1 high edge. [Rotate] is the round handle above the top edge.
 */
internal enum class HandleKind(
    internal val xSign: Int,
    internal val ySign: Int,
) {
    NorthWest(xSign = -1, ySign = -1),
    North(xSign = 0, ySign = -1),
    NorthEast(xSign = 1, ySign = -1),
    East(xSign = 1, ySign = 0),
    SouthEast(xSign = 1, ySign = 1),
    South(xSign = 0, ySign = 1),
    SouthWest(xSign = -1, ySign = 1),
    West(xSign = -1, ySign = 0),
    Rotate(xSign = 0, ySign = 0),
}

/** The per-axis factors of a resize: [sx] scales x and [sy] scales y, both about the anchor. */
internal data class ScaleFactors(
    val sx: Float,
    val sy: Float,
)

/**
 * The point of [bounds] on the side named by the signs: a corner, an edge midpoint or the centre
 * (both signs 0). Used for handle anchors in the shape's own coordinates.
 */
internal fun edgePoint(
    bounds: Rect,
    xSign: Int,
    ySign: Int,
): Point {
    val x: Float =
        when {
            xSign < 0 -> bounds.x
            xSign > 0 -> bounds.right
            else -> bounds.x + bounds.width / 2f
        }
    val y: Float =
        when {
            ySign < 0 -> bounds.y
            ySign > 0 -> bounds.bottom
            else -> bounds.y + bounds.height / 2f
        }
    return Point(x = x, y = y)
}

/** Position of [kind]'s handle in the shape's own coordinates, before the shape's transform. */
internal fun handleLocalPoint(
    bounds: Rect,
    kind: HandleKind,
): Point {
    if (kind == HandleKind.Rotate) {
        val top = edgePoint(bounds = bounds, xSign = 0, ySign = -1)
        return Point(x = top.x, y = top.y - ROTATE_HANDLE_OFFSET)
    }
    return edgePoint(bounds = bounds, xSign = kind.xSign, ySign = kind.ySign)
}

/**
 * The factors that put a resize handle under [target]. The shape is resized about [anchor] (the
 * opposite side), so [handle] (the grabbed point, in the same coordinates) lands on [target] after
 * the scale. An axis the handle does not move on stays at 1. With [keepAspect] on a corner the
 * axis that moved further sets both factors.
 */
internal fun scaleFactors(
    anchor: Point,
    handle: Point,
    target: Point,
    kind: HandleKind,
    keepAspect: Boolean,
): ScaleFactors {
    val rawX = axisFactor(sign = kind.xSign, anchor = anchor.x, handle = handle.x, target = target.x)
    val rawY = axisFactor(sign = kind.ySign, anchor = anchor.y, handle = handle.y, target = target.y)
    if (keepAspect && kind.xSign != 0 && kind.ySign != 0) {
        val uniform: Float =
            if (abs(x = rawX) >= abs(x = rawY)) {
                rawX
            } else {
                rawY
            }
        return ScaleFactors(sx = uniform, sy = uniform)
    }
    return ScaleFactors(sx = rawX, sy = rawY)
}

/** One axis of [scaleFactors]: the ratio of the target's distance to the handle's, clamped. */
private fun axisFactor(
    sign: Int,
    anchor: Float,
    handle: Float,
    target: Float,
): Float {
    if (sign == 0) {
        return 1f
    }
    val span = handle - anchor
    if (abs(x = span) < DEGENERATE_SPAN) {
        return 1f
    }
    return clampFactor(factor = (target - anchor) / span)
}

/** Keeps [factor] at least [MIN_SCALE_FACTOR] in magnitude, preserving its sign (a flip stays a flip). */
internal fun clampFactor(factor: Float): Float =
    when {
        abs(x = factor) >= MIN_SCALE_FACTOR -> factor
        factor < 0f -> -MIN_SCALE_FACTOR
        else -> MIN_SCALE_FACTOR
    }

/**
 * The shape's matrix after a resize handle is dragged to [pointer] (document space). [start] is the
 * matrix when the drag began, so repeated moves never accumulate. The new matrix is
 * `start * S`, where `S` scales about the anchor in the shape's own coordinates.
 */
internal fun resizedMatrix(
    start: Affine,
    bounds: Rect,
    kind: HandleKind,
    pointer: Point,
    keepAspect: Boolean,
): Affine {
    val local = start.inverse().apply(p = pointer)
    val anchor = edgePoint(bounds = bounds, xSign = -kind.xSign, ySign = -kind.ySign)
    val handle = handleLocalPoint(bounds = bounds, kind = kind)
    val factors = scaleFactors(anchor = anchor, handle = handle, target = local, kind = kind, keepAspect = keepAspect)
    val scaleAboutAnchor =
        Affine.translate(tx = anchor.x, ty = anchor.y) *
            Affine.scale(sx = factors.sx, sy = factors.sy) *
            Affine.translate(tx = -anchor.x, ty = -anchor.y)
    return start * scaleAboutAnchor
}

/**
 * The matrix after the rotate handle is dragged from [startPointer] to [pointer], turning about
 * [centre] (document space) by the angle the pointer swept. Applied on top of [start].
 */
internal fun rotatedMatrix(
    start: Affine,
    centre: Point,
    startPointer: Point,
    pointer: Point,
): Affine {
    val swept = angleOf(centre = centre, point = pointer) - angleOf(centre = centre, point = startPointer)
    return Affine.rotate(radians = swept, cx = centre.x, cy = centre.y) * start
}

/** The matrix after the body is dragged by the pointer's offset since the press, on top of [start]. */
internal fun translatedMatrix(
    start: Affine,
    startPointer: Point,
    pointer: Point,
): Affine = Affine.translate(tx = pointer.x - startPointer.x, ty = pointer.y - startPointer.y) * start

/** Angle, in radians, of [point] seen from [centre]. */
internal fun angleOf(
    centre: Point,
    point: Point,
): Float = atan2(y = point.y - centre.y, x = point.x - centre.x)
