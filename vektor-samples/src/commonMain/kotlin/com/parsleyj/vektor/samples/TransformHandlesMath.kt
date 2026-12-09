package com.parsleyj.vektor.samples

import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import kotlin.math.abs
import kotlin.math.atan2

/** Distance from the top edge of a selection box up to its rotate handle, in the shape's own units. */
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
    NorthWest(-1, -1),
    North(0, -1),
    NorthEast(1, -1),
    East(1, 0),
    SouthEast(1, 1),
    South(0, 1),
    SouthWest(-1, 1),
    West(-1, 0),
    Rotate(0, 0),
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
    return Point(x, y)
}

/** Position of [kind]'s handle in the shape's own coordinates, before the shape's transform. */
internal fun handleLocalPoint(
    bounds: Rect,
    kind: HandleKind,
): Point {
    if (kind == HandleKind.Rotate) {
        val top = edgePoint(bounds, 0, -1)
        return Point(top.x, top.y - ROTATE_HANDLE_OFFSET)
    }
    return edgePoint(bounds, kind.xSign, kind.ySign)
}

/** Document-space position of [kind]'s handle when the shape carries [matrix]. */
internal fun handleTransform(
    matrix: Affine,
    bounds: Rect,
    kind: HandleKind,
): Affine {
    val position = matrix.apply(handleLocalPoint(bounds, kind))
    return Affine.translate(position.x, position.y)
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
    val rawX = axisFactor(kind.xSign, anchor.x, handle.x, target.x)
    val rawY = axisFactor(kind.ySign, anchor.y, handle.y, target.y)
    if (keepAspect && kind.xSign != 0 && kind.ySign != 0) {
        val uniform: Float =
            if (abs(rawX) >= abs(rawY)) {
                rawX
            } else {
                rawY
            }
        return ScaleFactors(uniform, uniform)
    }
    return ScaleFactors(rawX, rawY)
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
    if (abs(span) < DEGENERATE_SPAN) {
        return 1f
    }
    return clampFactor((target - anchor) / span)
}

/** Keeps [factor] at least [MIN_SCALE_FACTOR] in magnitude, preserving its sign (a flip stays a flip). */
internal fun clampFactor(factor: Float): Float =
    when {
        abs(factor) >= MIN_SCALE_FACTOR -> factor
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
    val local = start.inverse().apply(pointer)
    val anchor = edgePoint(bounds, -kind.xSign, -kind.ySign)
    val handle = handleLocalPoint(bounds, kind)
    val factors = scaleFactors(anchor, handle, local, kind, keepAspect)
    val scaleAboutAnchor =
        Affine.translate(anchor.x, anchor.y) *
            Affine.scale(factors.sx, factors.sy) *
            Affine.translate(-anchor.x, -anchor.y)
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
    val swept = angleOf(centre, pointer) - angleOf(centre, startPointer)
    return Affine.rotate(swept, centre.x, centre.y) * start
}

/** The matrix after the body is dragged by the pointer's offset since the press, on top of [start]. */
internal fun translatedMatrix(
    start: Affine,
    startPointer: Point,
    pointer: Point,
): Affine = Affine.translate(pointer.x - startPointer.x, pointer.y - startPointer.y) * start

/** Angle, in radians, of [point] seen from [centre]. */
internal fun angleOf(
    centre: Point,
    point: Point,
): Float = atan2(point.y - centre.y, point.x - centre.x)
