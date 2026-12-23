package com.parsleyj.vektor.compose.internal.domain

import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Point
import kotlin.math.abs

/** Mirrors the singularity threshold of core's `Affine.inverse` (`EPSILON_DETERMINANT`, internal there). */
private const val MIN_ABS_DETERMINANT: Float = 1e-7f

/**
 * Maps a composable-local [pixel] point into document user space by inverting [fit].
 *
 * Returns `null` when [fit] is not invertible (zero or non-finite determinant), so the caller drops the
 * event instead of letting [Affine.inverse] throw.
 */
internal fun pointerToDocument(
    pixel: Point,
    fit: Affine,
): Point? = fit.inverseOrNull()?.apply(pixel)

/** The inverse of this transform, or `null` when its determinant is zero or not finite. */
internal fun Affine.inverseOrNull(): Affine? {
    val determinant = a * d - b * c
    return if (!determinant.isFinite() || abs(determinant) < MIN_ABS_DETERMINANT) {
        null
    } else {
        inverse()
    }
}
