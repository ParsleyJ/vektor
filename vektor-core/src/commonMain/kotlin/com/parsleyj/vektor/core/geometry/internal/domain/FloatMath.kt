package com.parsleyj.vektor.core.geometry.internal.domain

/** Tolerance for testing whether an affine transform's determinant is too
 *  close to zero to invert reliably. Guards [Affine.inverse] against
 *  a near-singular matrix producing catastrophically large coefficients. */
internal const val EPSILON_DETERMINANT: Float = 1e-7f

/** Tolerance for arc-angle boundary comparisons (radians). Used when
 *  deciding whether a candidate extremum angle lies on the swept arc. */
internal const val EPSILON_ARC_ANGLE: Float = 1e-7f

/** Tolerance for degenerate miter-join geometry. Guards the bisector-length
 *  and sin(α) checks inside the stroke-bounds join accumulator: values below
 *  this indicate a near-straight or anti-parallel join where no miter spike
 *  can form. */
internal const val EPSILON_JOIN_DEGENERATE: Float = 1e-7f

/** Tolerance for near-zero magnitudes: denominator values, vector lengths,
 *  and similar scalars. When a Float quantity is below this threshold it is
 *  treated as effectively zero (e.g. a zero-length segment, a degenerate
 *  denominator in a quadratic solve). */
internal const val EPSILON_NEAR_ZERO: Float = 1e-10f

/** Tolerance for squared vector lengths. When `dx*dx + dy*dy` falls below
 *  this value the displacement vector is treated as zero, allowing the cubic
 *  Bézier tangent fallback chain to skip to the next control point. */
internal const val EPSILON_LENGTH_SQUARED: Float = 1e-20f

internal const val PERCENT_SCALE: Float = 100f
