package com.parsleyj.vektor.raster

import com.parsleyj.vektor.document.InternalVektorApi

private const val HASH_MULTIPLIER: Int = 31

/** Wraps pixels read from an outbound raster. */
@InternalVektorApi
public fun rasterPixelsOf(
    data: IntArray,
    size: PixelSize,
): RasterPixels = RasterPixels(data = data, size = size)
private const val RASTER_PIXELS_DESCRIPTION: String = "RasterPixels(size="
private const val RASTER_PIXELS_DIMENSIONS: String = "x"

/**
 * A copy of an image's pixels as ARGB `Int`s in row-major order, in a wrapper that cannot be
 * mutated from outside.
 *
 * @property size the pixel dimensions of the buffer.
 */
public class RasterPixels internal constructor(
    private val data: IntArray,
    public val size: PixelSize,
) {
    /** Copy of the pixels, row-major, one ARGB `Int` per pixel. */
    public val pixels: IntArray get() = data.copyOf()

    /** Copy of the pixels, row-major, one ARGB `Int` per pixel. */
    public fun toIntArray(): IntArray = data.copyOf()

    /**
     * The ARGB colour of the pixel at [x], [y].
     *
     * @throws IllegalArgumentException when the coordinate is outside [size].
     */
    public fun pixelAt(
        x: Int,
        y: Int,
    ): ArgbColor {
        require(value = x in 0 until size.width && y in 0 until size.height) {
            "pixel ($x, $y) is outside ${size.width}x${size.height}"
        }
        return ArgbColor(argb = data[y * size.width + x])
    }

    override fun equals(other: Any?): Boolean =
        other is RasterPixels && size == other.size && data.contentEquals(other = other.data)

    override fun hashCode(): Int = HASH_MULTIPLIER * size.hashCode() + data.contentHashCode()

    override fun toString(): String = "$RASTER_PIXELS_DESCRIPTION${size.width}$RASTER_PIXELS_DIMENSIONS${size.height})"
}
