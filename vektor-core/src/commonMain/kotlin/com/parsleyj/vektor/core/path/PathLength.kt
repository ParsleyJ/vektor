package com.parsleyj.vektor.core.path

import com.parsleyj.vektor.core.geometry.Point
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

// ─────────────────────────────────────────────────────────────────────────────
// Public extension functions
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Total arc length of [this] path in path-local user units, intended for
 * dash-reveal, motion-along-path, and text-on-path computations.
 *
 * Straight lines and [PathCommand.Close] are measured exactly.
 * Quadratic/cubic Béziers and elliptical arcs are approximated by
 * adaptive polyline flattening; the result is close but not exact for
 * curves.  Degenerate arcs (zero radius or coincident endpoints) are
 * treated as straight lines.
 *
 * [PathCommand.MoveTo] is a pen-up jump and contributes no length.
 * Empty paths and paths with no drawn segments return `0f`.
 */
public fun PathData.length(): Float = flatten(this).total()

/**
 * The [Point] at normalized arc-length fraction [t] ∈ [0, 1] along
 * [this] path, enabling motion-along-path and text-on-path placement.
 * `t = 0` is the path start; `t = 1` is the path end.
 *
 * [t] is clamped to `[0, 1]` before use: negative values behave as `0`,
 * values above `1` behave as `1`.
 *
 * Points on curves and arcs carry the same approximation as [length].
 * Degenerate arcs (zero radius) fall back to a straight chord.
 *
 * For zero-length paths (empty, single [PathCommand.MoveTo], etc.) the
 * returned sentinel is the first [PathCommand.MoveTo] coordinate if one
 * exists, otherwise `Point(0f, 0f)`.
 */
public fun PathData.pointAtLength(t: Float): Point {
    val flat = flatten(this)
    val total = flat.total()
    val sentinel = flat.startPointOrOrigin()
    if (total <= 0f) {
        return sentinel
    }
    val target = t.coerceIn(0f, 1f) * total
    return flat.pointAt(target, sentinel)
}

/**
 * A position paired with the unit-tangent (direction of travel) sampled at
 * one arc-length along a path, enabling glyphs to be both placed and rotated
 * to follow the path in a single computation (the per-glyph query that
 * `<textPath>` layout makes).
 *
 * [point] is the path-local user-space coordinate at the sampled arc-length.
 * [tangent] is a unit direction vector (length ≈ 1) pointing along the path
 * in the direction of increasing arc-length; it is a direction, not a
 * position, so its components are not user-space coordinates.
 */
public data class PathFrame(
    val point: Point,
    val tangent: Point,
)

/**
 * The unit tangent (direction of travel) at normalized arc-length fraction
 * [t] ∈ [0, 1] along [this] path, used to rotate text-on-path glyphs so they
 * follow the path's heading.
 *
 * [t] is clamped to `[0, 1]` before use: negative values behave as `0`,
 * values above `1` behave as `1`.
 *
 * At an interior vertex or joint between chords the incoming chord direction
 * is returned. Past the path end the direction of the last non-zero chord is
 * returned. For zero-length paths (empty, single [PathCommand.MoveTo], etc.)
 * the SVG default text direction `Point(1f, 0f)` is returned.
 *
 * Directions on curves and arcs carry the same flattening approximation as
 * [length] and [pointAtLength].
 */
public fun PathData.tangentAtLength(t: Float): Point {
    val flat = flatten(this)
    val total = flat.total()
    val sentinel = flat.startPointOrOrigin()
    if (total <= 0f) {
        return Point(1f, 0f)
    }
    val target = t.coerceIn(0f, 1f) * total
    return flat.frameAt(target, sentinel).tangent
}

/**
 * The [PathFrame] (position + unit tangent) at normalized arc-length fraction
 * [t] ∈ [0, 1] along [this] path, computed in a single flatten pass — the
 * per-glyph query `<textPath>` layout makes to both place and orient a glyph.
 *
 * [t] is clamped to `[0, 1]` before use. The returned [PathFrame.point]
 * carries the same semantics as [pointAtLength] and the returned
 * [PathFrame.tangent] the same boundary semantics as [tangentAtLength]
 * (interior joint → incoming chord direction, past end → last non-zero chord
 * direction, zero-length path → `Point(1f, 0f)`).
 */
public fun PathData.frameAtLength(t: Float): PathFrame {
    val flat = flatten(this)
    val total = flat.total()
    val sentinel = flat.startPointOrOrigin()
    if (total <= 0f) {
        return PathFrame(sentinel, Point(1f, 0f))
    }
    val target = t.coerceIn(0f, 1f) * total
    return flat.frameAt(target, sentinel)
}

// ─────────────────────────────────────────────────────────────────────────────
// Flattening constants
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Maximum chord length (in local units) for Bézier flattening.
 * Adaptive N = ceil(controlPolyLen / CURVE_FLATNESS), clamped to
 * [CURVE_SEGMENTS_MIN, CURVE_SEGMENTS_MAX].
 */
private const val CURVE_FLATNESS = 0.25f
private const val CURVE_SEGMENTS_MIN = 8
private const val CURVE_SEGMENTS_MAX = 256

/**
 * Maximum radians per chord for arc flattening (≈ π/512 ≈ 0.35°).
 * Finer than the previous π/64 so that chord-direction tangent estimates at
 * arc endpoints are accurate to within ≈ 0.006 rad — well inside the
 * 1e-2 rad tolerance required by tangentAtLength / frameAtLength on arcs.
 * Adaptive N = ceil(|deltaTheta| / ARC_MAX_RADS_PER_CHORD), clamped to
 * [ARC_SEGMENTS_MIN, ARC_SEGMENTS_MAX].
 */
private const val ARC_MAX_RADS_PER_CHORD = (PI / 512.0).toFloat()
private const val ARC_SEGMENTS_MIN = 8
private const val ARC_SEGMENTS_MAX = 1024

/** Floats per flattened chord in the packed `chords` list: x0, y0, x1, y1. */
private const val FLOATS_PER_CHORD: Int = 4
private const val CHORD_END_Y_OFFSET: Int = 3

// ─────────────────────────────────────────────────────────────────────────────
// Chord accumulator
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Accumulates a flattened representation of a path as a list of straight
 * chords. Each chord is stored as four floats (x0, y0, x1, y1) in
 * [chords]. Also tracks the first [PathCommand.MoveTo] coordinate for the
 * degenerate [pointAtLength] sentinel.
 */
private class FlattenedPath {
    val chords = mutableListOf<Float>() // groups of 4: x0, y0, x1, y1
    private var firstMoveX = 0f
    private var firstMoveY = 0f
    private var hasMove = false

    fun recordFirstMove(
        x: Float,
        y: Float,
    ) {
        if (!hasMove) {
            firstMoveX = x
            firstMoveY = y
            hasMove = true
        }
    }

    fun addChord(
        x0: Float,
        y0: Float,
        x1: Float,
        y1: Float,
    ) {
        chords.add(x0)
        chords.add(y0)
        chords.add(x1)
        chords.add(y1)
    }

    fun total(): Float {
        var sum = 0f
        var i = 0
        while (i < chords.size) {
            val x0 = chords[i]
            val y0 = chords[i + 1]
            val x1 = chords[i + 2]
            val y1 = chords[i + CHORD_END_Y_OFFSET]
            sum += hypot(x1 - x0, y1 - y0)
            i += FLOATS_PER_CHORD
        }
        return sum
    }

    /**
     * Returns the point at absolute arc-length [target] along the chord
     * list. [fallback] is returned when the chord list is empty.
     */
    fun pointAt(
        target: Float,
        fallback: Point,
    ): Point {
        var running = 0f
        var i = 0
        val totalChords = chords.size / FLOATS_PER_CHORD
        while (i < totalChords) {
            val base = i * FLOATS_PER_CHORD
            val x0 = chords[base]
            val y0 = chords[base + 1]
            val x1 = chords[base + 2]
            val y1 = chords[base + CHORD_END_Y_OFFSET]
            val chordLen = hypot(x1 - x0, y1 - y0)
            // Skip zero-length chords to avoid division by zero.
            if (chordLen == 0f) {
                i++
                continue
            }
            val next = running + chordLen
            // Check if target falls within this chord (or is at its end,
            // handling the t=1 boundary by including equality).
            if (next >= target) {
                val frac = (target - running) / chordLen
                return Point(lerp(x0, x1, frac), lerp(y0, y1, frac))
            }
            running = next
            i++
        }
        // Target >= total: return the last vertex (t=1 boundary).
        return if (chords.size >= FLOATS_PER_CHORD) {
            Point(chords[chords.size - 2], chords[chords.size - 1])
        } else {
            fallback
        }
    }

    /**
     * Returns the [PathFrame] (point + unit tangent) at absolute arc-length
     * [target] along the chord list, in the single chord walk that both
     * [PathData.frameAtLength] and [PathData.tangentAtLength] delegate to.
     *
     * [fallback] supplies the frame's point when the chord list is empty; an
     * empty chord list yields the SVG default tangent `Point(1f, 0f)`. At an
     * interior joint the incoming chord direction is used; past the last
     * chord the direction of the last non-zero chord is used.
     */
    fun frameAt(
        target: Float,
        fallback: Point,
    ): PathFrame {
        val totalChords = chords.size / FLOATS_PER_CHORD
        if (totalChords == 0) {
            return PathFrame(fallback, Point(1f, 0f))
        }
        var running = 0f
        // Track the last non-zero chord direction for the past-end boundary.
        var lastDx = 0f
        var lastDy = 0f
        var i = 0
        while (i < totalChords) {
            val base = i * FLOATS_PER_CHORD
            val x0 = chords[base]
            val y0 = chords[base + 1]
            val x1 = chords[base + 2]
            val y1 = chords[base + CHORD_END_Y_OFFSET]
            val chordLen = hypot(x1 - x0, y1 - y0)
            if (chordLen == 0f) {
                i++
                continue
            }
            val next = running + chordLen
            if (next >= target) {
                val frac = (target - running) / chordLen
                val point = Point(lerp(x0, x1, frac), lerp(y0, y1, frac))
                // Tangent: incoming chord direction (normalised).
                val tangent = Point((x1 - x0) / chordLen, (y1 - y0) / chordLen)
                return PathFrame(point, tangent)
            }
            lastDx = (x1 - x0) / chordLen
            lastDy = (y1 - y0) / chordLen
            running = next
            i++
        }
        // Target >= total: return last vertex, last non-zero chord direction.
        val lastPoint = Point(chords[chords.size - 2], chords[chords.size - 1])
        // If lastDx/lastDy are still zero (all chords were zero-length),
        // fall back to SVG default text direction.
        val tangent =
            if (lastDx == 0f && lastDy == 0f) {
                Point(1f, 0f)
            } else {
                Point(lastDx, lastDy)
            }
        return PathFrame(lastPoint, tangent)
    }

    fun startPointOrOrigin(): Point =
        if (hasMove) {
            Point(firstMoveX, firstMoveY)
        } else {
            Point(0f, 0f)
        }
}

// ─────────────────────────────────────────────────────────────────────────────
// Path walk — single shared flatten pass
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Walk [data] and produce a [FlattenedPath] whose chords represent every
 * drawn segment. Mirrors the cursor-tracking convention in [pathBounds]:
 * cursor starts at (0, 0), [PathCommand.Close] resets to subpath start.
 *
 * With [closeSubpaths] set, every subpath also gets its implicit closing chord
 * (back to its start point), as the fill of a subpath requires; the default keeps
 * the open geometry used for lengths.
 */
private fun flatten(
    data: PathData,
    closeSubpaths: Boolean = false,
): FlattenedPath {
    val flat = FlattenedPath()
    var cx = 0f
    var cy = 0f
    var sx = 0f
    var sy = 0f
    var inSubpath = false

    for (cmd in data.commands) {
        when (cmd) {
            is PathCommand.MoveTo -> {
                if (closeSubpaths && inSubpath) {
                    flat.addChord(cx, cy, sx, sy)
                }
                flat.recordFirstMove(cmd.x, cmd.y)
                cx = cmd.x
                cy = cmd.y
                sx = cmd.x
                sy = cmd.y
                inSubpath = true
            }

            is PathCommand.LineTo -> {
                flat.addChord(cx, cy, cmd.x, cmd.y)
                cx = cmd.x
                cy = cmd.y
            }

            is PathCommand.CubicTo -> {
                flattenCubic(cx, cy, cmd.x1, cmd.y1, cmd.x2, cmd.y2, cmd.x, cmd.y, flat)
                cx = cmd.x
                cy = cmd.y
            }

            is PathCommand.QuadTo -> {
                flattenQuad(cx, cy, cmd.x1, cmd.y1, cmd.x, cmd.y, flat)
                cx = cmd.x
                cy = cmd.y
            }

            is PathCommand.ArcTo -> {
                flattenArc(cx, cy, cmd, flat)
                cx = cmd.x
                cy = cmd.y
            }

            PathCommand.Close -> {
                flat.addChord(cx, cy, sx, sy)
                cx = sx
                cy = sy
            }
        }
    }
    if (closeSubpaths && inSubpath) {
        flat.addChord(cx, cy, sx, sy)
    }
    return flat
}

/**
 * The flattened chords of this path as groups of four floats (x0, y0, x1, y1),
 * for geometric queries such as hit testing. [closeSubpaths] adds the implicit
 * closing chord of each subpath (see the private `flatten`).
 */
internal fun PathData.flattenedChords(closeSubpaths: Boolean): List<Float> = flatten(this, closeSubpaths).chords

// ─────────────────────────────────────────────────────────────────────────────
// Curve flattening helpers — all file-level private funs, no local functions
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Flatten a cubic Bézier from ([px0], [py0]) through control points
 * ([pc1x], [pc1y]) and ([pc2x], [pc2y]) to ([px1], [py1]) by adaptive uniform
 * sampling. N is derived from the control-polygon length divided by
 * [CURVE_FLATNESS], clamped to [[CURVE_SEGMENTS_MIN], [CURVE_SEGMENTS_MAX]].
 */
private fun flattenCubic(
    px0: Float,
    py0: Float,
    pc1x: Float,
    pc1y: Float,
    pc2x: Float,
    pc2y: Float,
    px1: Float,
    py1: Float,
    out: FlattenedPath,
) {
    val polyLen =
        hypot(pc1x - px0, pc1y - py0) +
            hypot(pc2x - pc1x, pc2y - pc1y) +
            hypot(px1 - pc2x, py1 - pc2y)
    val n = ceil(polyLen / CURVE_FLATNESS).toInt().coerceIn(CURVE_SEGMENTS_MIN, CURVE_SEGMENTS_MAX)
    var prevX = px0
    var prevY = py0
    for (step in 1..n) {
        val u = step.toFloat() / n.toFloat()
        val mu = 1f - u
        val mu2 = mu * mu
        val mu3 = mu2 * mu
        val u2 = u * u
        val u3 = u2 * u
        val nx = mu3 * px0 + CUBIC_CONTROL_COEFFICIENT * mu2 * u * pc1x + CUBIC_CONTROL_COEFFICIENT * mu * u2 * pc2x + u3 * px1
        val ny = mu3 * py0 + CUBIC_CONTROL_COEFFICIENT * mu2 * u * pc1y + CUBIC_CONTROL_COEFFICIENT * mu * u2 * pc2y + u3 * py1
        out.addChord(prevX, prevY, nx, ny)
        prevX = nx
        prevY = ny
    }
}

/**
 * Flatten a quadratic Bézier from ([px0], [py0]) through control point
 * ([pc1x], [pc1y]) to ([px1], [py1]) by adaptive uniform sampling.
 */
private fun flattenQuad(
    px0: Float,
    py0: Float,
    pc1x: Float,
    pc1y: Float,
    px1: Float,
    py1: Float,
    out: FlattenedPath,
) {
    val polyLen = hypot(pc1x - px0, pc1y - py0) + hypot(px1 - pc1x, py1 - pc1y)
    val n = ceil(polyLen / CURVE_FLATNESS).toInt().coerceIn(CURVE_SEGMENTS_MIN, CURVE_SEGMENTS_MAX)
    var prevX = px0
    var prevY = py0
    for (step in 1..n) {
        val u = step.toFloat() / n.toFloat()
        val mu = 1f - u
        val nx = mu * mu * px0 + 2f * mu * u * pc1x + u * u * px1
        val ny = mu * mu * py0 + 2f * mu * u * pc1y + u * u * py1
        out.addChord(prevX, prevY, nx, ny)
        prevX = nx
        prevY = ny
    }
}

/**
 * Flatten an elliptical arc from ([x0], [y0]) described by [arc].
 *
 * When [arcCenterParameterization] returns `null` (degenerate: zero radius
 * or coincident endpoints) the arc degenerates to a straight chord from
 * the current point to the arc endpoint.
 *
 * Otherwise the ellipse is sampled parametrically using the E(θ) formula
 * (same rotation math as [arcToCubics]). N is derived
 * from |deltaTheta| / [ARC_MAX_RADS_PER_CHORD], clamped to
 * [[ARC_SEGMENTS_MIN], [ARC_SEGMENTS_MAX]]. The last sample is pinned to
 * the authored endpoint ([arc.x], [arc.y]) to prevent float-drift gaps.
 */
private fun flattenArc(
    x0: Float,
    y0: Float,
    arc: PathCommand.ArcTo,
    out: FlattenedPath,
) {
    val center = arcCenterParameterization(x0, y0, arc)
    if (center == null) {
        // Degenerate arc: straight line to endpoint.
        out.addChord(x0, y0, arc.x, arc.y)
        return
    }
    val n =
        ceil(abs(center.deltaTheta) / ARC_MAX_RADS_PER_CHORD)
            .toInt()
            .coerceIn(ARC_SEGMENTS_MIN, ARC_SEGMENTS_MAX)
    var prevX = x0
    var prevY = y0
    for (step in 1 until n) {
        val theta = center.theta1 + center.deltaTheta * (step.toFloat() / n.toFloat())
        val cosTheta = cos(theta)
        val sinTheta = sin(theta)
        val nx = center.cx + center.cosPhi * center.rx * cosTheta - center.sinPhi * center.ry * sinTheta
        val ny = center.cy + center.sinPhi * center.rx * cosTheta + center.cosPhi * center.ry * sinTheta
        out.addChord(prevX, prevY, nx, ny)
        prevX = nx
        prevY = ny
    }
    // Pin the final chord to the authored endpoint.
    out.addChord(prevX, prevY, arc.x, arc.y)
}

// ─────────────────────────────────────────────────────────────────────────────
// Low-level math helpers
// ─────────────────────────────────────────────────────────────────────────────

/** Linear interpolation between [a] and [b] at fraction [t]. */
private fun lerp(
    a: Float,
    b: Float,
    t: Float,
): Float = a + (b - a) * t
