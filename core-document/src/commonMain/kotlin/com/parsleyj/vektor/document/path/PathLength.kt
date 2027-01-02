package com.parsleyj.vektor.document.path

import com.parsleyj.vektor.document.geometry.Point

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
public fun PathData.length(): Float = flattened.total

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
    val flat = flattened
    val total = flat.total
    val sentinel = flat.startPointOrOrigin()
    if (total <= 0f) {
        return sentinel
    }
    val target = t.coerceIn(minimumValue = 0f, maximumValue = 1f) * total
    return flat.pointAt(target = target, fallback = sentinel)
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
    val flat = flattened
    val total = flat.total
    val sentinel = flat.startPointOrOrigin()
    if (total <= 0f) {
        return Point(x = 1f, y = 0f)
    }
    val target = t.coerceIn(minimumValue = 0f, maximumValue = 1f) * total
    return flat.frameAt(target = target, fallback = sentinel).tangent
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
    val flat = flattened
    val total = flat.total
    val sentinel = flat.startPointOrOrigin()
    if (total <= 0f) {
        return PathFrame(point = sentinel, tangent = Point(x = 1f, y = 0f))
    }
    val target = t.coerceIn(minimumValue = 0f, maximumValue = 1f) * total
    return flat.frameAt(target = target, fallback = sentinel)
}
