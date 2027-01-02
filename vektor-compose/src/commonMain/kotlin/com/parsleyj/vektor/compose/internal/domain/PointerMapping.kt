package com.parsleyj.vektor.compose.internal.domain

import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Point

/**
 * Maps a composable-local [pixel] point into document user space by inverting [fit].
 *
 * Returns `null` when [fit] is not invertible (zero or non-finite determinant), so the caller drops the
 * event instead of letting [Affine.inverse] throw.
 */
internal fun pointerToDocument(
    pixel: Point,
    fit: Affine,
): Point? = fit.inverseOrNull()?.apply(p = pixel)

/** The inverse of this transform, or `null` when it has none. */
internal fun Affine.inverseOrNull(): Affine? =
    try {
        inverse()
    } catch (_: ArithmeticException) {
        null
    }
