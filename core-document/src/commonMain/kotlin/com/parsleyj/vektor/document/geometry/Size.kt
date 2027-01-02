package com.parsleyj.vektor.document.geometry

/**
 * A 2D extent (width × height) in user-space units.
 *
 * Used for SVG viewports, intrinsic image dimensions, and any
 * other "how big" quantity that doesn't carry a position.
 *
 * @property width extent along x.
 * @property height extent along y.
 */
public data class Size(
    val width: Float,
    val height: Float,
) {
    /**
     * `true` when [width] or [height] is non-positive.
     *
     * Note that `NaN` dimensions are *not* considered empty — every
     * IEEE-754 comparison with `NaN` is false. Callers needing
     * NaN-aware emptiness should check explicitly.
     */
    val isEmpty: Boolean get() = width <= 0f || height <= 0f
}
