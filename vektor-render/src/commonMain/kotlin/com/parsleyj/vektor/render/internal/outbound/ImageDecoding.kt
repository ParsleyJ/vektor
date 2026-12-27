package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.core.DecodedImage
import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.render.DefaultImageDecoder
import kotlin.math.sqrt

/** Allows ordinary phone photos and keeps a four-byte raster below Android's bitmap draw limit. */
internal const val MAX_PICTURE_PIXELS: Long = 4096L * 4096L

/** Every platform decodes to four channels of one byte. */
internal const val BYTES_PER_PIXEL: Int = 4

/**
 * A picture that declares more pixels is refused before they are read: decoded in full it would need more than 2 GB.
 * A file of a few hundred bytes can declare that, and a progressive JPEG takes the memory even for a smaller copy.
 */
internal const val MAX_DECLARED_PIXELS: Long = (Int.MAX_VALUE / BYTES_PER_PIXEL).toLong()

/**
 * The built-in renderer's own [ImageRef.CustomKey], minted by
 * [DefaultImageDecoder] (D18): the decoded bitmap and its sampling resources ride inside it, and
 * [ComposeCanvasRenderer] pulls it back out at draw time — it is the one
 * `CustomKey` the renderer recognises and draws. Core never sees the type.
 */
internal class BitmapKey(
    internal val bitmap: ImageBitmap,
    internal val reducedFrom: IntSize? = null,
    internal val isPartial: Boolean = false,
) : ImageRef.CustomKey {
    internal val sampling: PictureSampling = PictureSampling(bitmap)
}

/** Platform codec hook for [DefaultImageDecoder]; `null` = undecodable. */
internal expect fun decodeImageBytes(bytes: ByteArray): DecodedImage?

/**
 * Keep the source dimensions for layout even when the platform decoded fewer pixels.
 * [isPartial] when the file is cut off or damaged and [bitmap] holds only a part of it.
 */
internal fun decodedRaster(
    bitmap: ImageBitmap,
    intrinsic: IntSize,
    isPartial: Boolean = false,
): DecodedImage {
    val reduced =
        if (intrinsic.width.toLong() * intrinsic.height > MAX_PICTURE_PIXELS) {
            intrinsic
        } else {
            null
        }
    return DecodedImage(intrinsic.width, intrinsic.height, BitmapKey(bitmap, reduced, isPartial))
}

/** Fit a raster to the area limit, rounding down to keep both dimensions within the budget. */
internal fun reducedRasterSize(
    width: Int,
    height: Int,
): IntSize {
    val ratio = sqrt(MAX_PICTURE_PIXELS.toDouble() / (width.toLong() * height))
    val targetWidth = (width * ratio).toInt().coerceIn(1, MAX_PICTURE_PIXELS.toInt())
    val targetHeight = (height * ratio).toInt().coerceIn(1, (MAX_PICTURE_PIXELS / targetWidth).toInt())
    return IntSize(targetWidth, targetHeight)
}
