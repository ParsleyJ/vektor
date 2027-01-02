package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.graphics.ImageBitmap
import com.parsleyj.vektor.ArgbColor
import com.parsleyj.vektor.EncodedImage
import com.parsleyj.vektor.ImageFormat
import com.parsleyj.vektor.PixelSize
import com.parsleyj.vektor.RasterImage
import com.parsleyj.vektor.RasterPixels

/**
 * [RasterImage] over a Compose [ImageBitmap].
 *
 * The bitmap stays private to this module: callers read pixels or encode through the public
 * interface only.
 */
internal class RasterImageImpl(
    private val bitmap: ImageBitmap,
) : RasterImage {
    internal fun asImageBitmap(): ImageBitmap = bitmap

    override val size: PixelSize get() = PixelSize(bitmap.width, bitmap.height)

    override fun pixelAt(
        x: Int,
        y: Int,
    ): ArgbColor {
        require(x in 0 until bitmap.width && y in 0 until bitmap.height) {
            "pixel ($x, $y) is outside ${bitmap.width}x${bitmap.height}"
        }
        val buffer = IntArray(1)
        bitmap.readPixels(buffer, x, y, 1, 1)
        return ArgbColor(buffer[0])
    }

    override fun readPixels(): RasterPixels {
        val buffer = IntArray(bitmap.width * bitmap.height)
        bitmap.readPixels(buffer)
        return RasterPixels(buffer, size)
    }

    override fun encode(
        format: ImageFormat,
        quality: Int,
    ): EncodedImage {
        require(quality in 0..MAX_QUALITY) { "quality must be in 0..100, was $quality" }
        return EncodedImage(encodeImage(bitmap, format, quality))
    }
}

/** The Compose bitmap behind a [RasterImage], for the renderer's own outbound code only. */
internal val RasterImage.composeBitmap: ImageBitmap
    get() = (this as RasterImageImpl).asImageBitmap()
