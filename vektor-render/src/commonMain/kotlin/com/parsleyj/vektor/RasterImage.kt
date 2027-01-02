package com.parsleyj.vektor

import com.parsleyj.vektor.render.internal.outbound.MAX_QUALITY

/**
 * The raster produced by [VektorRasterizer.rasterize] and its siblings.
 *
 * An opaque handle: implementations keep their backing bitmap private and show only pixels,
 * dimensions and encoding.
 */
public interface RasterImage {
    /** The pixel dimensions of the image. */
    public val size: PixelSize

    /**
     * The ARGB colour of the pixel at [x], [y].
     *
     * @throws IllegalArgumentException when the coordinate is outside [size].
     */
    public fun pixelAt(
        x: Int,
        y: Int,
    ): ArgbColor

    /** A copy of every pixel, in a wrapper that cannot be mutated from outside. */
    public fun readPixels(): RasterPixels

    /**
     * Encode this image to [format] bytes. [quality] (0..100, default 100) applies to the lossy
     * formats (WEBP, JPEG) and is ignored for PNG.
     *
     * @throws IllegalArgumentException if [quality] is outside `0..100`.
     */
    public fun encode(
        format: ImageFormat,
        quality: Int = MAX_QUALITY,
    ): EncodedImage
}
