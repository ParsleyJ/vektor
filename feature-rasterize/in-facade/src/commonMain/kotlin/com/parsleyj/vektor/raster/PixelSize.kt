package com.parsleyj.vektor.raster

import kotlin.jvm.JvmInline

/** Bit width of each packed dimension: the width sits above the height. */
private const val PACKED_DIMENSION_BITS: Int = 32

/** Mask selecting the low 32 bits of a packed [Long]. */
private const val LOW_DIMENSION_MASK: Long = 0xFFFFFFFFL

/**
 * An integer width and height in pixels.
 *
 * Stored as a single packed `Long` (width in the high 32 bits, height in the low 32 bits), the
 * same layout as Compose's `IntSize` and core's `Point`.
 */
@JvmInline
public value class PixelSize(
    public val packed: Long,
) {
    /** The width in pixels, recovered from the high 32 bits of [packed]. */
    public val width: Int get() = (packed ushr PACKED_DIMENSION_BITS).toInt()

    /** The height in pixels, recovered from the low 32 bits of [packed]. */
    public val height: Int get() = packed.toInt()

    /** Factory helpers for [PixelSize]. */
    public companion object {
        /** A zero width and height. */
        public val ZERO: PixelSize = PixelSize(width = 0, height = 0)
    }
}

/** Build a [PixelSize] from a [width] and [height] in pixels. */
public fun PixelSize(
    width: Int,
    height: Int,
): PixelSize {
    val packedWidth = width.toLong() shl PACKED_DIMENSION_BITS
    val packedHeight = height.toLong() and LOW_DIMENSION_MASK
    return PixelSize(packed = packedWidth or packedHeight)
}
