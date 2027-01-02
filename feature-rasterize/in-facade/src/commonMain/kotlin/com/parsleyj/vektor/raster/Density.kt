package com.parsleyj.vektor.raster

import kotlin.jvm.JvmInline

/**
 * The pixel scale used by rasterization: one logical unit becomes [density] pixels.
 */
@JvmInline
public value class Density(
    public val density: Float,
) {
    /** Factory helpers for [Density]. */
    public companion object {
        /** One logical unit per pixel. */
        public val DEFAULT: Density = Density(density = 1f)
    }
}
