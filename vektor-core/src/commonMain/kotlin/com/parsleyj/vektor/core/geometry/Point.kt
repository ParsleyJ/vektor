package com.parsleyj.vektor.core.geometry

import kotlin.jvm.JvmInline

/**
 * A 2D point in user-space coordinates.
 *
 * Stored as a single packed `Long` so it can flow through hot paths
 * (path parsing, transform application, hit-testing) without allocation
 * or boxing. Use [Point] (the top-level constructor) to build instances
 * from float coordinates; the [packed] form is a low-level escape hatch.
 *
 * Equality is bitwise on the packed representation, so two `Point`s
 * built from `NaN` components are considered equal even though
 * `Float.NaN != Float.NaN`.
 */
@JvmInline
public value class Point(
    public val packed: Long,
) {
    /** The X coordinate, recovered from the high 32 bits of [packed]. */
    public val x: Float get() = Float.fromBits((packed ushr 32).toInt())

    /** The Y coordinate, recovered from the low 32 bits of [packed]. */
    public val y: Float get() = Float.fromBits(packed.toInt())

    /** Extension point for `Point.Companion` factory helpers. */
    public companion object
}

/**
 * Build a [Point] from float coordinates by packing the two IEEE-754
 * bit patterns into a single `Long`. Bit patterns (including all `NaN`
 * payloads and signed zero) are preserved through the round-trip.
 */
public fun Point(
    x: Float,
    y: Float,
): Point {
    val hi = (x.toRawBits().toLong() and 0xFFFFFFFFL) shl 32
    val lo = y.toRawBits().toLong() and 0xFFFFFFFFL
    return Point(hi or lo)
}
