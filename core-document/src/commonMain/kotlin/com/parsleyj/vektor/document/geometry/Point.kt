package com.parsleyj.vektor.document.geometry

import kotlin.jvm.JvmInline

/** Bit width of each packed coordinate half: the X half sits above the Y half. */
private const val PACKED_HALF_BITS: Int = 32

/** Mask selecting the low 32 bits of a packed [Long]. */
private const val LOW_HALF_MASK: Long = 0xFFFFFFFFL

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
    public val x: Float get() = Float.fromBits(bits = (packed ushr PACKED_HALF_BITS).toInt())

    /** The Y coordinate, recovered from the low 32 bits of [packed]. */
    public val y: Float get() = Float.fromBits(bits = packed.toInt())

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
    val hi = (x.toRawBits().toLong() and LOW_HALF_MASK) shl PACKED_HALF_BITS
    val lo = y.toRawBits().toLong() and LOW_HALF_MASK
    return Point(packed = hi or lo)
}
