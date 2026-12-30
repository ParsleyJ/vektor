package com.parsleyj.vektor.render.internal.domain

// Bit shifts that place the alpha, red and green channels in a packed ARGB pixel.
internal const val ARGB_ALPHA_SHIFT: Int = 24
internal const val ARGB_RED_SHIFT: Int = 16
internal const val ARGB_GREEN_SHIFT: Int = 8

/** Mask that keeps the low 8 bits of a channel after its shift. */
internal const val CHANNEL_MASK: Int = 0xFF

/** Largest 8-bit channel value, used to normalize channels to `[0, 1]`. */
internal const val CHANNEL_MAX: Float = 255f

// sRGB transfer-function coefficients (IEC 61966-2-1).
internal const val SRGB_LINEAR_THRESHOLD: Float = 0.04045f
internal const val SRGB_ENCODE_THRESHOLD: Float = 0.0031308f
internal const val SRGB_LINEAR_SLOPE: Float = 12.92f
internal const val SRGB_OFFSET: Float = 0.055f
internal const val SRGB_SCALE: Float = 1.055f
internal const val SRGB_GAMMA: Float = 2.4f
