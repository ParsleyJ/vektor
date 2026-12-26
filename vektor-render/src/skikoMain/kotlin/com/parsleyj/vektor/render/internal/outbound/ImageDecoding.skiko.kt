package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.core.DecodedImage
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Data
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.EncodedOrigin
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.impl.use

/**
 * Read the encoded bounds before requesting pixels. Keep the existing image
 * decode for unscaled pictures, including Skia's orientation and color handling.
 */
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
    if (codec.width.toLong() * codec.height <= MAX_PICTURE_PIXELS) {
        val bitmap = Image.makeFromEncoded(bytes).use { it.toComposeImageBitmap() }
        return decodedRaster(bitmap, IntSize(bitmap.width, bitmap.height))
    }
    val origin = codec.encodedOrigin
    val intrinsic = orientedSize(codec.width, codec.height, origin)
    return decodeReduced(bytes, codec, origin)?.let { decodedRaster(it, intrinsic) }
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
    origin: EncodedOrigin,
): ImageBitmap? {
    val target = reducedRasterSize(codec.width, codec.height)
    val sampled =
        when (codec.encodedImageFormat) {
            EncodedImageFormat.JPEG -> jpegDecodeSize(codec.width, codec.height)
            EncodedImageFormat.WEBP -> target
            else -> null
        }
    if (sampled == null) {
        // The bindings expose no row/region decoder for PNG. Keep the full
        // intermediate out of Skia's image cache and release it after scaling.
        return Image.makeFromEncoded(bytes).use { image ->
            val size = reducedRasterSize(image.width, image.height)
            composeBitmap(image.imageInfo.withWidthHeight(size.width, size.height)) { bitmap ->
                bitmap.peekPixels()?.use { image.scalePixels(it, SamplingMode.LINEAR, cache = false) } == true
            }
        }
    }
    val readSize =
        if (sampled.width.toLong() * sampled.height > MAX_PICTURE_PIXELS) {
            target
        } else {
            sampled
        }
    val sampledInfo = ImageInfo.makeN32Premul(sampled.width, sampled.height, codec.colorSpace)
    if (sampled == readSize && origin == EncodedOrigin.TOP_LEFT) {
        return composeBitmap(sampledInfo) { pixels ->
            codec.readPixels(pixels)
            true
        }
    }
    val size = orientedSize(readSize.width, readSize.height, origin)
    val orientedInfo = ImageInfo.makeN32Premul(size.width, size.height, codec.colorSpace)
    return Bitmap().use { pixels ->
        if (!pixels.allocPixels(sampledInfo)) {
            return null
        }
        codec.readPixels(pixels)
        composeBitmap(orientedInfo) { oriented ->
            Image.makeFromBitmap(pixels.setImmutable()).use { source ->
                val src = Rect.makeWH(sampled.width.toFloat(), sampled.height.toFloat())
                val dst = Rect.makeWH(readSize.width.toFloat(), readSize.height.toFloat())
                Canvas(oriented).use { canvas ->
                    canvas.concat(origin.toMatrix(size.width, size.height))
                    canvas.drawImageRect(source, src, dst, SamplingMode.LINEAR, paint = null, strict = true)
                }
            }
            true
        }
    }
}

private inline fun composeBitmap(
    info: ImageInfo,
    fill: (Bitmap) -> Boolean,
): ImageBitmap? {
    val bitmap = Bitmap()
    var complete = false
    try {
        complete = bitmap.allocPixels(info) && fill(bitmap)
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

private fun jpegDecodeSize(
    width: Int,
    height: Int,
): IntSize {
    for (step in JPEG_SCALE_DENOMINATOR - 1 downTo 2) {
        val scaledWidth = jpegDimension(width, step)
        val scaledHeight = jpegDimension(height, step)
        if (scaledWidth.toLong() * scaledHeight <= MAX_PICTURE_PIXELS) {
            return IntSize(scaledWidth, scaledHeight)
        }
    }
    return IntSize(jpegDimension(width, 1), jpegDimension(height, 1))
}

private fun jpegDimension(
    full: Int,
    step: Int,
): Int = (full * step + JPEG_SCALE_DENOMINATOR - 1) / JPEG_SCALE_DENOMINATOR
