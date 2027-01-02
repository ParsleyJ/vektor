package com.parsleyj.vektor.document.path

import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.path.internal.domain.FlattenedPath
import com.parsleyj.vektor.document.path.internal.domain.flatten
import kotlinx.collections.immutable.ImmutableList

/**
 * The geometry of a path expressed as an ordered list of drawing
 * commands.
 *
 * Storage is `commands` (one [PathCommand] per step) — no compact
 * float-array packing. The list is immutable; rebuilding produces a
 * new value, so identity-keyed caches in the renderer can compare by
 * structural equality cheaply.
 *
 * @property commands the ordered drawing commands.
 */
public data class PathData(
    val commands: ImmutableList<PathCommand>,
) {
    /** Kept, because a text on this path, or a motion along it, asks for one place after another. */
    @InternalVektorApi
    public val flattened: FlattenedPath by lazy(mode = LazyThreadSafetyMode.PUBLICATION) { flatten(data = this) }
}

/**
 * A single step in a [PathData].
 *
 * The full surface lives here so the renderer's translator can
 * dispatch via an exhaustive `when` from day one. Today's projection
 * only emits [MoveTo], [CubicTo], and [Close] (for the cubic-Bézier
 * circle approximation); the other variants are placeholders for
 * later shape and path-command slices, but the sealed shape is
 * locked.
 *
 * All coordinates are absolute and in the path's local space.
 */
public sealed interface PathCommand {
    /** Move the cursor to ([x], [y]) without drawing. */
    public data class MoveTo(
        val x: Float,
        val y: Float,
    ) : PathCommand

    /** Draw a straight line from the cursor to ([x], [y]). */
    public data class LineTo(
        val x: Float,
        val y: Float,
    ) : PathCommand

    /**
     * Draw a cubic Bézier from the cursor to ([x], [y]) with control
     * points ([x1], [y1]) and ([x2], [y2]).
     */
    public data class CubicTo(
        val x1: Float,
        val y1: Float,
        val x2: Float,
        val y2: Float,
        val x: Float,
        val y: Float,
    ) : PathCommand

    /**
     * Draw a quadratic Bézier from the cursor to ([x], [y]) with
     * control point ([x1], [y1]).
     */
    public data class QuadTo(
        val x1: Float,
        val y1: Float,
        val x: Float,
        val y: Float,
    ) : PathCommand

    /**
     * Draw an SVG-flavored elliptical arc to ([x], [y]) with X/Y radii
     * ([rx], [ry]), the ellipse's X-axis rotation [xAxisRotation] in
     * radians, the [largeArc] sweep choice, and the [sweep] direction.
     *
     * Survives as a first-class primitive so the cubic approximation
     * is a render-time concern, not a model-time one.
     */
    public data class ArcTo(
        val rx: Float,
        val ry: Float,
        val xAxisRotation: Float,
        val largeArc: Boolean,
        val sweep: Boolean,
        val x: Float,
        val y: Float,
    ) : PathCommand

    /** Close the current sub-path back to its starting point. */
    public data object Close : PathCommand
}
