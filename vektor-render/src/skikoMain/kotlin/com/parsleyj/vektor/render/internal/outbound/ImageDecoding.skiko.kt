package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.core.DecodedImage
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Codec
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.Data
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.EncodedOrigin
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.impl.use

/** Averages the pixels that fall together, so that thin lines stay. */
private val SHRINKING: SamplingMode = FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR)

/** Start of Skia's message for a file that ends too early, whose pixels up to there are filled. */
private const val CUT_OFF_MESSAGE: String = "Incomplete input"

/** Start of Skia's message for damage inside the file, whose pixels up to there are filled. */
private const val DAMAGED_MESSAGE: String = "Error in input"

/** Reads the encoded bounds before it asks for pixels. The pixels are sRGB, converted from the picture's colour profile. */
internal actual fun decodeImageBytes(
    bytes: ByteArray,
    maxPixels: Long,
    onRefused: (Long) -> Unit,
): DecodedImage? {
    var refused: Long? = null
    val result =
        try {
            Data.makeFromBytes(bytes).use { data ->
                Codec.makeFromData(data).use { codec -> decodeUsingBounds(codec, maxPixels) { refused = it } }
            }
        } catch (_: Exception) {
            null
        }
    refused?.let(onRefused)
    return result
}

private fun decodeUsingBounds(
    codec: Codec,
    maxPixels: Long,
    onRefused: (Long) -> Unit,
): DecodedImage? {
    val pixels = codec.width.toLong() * codec.height
    if (pixels > maxPixels) {
        onRefused(pixels)
        return null
    }
    val read =
        if (pixels <= MAX_PICTURE_PIXELS) {
            decodeAt(IntSize(codec.width, codec.height), codec)
        } else {
            decodeReduced(codec)
        }
    val intrinsic = orientedSize(codec.width, codec.height, codec.encodedOrigin)
    return read?.let { decodedRaster(it.bitmap, intrinsic, isPartial = it.isPartial) }
}

/** What was read of a file; [isPartial] when it is cut off or damaged. */
private class ReadPicture(
    val bitmap: ImageBitmap,
    val isPartial: Boolean,
)

private fun orientedSize(
    width: Int,
    height: Int,
    origin: EncodedOrigin,
): IntSize =
    if (origin.swapsWidthHeight()) {
        IntSize(height, width)
    } else {
        IntSize(width, height)
    }

/** Skia's JPEG decoder scales in eighths; WebP accepts the exact target size. */
private fun decodeReduced(codec: Codec): ReadPicture? =
    when (codec.encodedImageFormat) {
        EncodedImageFormat.JPEG -> {
            decodeAt(jpegDecodeSize(codec.width, codec.height), codec)
        }

        EncodedImageFormat.WEBP -> {
            decodeAt(reducedRasterSize(codec.width, codec.height), codec)
        }

        else -> {
            // The bindings expose no row/region decoder for PNG. Keep the full
            // intermediate out of Skia's image cache and release it after scaling.
            // In the file's own pixel form a grey picture takes one byte for each pixel.
            val whole = codec.imageInfo.withColorAlphaType(ColorAlphaType.PREMUL)
            readThrough(whole, codec, reducedRasterSize(codec.width, codec.height)) { bitmap, image ->
                // Not `== true`: in JavaScript the binding returns the number 1, which differs from `true` there.
                bitmap.peekPixels()?.use { image.scalePixels(it, SHRINKING, cache = false) } ?: false
            }
        }
    }

/** The picture of [codec], which reads it at [size], turned as its orientation says. */
private fun decodeAt(
    size: IntSize,
    codec: Codec,
): ReadPicture? {
    val origin = codec.encodedOrigin
    if (origin == EncodedOrigin.TOP_LEFT) {
        var isWhole = true
        return composeBitmap(size) { bitmap ->
            isWhole = codec.fill(bitmap)
            true
        }?.let { ReadPicture(it, isPartial = !isWhole) }
    }
    val shown = orientedSize(size.width, size.height, origin)
    return readThrough(srgbInfo(size), codec, shown) { bitmap, image ->
        Canvas(bitmap).use { canvas ->
            canvas.concat(origin.toMatrix(shown.width, shown.height))
            canvas.drawImage(image, 0f, 0f)
        }
        true
    }
}

/** The picture of [codec], read as [info] and then drawn by [draw] into a bitmap of [size]. */
private inline fun readThrough(
    info: ImageInfo,
    codec: Codec,
    size: IntSize,
    draw: (Bitmap, Image) -> Boolean,
): ReadPicture? =
    Bitmap().use { stored ->
        if (!stored.allocPixels(info)) {
            return null
        }
        val isWhole = codec.fill(stored)
        Image.makeFromBitmap(stored.setImmutable()).use { image ->
            composeBitmap(size) { bitmap -> draw(bitmap, image) }?.let { ReadPicture(it, isPartial = !isWhole) }
        }
    }

/** Fills [pixels]; of a file that is cut off or damaged, with the part that can be read. `false` for such a file. */
private fun Codec.fill(pixels: Bitmap): Boolean {
    try {
        readPixels(pixels)
        return true
    } catch (error: IllegalArgumentException) {
        val reason = error.message.orEmpty()
        if (!reason.startsWith(CUT_OFF_MESSAGE) && !reason.startsWith(DAMAGED_MESSAGE)) {
            throw error
        }
        return false
    }
}

private fun srgbInfo(size: IntSize): ImageInfo = ImageInfo.makeN32Premul(size.width, size.height, ColorSpace.sRGB)

private inline fun composeBitmap(
    size: IntSize,
    fill: (Bitmap) -> Boolean,
): ImageBitmap? {
    val bitmap = Bitmap()
    var complete = false
    try {
        complete = bitmap.allocPixels(srgbInfo(size)) && fill(bitmap)
        return if (complete) {
            bitmap.setImmutable().asComposeImageBitmap()
        } else {
            null
        }
    } finally {
        if (!complete) {
            bitmap.close()
        }
    }
}

private const val JPEG_SCALE_DENOMINATOR: Int = 8

/** The largest size that Skia's JPEG decoder can give within the limit. */
private fun jpegDecodeSize(
    width: Int,
    height: Int,
): IntSize {
    val roundUp = JPEG_SCALE_DENOMINATOR - 1
    return (roundUp downTo 1)
        .map { IntSize((width * it + roundUp) / JPEG_SCALE_DENOMINATOR, (height * it + roundUp) / JPEG_SCALE_DENOMINATOR) }
        .first { it.width.toLong() * it.height <= MAX_PICTURE_PIXELS }
}
