package com.parsleyj.vektor.build

import kotlin.math.PI

/** Degrees in a half turn, the divisor that converts degrees to radians with [PI]. */
private const val HALF_TURN_DEGREES: Double = 180.0

/**
 * Converts degrees to radians for use with `Affine.rotate(radians)`.
 *
 * `Affine.rotate` takes radians; this helper lets you write `deg(45f)` at
 * call sites instead of spelling out the conversion each time.
 * For an identity no-op see [rad].
 */
public fun deg(degrees: Float): Float = (degrees * PI / HALF_TURN_DEGREES).toFloat()

/**
 * Identity pass-through for a radian value, for read-clarity at call sites.
 *
 * `rad(x)` returns `x` unchanged. Its only purpose is symmetry with [deg]:
 * both helpers make the unit explicit when mixing degree and radian sources
 * in the same file.
 */
public fun rad(radians: Float): Float = radians
