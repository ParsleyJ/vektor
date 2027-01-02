package com.parsleyj.vektor.document.geometry.internal.domain

import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.geometry.Affine
import kotlin.math.abs

/**
 * How small the determinant is, next to the two products it is the difference of, when only
 * rounding keeps it from zero.
 */
private const val COLLAPSED_DETERMINANT_RATIO: Float = 1e-6f

/**
 * Whether this transform flattens the plane to a line or a point, or its inverse has a
 * coefficient a Float cannot hold. A very small scale doesn't: large content under one is visible.
 */
@InternalVektorApi
public val Affine.isCollapsed: Boolean
    get() = inverseOrNull() == null

/** The inverse, or `null` when collapsed or any inverse coefficient is outside the finite Float range. */
@InternalVektorApi
public fun Affine.inverseOrNull(): Affine? {
    val determinant = a * d - b * c
    val passesRatio = abs(x = determinant) > COLLAPSED_DETERMINANT_RATIO * (abs(x = a * d) + abs(x = b * c))
    if (!passesRatio) {
        return null
    }
    val invDet = 1f / determinant
    val inverse =
        Affine(
            a = d * invDet,
            b = -b * invDet,
            c = -c * invDet,
            d = a * invDet,
            e = (c * f - d * e) * invDet,
            f = (b * e - a * f) * invDet,
        )
    val fitsFloat =
        abs(x = inverse.a) <= Float.MAX_VALUE && abs(x = inverse.b) <= Float.MAX_VALUE &&
            abs(x = inverse.c) <= Float.MAX_VALUE &&
            abs(x = inverse.d) <= Float.MAX_VALUE && abs(x = inverse.e) <= Float.MAX_VALUE &&
            abs(x = inverse.f) <= Float.MAX_VALUE
    return if (fitsFloat) {
        inverse
    } else {
        null
    }
}

/** Tolerance for arc-angle boundary comparisons (radians). Used when
 *  deciding whether a candidate extremum angle lies on the swept arc. */
@InternalVektorApi
public const val EPSILON_ARC_ANGLE: Float = 1e-7f

/** Tolerance for degenerate miter-join geometry. Guards the bisector-length
 *  and sin(α) checks inside the stroke-bounds join accumulator: values below
 *  this indicate a near-straight or anti-parallel join where no miter spike
 *  can form. */
@InternalVektorApi
public const val EPSILON_JOIN_DEGENERATE: Float = 1e-7f

/** Tolerance for near-zero magnitudes: denominator values, vector lengths,
 *  and similar scalars. When a Float quantity is below this threshold it is
 *  treated as effectively zero (e.g. a zero-length segment, a degenerate
 *  denominator in a quadratic solve). */
@InternalVektorApi
public const val EPSILON_NEAR_ZERO: Float = 1e-10f

/** Tolerance for squared vector lengths. When `dx*dx + dy*dy` falls below
 *  this value the displacement vector is treated as zero, allowing the cubic
 *  Bézier tangent fallback chain to skip to the next control point. */
@InternalVektorApi
public const val EPSILON_LENGTH_SQUARED: Float = 1e-20f

@InternalVektorApi
public const val PERCENT_SCALE: Float = 100f

/** The largest coordinate that reaches the drawing. The distance between two
 *  of these, and its square, still fit in a Float; without that a graphics
 *  library cannot make a gradient or a light from them. */
private const val MAX_COORDINATE: Float = 1e18f

/** This coordinate, or the nearest one that can be drawn with; 0 for NaN, which 0 times an overflow gives. */
@InternalVektorApi
public fun Float.drawableCoordinate(): Float =
    if (isNaN()) {
        0f
    } else {
        coerceIn(minimumValue = -MAX_COORDINATE, maximumValue = MAX_COORDINATE)
    }

/**
 * This size, or the nearest one that can be drawn with, which is at most the distance between the
 * two outermost coordinates; 0 for NaN and for a negative size.
 */
@InternalVektorApi
public fun Float.drawableSize(): Float =
    if (isNaN()) {
        0f
    } else {
        coerceIn(minimumValue = 0f, maximumValue = 2 * MAX_COORDINATE)
    }
