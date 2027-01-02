package com.parsleyj.vektor.document.paint

/** The colour space in which a gradient mixes the colours of its stops (`color-interpolation`). */
public enum class ColorInterpolation {
    /** Mix the encoded sRGB values. The default, also for `auto`. */
    SRGB,

    /** Mix the light intensities, which makes the middle between a dark and a light colour lighter. */
    LINEAR_RGB,
}
