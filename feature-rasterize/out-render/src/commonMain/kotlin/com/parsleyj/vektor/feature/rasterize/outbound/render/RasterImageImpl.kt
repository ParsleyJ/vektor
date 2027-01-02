package com.parsleyj.vektor.feature.rasterize.outbound.render

import androidx.compose.ui.graphics.ImageBitmap

/**
 * A raster over a Compose [ImageBitmap].
 *
 * The bitmap stays private to this module: callers read pixels or encode through this class only.
 */
public class RasterImageImpl internal constructor(
    private val bitmap: ImageBitmap,
) {
    /** Width in pixels. */
    public val width: Int get() = bitmap.width

    /** Height in pixels. */
    public val height: Int get() = bitmap.height

    /** The Compose bitmap behind this raster. */
    public fun asImageBitmap(): ImageBitmap = bitmap

    /** The ARGB colour at [x], [y]. */
    public fun pixelAt(
        x: Int,
        y: Int,
    ): Int {
        require(value = x in 0 until bitmap.width && y in 0 until bitmap.height) {
            "pixel ($x, $y) is outside ${bitmap.width}x${bitmap.height}"
        }
        val buffer = IntArray(size = 1)
        bitmap.readPixels(buffer = buffer, startX = x, startY = y, width = 1, height = 1)
        return buffer[0]
    }

    /** Every pixel, row-major, one ARGB `Int` per pixel. */
    public fun readPixels(): IntArray {
        val buffer = IntArray(size = bitmap.width * bitmap.height)
        bitmap.readPixels(buffer = buffer)
        return buffer
    }

    /** Encode this raster to [format] bytes. */
    public fun encode(
        format: RasterFormat,
        quality: Int,
    ): ByteArray {
        require(value = quality in 0..MAX_QUALITY) { "quality must be in 0..100, was $quality" }
        return encodeImage(bitmap = bitmap, format = format, quality = quality)
    }
}
