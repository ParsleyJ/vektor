package com.parsleyj.vektor.infra.draw.assembly

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.document.DecodedImage
import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.SizedImageKey
import kotlin.math.sqrt

/** Allows ordinary phone photos and keeps a four-byte raster below Android's bitmap draw limit. */
internal const val MAX_PICTURE_PIXELS: Long = 4096L * 4096L

/** Every platform decodes to four channels of one byte. */
public const val BYTES_PER_PIXEL: Int = 4

/**
 * The built-in renderer's own [ImageRef.CustomKey], minted by
 * [DefaultImageDecoder]: the decoded bitmap and its sampling resources ride inside it, and
 * [ComposeCanvasRenderer] pulls it back out at draw time — it is the one
 * `CustomKey` the renderer recognises and draws. Core never sees the type.
 */
public class BitmapKey(
    public val bitmap: ImageBitmap,
    public val reducedFrom: IntSize? = null,
    public val isPartial: Boolean = false,
) : SizedImageKey {
    internal val sampling: PictureSampling = PictureSampling(bitmap = bitmap)

    override val pixelWidth: Int
        get() = bitmap.width

    override val pixelHeight: Int
        get() = bitmap.height
}

/** Platform codec hook for [DefaultImageDecoder]; `null` = undecodable. */
public expect fun decodeImageBytes(
    bytes: ByteArray,
    maxPixels: Long = DEFAULT_MAX_IMAGE_PIXELS,
    onRefused: (Long) -> Unit = {},
): DecodedImage?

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
    return DecodedImage(
        width = intrinsic.width,
        height = intrinsic.height,
        key = BitmapKey(bitmap = bitmap, reducedFrom = reduced, isPartial = isPartial),
    )
}

/** Fit a raster to the area limit, rounding down to keep both dimensions within the budget. */
internal fun reducedRasterSize(
    width: Int,
    height: Int,
): IntSize {
    val ratio = sqrt(x = MAX_PICTURE_PIXELS.toDouble() / (width.toLong() * height))
    val targetWidth = (width * ratio).toInt().coerceIn(minimumValue = 1, maximumValue = MAX_PICTURE_PIXELS.toInt())
    val targetHeight =
        (height * ratio).toInt().coerceIn(
            minimumValue = 1,
            maximumValue =
                (
                    MAX_PICTURE_PIXELS /
                        targetWidth
                ).toInt(),
        )
    return IntSize(width = targetWidth, height = targetHeight)
}
