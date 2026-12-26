package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.core.DecodedImage
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Codec
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.Data
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.EncodedOrigin
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Matrix33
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
internal actual fun decodeImageBytes(bytes: ByteArray): DecodedImage? =
    try {
        Data.makeFromBytes(bytes).use { data ->
            Codec.makeFromData(data).use { codec -> decodeUsingBounds(bytes, codec) }
        }
    } catch (_: Exception) {
        null
    }

private fun decodeUsingBounds(
    bytes: ByteArray,
    codec: Codec,
): DecodedImage? {
    val pixels = codec.width.toLong() * codec.height
    if (pixels > MAX_DECLARED_PIXELS) {
        return null
    }
    if (pixels <= MAX_PICTURE_PIXELS) {
        return Image.makeFromEncoded(bytes).use { image ->
            val size = IntSize(image.width, image.height)
            composeBitmap(size) { bitmap -> drawInto(bitmap, image, Matrix33.IDENTITY) }?.let { decodedRaster(it, size) }
        }
    }
    val intrinsic = orientedSize(codec.width, codec.height, codec.encodedOrigin)
    return decodeReduced(bytes, codec)?.let { decodedRaster(it, intrinsic) }
}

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
private fun decodeReduced(
    bytes: ByteArray,
    codec: Codec,
): ImageBitmap? =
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
            Image.makeFromEncoded(bytes).use { image ->
                composeBitmap(reducedRasterSize(image.width, image.height)) { bitmap ->
                    bitmap.peekPixels()?.use { image.scalePixels(it, SHRINKING, cache = false) } == true
                }
            }
        }
    }

/** The picture of [codec], which reads it at [size], turned as its orientation says. */
private fun decodeAt(
    size: IntSize,
    codec: Codec,
): ImageBitmap? {
    val origin = codec.encodedOrigin
    if (origin == EncodedOrigin.TOP_LEFT) {
        return composeBitmap(size) { codec.readWhatIsThere(it) }
    }
    val shown = orientedSize(size.width, size.height, origin)
    return Bitmap().use { stored ->
        if (stored.allocPixels(srgbInfo(size)) && codec.readWhatIsThere(stored)) {
            composeBitmap(shown) { bitmap ->
                Image.makeFromBitmap(stored.setImmutable()).use { drawInto(bitmap, it, origin.toMatrix(shown.width, shown.height)) }
            }
        } else {
            null
        }
    }
}

/** Fills [pixels]; of a file that is cut off or damaged, with the part that can be read, as for a small picture. */
private fun Codec.readWhatIsThere(pixels: Bitmap): Boolean {
    try {
        readPixels(pixels)
    } catch (error: IllegalArgumentException) {
        val reason = error.message.orEmpty()
        if (!reason.startsWith(CUT_OFF_MESSAGE) && !reason.startsWith(DAMAGED_MESSAGE)) {
            throw error
        }
    }
    return true
}

private fun drawInto(
    bitmap: Bitmap,
    image: Image,
    matrix: Matrix33,
): Boolean {
    Canvas(bitmap).use { canvas ->
        canvas.concat(matrix)
        canvas.drawImage(image, 0f, 0f)
    }
    return true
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
