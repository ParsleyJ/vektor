package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.document.DecodedImage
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
private val SHRINKING: SamplingMode = FilterMipmap(filterMode = FilterMode.LINEAR, mipmapMode = MipmapMode.LINEAR)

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
            Data.makeFromBytes(bytes = bytes).use { data ->
                Codec.makeFromData(data = data).use { codec ->
                    decodeUsingBounds(codec = codec, maxPixels = maxPixels) {
                        refused =
                            it
                    }
                }
            }
        } catch (_: Exception) {
            null
        }
    refused?.let(block = onRefused)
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
            decodeAt(size = IntSize(width = codec.width, height = codec.height), codec = codec)
        } else {
            decodeReduced(codec = codec)
        }
    val intrinsic = orientedSize(width = codec.width, height = codec.height, origin = codec.encodedOrigin)
    return read?.let { decodedRaster(bitmap = it.bitmap, intrinsic = intrinsic, isPartial = it.isPartial) }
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
        IntSize(width = height, height = width)
    } else {
        IntSize(width = width, height = height)
    }

/** Skia's JPEG decoder scales in eighths; WebP accepts the exact target size. */
private fun decodeReduced(codec: Codec): ReadPicture? =
    when (codec.encodedImageFormat) {
        EncodedImageFormat.JPEG -> {
            decodeAt(size = jpegDecodeSize(width = codec.width, height = codec.height), codec = codec)
        }

        EncodedImageFormat.WEBP -> {
            decodeAt(size = reducedRasterSize(width = codec.width, height = codec.height), codec = codec)
        }

        else -> {
            // The bindings expose no row/region decoder for PNG. Keep the full
            // intermediate out of Skia's image cache and release it after scaling.
            // In the file's own pixel form a grey picture takes one byte for each pixel.
            val whole = codec.imageInfo.withColorAlphaType(alphaType = ColorAlphaType.PREMUL)
            readThrough(
                info = whole,
                codec = codec,
                size = reducedRasterSize(width = codec.width, height = codec.height),
            ) { bitmap, image ->
                // Not `== true`: in JavaScript the binding returns the number 1, which differs from `true` there.
                bitmap.peekPixels()?.use { image.scalePixels(dst = it, samplingMode = SHRINKING, cache = false) }
                    ?: false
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
        return composeBitmap(size = size) { bitmap ->
            isWhole = codec.fill(pixels = bitmap)
            true
        }?.let { ReadPicture(bitmap = it, isPartial = !isWhole) }
    }
    val shown = orientedSize(width = size.width, height = size.height, origin = origin)
    return readThrough(info = srgbInfo(size = size), codec = codec, size = shown) { bitmap, image ->
        Canvas(bitmap = bitmap).use { canvas ->
            canvas.concat(matrix = origin.toMatrix(w = shown.width, h = shown.height))
            canvas.drawImage(image = image, left = 0f, top = 0f)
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
        if (!stored.allocPixels(imageInfo = info)) {
            return null
        }
        val isWhole = codec.fill(pixels = stored)
        Image.makeFromBitmap(bitmap = stored.setImmutable()).use { image ->
            composeBitmap(
                size = size,
            ) { bitmap -> draw(bitmap, image) }?.let { ReadPicture(bitmap = it, isPartial = !isWhole) }
        }
    }

/** Fills [pixels]; of a file that is cut off or damaged, with the part that can be read. `false` for such a file. */
private fun Codec.fill(pixels: Bitmap): Boolean {
    try {
        readPixels(bitmap = pixels)
        return true
    } catch (error: IllegalArgumentException) {
        val reason = error.message.orEmpty()
        if (!reason.startsWith(prefix = CUT_OFF_MESSAGE) && !reason.startsWith(prefix = DAMAGED_MESSAGE)) {
            throw error
        }
        return false
    }
}

private fun srgbInfo(size: IntSize): ImageInfo =
    ImageInfo.makeN32Premul(width = size.width, height = size.height, colorSpace = ColorSpace.sRGB)

private inline fun composeBitmap(
    size: IntSize,
    fill: (Bitmap) -> Boolean,
): ImageBitmap? {
    val bitmap = Bitmap()
    var complete = false
    try {
        complete = bitmap.allocPixels(imageInfo = srgbInfo(size = size)) && fill(bitmap)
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
        .map {
            IntSize(
                width = (width * it + roundUp) / JPEG_SCALE_DENOMINATOR,
                height =
                    (height * it + roundUp) / JPEG_SCALE_DENOMINATOR,
            )
        }.first { it.width.toLong() * it.height <= MAX_PICTURE_PIXELS }
}
