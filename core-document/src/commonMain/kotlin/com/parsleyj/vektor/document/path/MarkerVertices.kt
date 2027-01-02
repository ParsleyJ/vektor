package com.parsleyj.vektor.document.path

import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.model.MarkerOrient
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toPersistentList
import kotlin.math.atan2
import kotlin.math.hypot

private const val DEGREES_PER_HALF_TURN: Float = 180f

// ─────────────────────────────────────────────────────────────────────────────
// Per-command marker vertices
//
// Markers attach to the AUTHORED command vertices of a path/line/polyline/
// polygon — marker-start at the first vertex, marker-mid at each interior
// vertex, marker-end at the last vertex. Each vertex needs its incoming and
// outgoing tangent directions so `orient=auto` can compute the join bisector.
//
// This is DISTINCT from the arc-length sampler in PathLength.kt: that file
// walks a FLATTENED chord list to answer "where am I at fraction t of total
// length" (the <textPath> query). Markers instead pin to the per-command
// joints of the unflattened command stream and need both join tangents at
// each, not a single direction of travel.
// ─────────────────────────────────────────────────────────────────────────────

/**
 * One authored command vertex of a path, carrying the raw (un-normalized)
 * incoming and outgoing direction vectors needed to orient a marker placed
 * there — the per-vertex datum the `<marker>` placement stage consumes.
 *
 * [inDir] and [outDir] are deliberately kept raw (not unit vectors) so the
 * mid-vertex bisector can be formed by a plain vector sum of the two
 * normalized directions at orient time without losing the zero/non-zero
 * distinction recorded here. They are directions, not positions, so their
 * components are not user-space coordinates.
 *
 * **Gotcha:** [inDir] is the zero vector at a subpath start (no preceding
 * segment feeds the vertex) and [outDir] is the zero vector at a subpath end
 * (no following segment leaves it); BOTH are zero at a degenerate/coincident
 * vertex whose neighbouring segments have no length. Orientation logic must
 * treat a zero direction as "absent" rather than as a heading of 0°.
 *
 * @property point the authored vertex coordinate in path-local user space.
 * @property inDir the raw incoming segment direction, or the zero vector at a
 *   subpath start / degenerate vertex.
 * @property outDir the raw outgoing segment direction, or the zero vector at a
 *   subpath end / degenerate vertex.
 */
public data class MarkerVertex(
    val point: Point,
    val inDir: Point,
    val outDir: Point,
)

/**
 * Which `marker-*` property applies at a given [MarkerVertex] — the selector
 * that maps a vertex's position in the path to its marker symbol and to the
 * orientation rule used at that vertex.
 *
 * [START] is the first authored vertex (`marker-start`), [END] the last
 * (`marker-end`), and [MID] every interior vertex in between (`marker-mid`).
 * The distinction is load-bearing for [orientAngleDegrees]: only [START]/[END]
 * use a single one-sided tangent, [MID] uses the bisector, and only [START]
 * receives the extra 180° flip under [MarkerOrient.AutoStartReverse].
 */
public enum class MarkerPlacement {
    /** The first authored vertex of the path — receives `marker-start`. */
    START,

    /** Every interior vertex between the first and last — receives `marker-mid`. */
    MID,

    /** The last authored vertex of the path — receives `marker-end`. */
    END,
}

/**
 * The ordered list of authored command vertices of [this] path, each paired
 * with its raw incoming/outgoing tangents — the per-command join walk that the
 * `<marker>` placement stage iterates to position and orient marker symbols.
 *
 * Unlike the arc-length sampler in PathLength.kt, this walks the UNFLATTENED
 * command stream so the vertices coincide exactly with the authored joints
 * (one per drawing command's endpoint), not with flattened chord samples.
 * Order matches command order, so the head is the `marker-start` vertex, the
 * tail is the `marker-end` vertex, and everything between is `marker-mid`.
 *
 * **Gotcha:** the per-vertex [MarkerVertex.inDir] / [MarkerVertex.outDir]
 * follow the zero-vector convention documented on [MarkerVertex] at subpath
 * starts, subpath ends, and degenerate vertices; consumers must honour it.
 */
public fun PathData.markerVertices(): ImmutableList<MarkerVertex> {
    val acc = MarkerWalkAccumulator()
    for (command in commands) {
        when (command) {
            is PathCommand.MoveTo -> acc.onMoveTo(cmd = command)
            is PathCommand.LineTo -> acc.onLineTo(cmd = command)
            is PathCommand.CubicTo -> acc.onCubicTo(cmd = command)
            is PathCommand.QuadTo -> acc.onQuadTo(cmd = command)
            is PathCommand.ArcTo -> acc.onArcTo(cmd = command)
            PathCommand.Close -> acc.onClose()
        }
    }
    return acc.finish()
}

/**
 * The marker rotation, in degrees, to apply at [vertex] for a marker whose
 * [orient] resolves to [orient] and whose role at this vertex is [placement] —
 * the single angle the renderer feeds into the marker symbol's transform.
 *
 * The result follows the SVG §11.6.2 marker-orientation algorithm:
 * - [MarkerOrient.Angle] → its fixed `degrees`, ignoring [vertex] and
 *   [placement].
 * - [MarkerOrient.Auto] → `atan2` of a placement-specific direction:
 *   [MarkerPlacement.START] uses [MarkerVertex.outDir],
 *   [MarkerPlacement.END] uses [MarkerVertex.inDir], and
 *   [MarkerPlacement.MID] uses the bisector — the sum of the NORMALIZED
 *   [MarkerVertex.inDir] and [MarkerVertex.outDir].
 * - [MarkerOrient.AutoStartReverse] → identical to [MarkerOrient.Auto] at
 *   every vertex EXCEPT [MarkerPlacement.START], where an extra `+180°` is
 *   added so one arrowhead symbol caps both ends of a line.
 *
 * **Gotcha:** when the relevant direction(s) are zero (the absent-tangent
 * convention from [MarkerVertex]) the angle collapses to the SVG lacuna of
 * `0°` rather than producing a `NaN` from `atan2(0, 0)`. Callers must not
 * assume a non-zero direction at a degenerate or subpath-boundary vertex.
 */
public fun orientAngleDegrees(
    vertex: MarkerVertex,
    placement: MarkerPlacement,
    orient: MarkerOrient,
): Float =
    when (orient) {
        is MarkerOrient.Angle -> {
            orient.degrees
        }

        is MarkerOrient.Auto -> {
            autoAngle(vertex = vertex, placement = placement)
        }

        is MarkerOrient.AutoStartReverse -> {
            val base = autoAngle(vertex = vertex, placement = placement)
            when (placement) {
                MarkerPlacement.START -> base + DEGREES_PER_HALF_TURN

                MarkerPlacement.MID,
                MarkerPlacement.END,
                -> base
            }
        }
    }

// ─────────────────────────────────────────────────────────────────────────────
// Private implementation — walk accumulator + orient helper
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Mutable walk state for [PathData.markerVertices]. Tracks the current pen
 * position, the current subpath start, and the accumulated vertex list with
 * a deferred "pending vertex" so each command can back-patch the previous
 * vertex's [MarkerVertex.outDir] before finalizing it.
 *
 * The pending vertex is stored as mutable components (point + inDir + outDir)
 * rather than a list of mutable data objects, avoiding heap churn on the hot
 * path.
 */
private class MarkerWalkAccumulator {
    private val vertices = mutableListOf<MarkerVertex>()

    // Current pen position.
    private var cx = 0f
    private var cy = 0f

    // Subpath start position.
    private var sx = 0f
    private var sy = 0f

    // Index of the first vertex of the current subpath (for Close to patch).
    private var subpathStartIndex = -1

    // Pending (not-yet-finalized) vertex components.
    private var hasPending = false
    private var pendingX = 0f
    private var pendingY = 0f
    private var pendingInX = 0f
    private var pendingInY = 0f
    private var pendingOutX = 0f
    private var pendingOutY = 0f

    public fun onMoveTo(cmd: PathCommand.MoveTo) {
        flushPending()
        sx = cmd.x
        sy = cmd.y
        cx = cmd.x
        cy = cmd.y
        subpathStartIndex = vertices.size
        // Open the MoveTo vertex with zero inDir (subpath start).
        openPending(x = cmd.x, y = cmd.y, inX = 0f, inY = 0f)
    }

    public fun onLineTo(cmd: PathCommand.LineTo) {
        val dx = cmd.x - cx
        val dy = cmd.y - cy
        // Back-patch the leaving direction on the previous vertex.
        setPendingOut(outX = dx, outY = dy)
        flushPending()
        // The arriving inDir is the same chord direction (or zero if degenerate).
        openPending(x = cmd.x, y = cmd.y, inX = dx, inY = dy)
        cx = cmd.x
        cy = cmd.y
    }

    public fun onCubicTo(cmd: PathCommand.CubicTo) {
        // Leaving tangent = first control − current.
        val outX = cmd.x1 - cx
        val outY = cmd.y1 - cy
        setPendingOut(outX = outX, outY = outY)
        flushPending()
        // Arriving tangent = endpoint − second control; fall back to chord if degenerate.
        val inX = cmd.x - cmd.x2
        val inY = cmd.y - cmd.y2
        val (safeInX, safeInY) = fallbackToChord(preferredX = inX, preferredY = inY, endX = cmd.x, endY = cmd.y)
        openPending(x = cmd.x, y = cmd.y, inX = safeInX, inY = safeInY)
        cx = cmd.x
        cy = cmd.y
    }

    public fun onQuadTo(cmd: PathCommand.QuadTo) {
        // Leaving tangent = control − current.
        val outX = cmd.x1 - cx
        val outY = cmd.y1 - cy
        setPendingOut(outX = outX, outY = outY)
        flushPending()
        // Arriving tangent = endpoint − control; fall back to chord if degenerate.
        val inX = cmd.x - cmd.x1
        val inY = cmd.y - cmd.y1
        val (safeInX, safeInY) = fallbackToChord(preferredX = inX, preferredY = inY, endX = cmd.x, endY = cmd.y)
        openPending(x = cmd.x, y = cmd.y, inX = safeInX, inY = safeInY)
        cx = cmd.x
        cy = cmd.y
    }

    public fun onArcTo(cmd: PathCommand.ArcTo) {
        val center = arcCenterParameterization(x0 = cx, y0 = cy, arc = cmd)
        val outX: Float
        val outY: Float
        val inX: Float
        val inY: Float
        if (center == null) {
            // Degenerate arc: both tangents are the chord direction.
            outX = cmd.x - cx
            outY = cmd.y - cy
            inX = outX
            inY = outY
        } else {
            // Start tangent: perpendicular to the radius at theta1, scaled by sign of deltaTheta.
            // d/dtheta of (cx + cosPhi*rx*cos(theta) - sinPhi*ry*sin(theta)) = -cosPhi*rx*sin(theta) + ...
            // Full formula: tangent direction proportional to deltaTheta sign * (-rx*sinTheta, ry*cosTheta) rotated by phi.
            val sinTheta1 = kotlin.math.sin(x = center.theta1)
            val cosTheta1 = kotlin.math.cos(x = center.theta1)
            val dtSign =
                if (center.deltaTheta >= 0f) {
                    1f
                } else {
                    -1f
                }
            outX = dtSign * (-center.cosPhi * center.rx * sinTheta1 - center.sinPhi * center.ry * cosTheta1)
            outY = dtSign * (-center.sinPhi * center.rx * sinTheta1 + center.cosPhi * center.ry * cosTheta1)
            val theta2 = center.theta1 + center.deltaTheta
            val sinTheta2 = kotlin.math.sin(x = theta2)
            val cosTheta2 = kotlin.math.cos(x = theta2)
            inX = dtSign * (-center.cosPhi * center.rx * sinTheta2 - center.sinPhi * center.ry * cosTheta2)
            inY = dtSign * (-center.sinPhi * center.rx * sinTheta2 + center.cosPhi * center.ry * cosTheta2)
        }
        setPendingOut(outX = outX, outY = outY)
        flushPending()
        openPending(x = cmd.x, y = cmd.y, inX = inX, inY = inY)
        cx = cmd.x
        cy = cmd.y
    }

    public fun onClose() {
        // Closing chord direction: subpath start − current.
        val dx = sx - cx
        val dy = sy - cy
        // Patch the last-before-close vertex's outDir toward subpath start.
        setPendingOut(outX = dx, outY = dy)
        flushPending()
        // Patch the subpath start vertex's inDir from the closing chord.
        if (subpathStartIndex >= 0 && subpathStartIndex < vertices.size) {
            val old = vertices[subpathStartIndex]
            if (dx != 0f || dy != 0f) {
                vertices[subpathStartIndex] = old.copy(inDir = Point(x = dx, y = dy))
            }
        }
        // Current position returns to subpath start (no new pending vertex for Close).
        cx = sx
        cy = sy
    }

    public fun finish(): ImmutableList<MarkerVertex> {
        flushPending()
        return vertices.toPersistentList()
    }

    /** Flush the pending vertex (with its current outDir) into [vertices]. */
    private fun flushPending() {
        if (!hasPending) {
            return
        }
        vertices.add(
            element =
                MarkerVertex(
                    point = Point(x = pendingX, y = pendingY),
                    inDir = Point(x = pendingInX, y = pendingInY),
                    outDir = Point(x = pendingOutX, y = pendingOutY),
                ),
        )
        hasPending = false
    }

    /** Open a new pending vertex at ([x], [y]) with the given [inX]/[inY] direction. */
    private fun openPending(
        x: Float,
        y: Float,
        inX: Float,
        inY: Float,
    ) {
        pendingX = x
        pendingY = y
        pendingInX = inX
        pendingInY = inY
        pendingOutX = 0f
        pendingOutY = 0f
        hasPending = true
    }

    /**
     * Set the pending vertex's outDir to ([outX], [outY]) unless the chord is
     * degenerate (zero-length), in which case leave outDir as the zero vector.
     */
    private fun setPendingOut(
        outX: Float,
        outY: Float,
    ) {
        if (outX == 0f && outY == 0f) {
            return
        }
        pendingOutX = outX
        pendingOutY = outY
    }

    /**
     * Return ([preferredX], [preferredY]) when the vector is non-zero, or the
     * chord direction ([endX] − [cx], [endY] − [cy]) when the preferred tangent
     * degenerates to zero. Used by [onCubicTo] and [onQuadTo] to select the
     * arriving tangent direction at the new vertex.
     */
    private fun fallbackToChord(
        preferredX: Float,
        preferredY: Float,
        endX: Float,
        endY: Float,
    ): Pair<Float, Float> =
        if (preferredX == 0f && preferredY == 0f) {
            (endX - cx) to (endY - cy)
        } else {
            preferredX to preferredY
        }
}

/**
 * Compute the `orient=auto` angle in degrees for [vertex] at [placement].
 * Uses [MarkerVertex.outDir] at START, [MarkerVertex.inDir] at END, and the
 * bisector of the two normalized directions at MID. Guards the zero-vector
 * degenerate case by returning `0f` rather than `atan2(0, 0)`.
 */
private fun autoAngle(
    vertex: MarkerVertex,
    placement: MarkerPlacement,
): Float {
    val dx: Float
    val dy: Float
    when (placement) {
        MarkerPlacement.START -> {
            dx = vertex.outDir.x
            dy = vertex.outDir.y
        }

        MarkerPlacement.END -> {
            dx = vertex.inDir.x
            dy = vertex.inDir.y
        }

        MarkerPlacement.MID -> {
            val inMag = hypot(x = vertex.inDir.x, y = vertex.inDir.y)
            val outMag = hypot(x = vertex.outDir.x, y = vertex.outDir.y)
            val inNx =
                if (inMag == 0f) {
                    0f
                } else {
                    vertex.inDir.x / inMag
                }
            val inNy =
                if (inMag == 0f) {
                    0f
                } else {
                    vertex.inDir.y / inMag
                }
            val outNx =
                if (outMag == 0f) {
                    0f
                } else {
                    vertex.outDir.x / outMag
                }
            val outNy =
                if (outMag == 0f) {
                    0f
                } else {
                    vertex.outDir.y / outMag
                }
            dx = inNx + outNx
            dy = inNy + outNy
        }
    }
    if (dx == 0f && dy == 0f) {
        return 0f
    }
    return atan2(y = dy, x = dx) * (DEGREES_PER_HALF_TURN / kotlin.math.PI.toFloat())
}
