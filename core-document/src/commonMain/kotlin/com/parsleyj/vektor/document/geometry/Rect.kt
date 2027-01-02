package com.parsleyj.vektor.document.geometry

/**
 * An axis-aligned rectangle in user-space coordinates, stored as
 * origin + extent (XYWH) to match SVG's authoring model directly.
 *
 * Containment uses the half-open convention `[x, x+width) × [y, y+height)`,
 * which makes adjacent rectangles tile cleanly with no double-counted
 * pixels along shared edges.
 *
 * @property x left edge (origin x).
 * @property y top edge (origin y).
 * @property width extent along x.
 * @property height extent along y.
 */
public data class Rect(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
) {
    /** The X coordinate just past the rectangle's right edge (`x + width`). */
    val right: Float get() = x + width

    /** The Y coordinate just past the rectangle's bottom edge (`y + height`). */
    val bottom: Float get() = y + height

    /**
     * `true` when [width] or [height] is non-positive.
     *
     * Empty rectangles are absorbed by [union] and never intersect anything.
     */
    val isEmpty: Boolean get() = width <= 0f || height <= 0f

    /**
     * The smallest rectangle that contains both `this` and [other].
     *
     * Empty operands are skipped — `empty.union(r) == r` and
     * `r.union(empty) == r`. The union of two empties is empty.
     */
    public fun union(other: Rect): Rect =
        when {
            isEmpty -> {
                other
            }

            other.isEmpty -> {
                this
            }

            else -> {
                val l = minOf(a = x, b = other.x)
                val t = minOf(a = y, b = other.y)
                val r = maxOf(a = right, b = other.right)
                val b = maxOf(a = bottom, b = other.bottom)
                Rect(x = l, y = t, width = r - l, height = b - t)
            }
        }

    /**
     * The overlap of `this` and [other], or `null` if they are
     * disjoint or touch only at an edge (zero-area overlap).
     */
    public fun intersect(other: Rect): Rect? {
        val l = maxOf(a = x, b = other.x)
        val t = maxOf(a = y, b = other.y)
        val r = minOf(a = right, b = other.right)
        val b = minOf(a = bottom, b = other.bottom)
        if (r <= l || b <= t) {
            return null
        }
        return Rect(x = l, y = t, width = r - l, height = b - t)
    }

    /**
     * `true` when [p] lies inside this rectangle under the half-open
     * convention: the top-left edges are inclusive, the bottom-right
     * edges exclusive.
     */
    public fun contains(p: Point): Boolean = p.x >= x && p.x < right && p.y >= y && p.y < bottom
}
