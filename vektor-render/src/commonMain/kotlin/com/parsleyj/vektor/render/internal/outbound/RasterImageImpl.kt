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
    override val size: PixelSize get() = PixelSize(width = bitmap.width, height = bitmap.height)

    internal fun asImageBitmap(): ImageBitmap = bitmap

    override fun pixelAt(
        x: Int,
        y: Int,
    ): ArgbColor {
        require(value = x in 0 until bitmap.width && y in 0 until bitmap.height) {
            "pixel ($x, $y) is outside ${bitmap.width}x${bitmap.height}"
        }
        val buffer = IntArray(size = 1)
        bitmap.readPixels(buffer = buffer, startX = x, startY = y, width = 1, height = 1)
        return ArgbColor(argb = buffer[0])
    }

    override fun readPixels(): RasterPixels {
        val buffer = IntArray(size = bitmap.width * bitmap.height)
        bitmap.readPixels(buffer = buffer)
        return RasterPixels(data = buffer, size = size)
    }

    override fun encode(
        format: ImageFormat,
        quality: Int,
    ): EncodedImage {
        require(value = quality in 0..MAX_QUALITY) { "quality must be in 0..100, was $quality" }
        return EncodedImage(data = encodeImage(bitmap = bitmap, format = format, quality = quality))
    }
}

/** The Compose bitmap behind a [RasterImage], for the renderer's own outbound code only. */
internal val RasterImage.composeBitmap: ImageBitmap
    get() = (this as RasterImageImpl).asImageBitmap()
