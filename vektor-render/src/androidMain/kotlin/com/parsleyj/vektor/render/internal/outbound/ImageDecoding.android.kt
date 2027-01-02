package com.parsleyj.vektor.render.internal.outbound

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.document.DecodedImage
import com.parsleyj.vektor.render.internal.domain.ImageTurn
import com.parsleyj.vektor.render.internal.domain.imageTurnFor
import java.io.ByteArrayInputStream
import java.io.IOException

private const val JPEG_MIME_TYPE: String = "image/jpeg"

/** Bitmap.createBitmap filtering, off because a right-angle turn maps pixel to pixel; Java takes no named arguments. */
private const val FILTER_PIXELS: Boolean = false

/**
 * `BitmapFactory` decode. It ignores the EXIF orientation of a JPEG, which the Skia codec of the
 * other platforms applies, so a JPEG that has one is turned here.
 */
internal actual fun decodeImageBytes(
    bytes: ByteArray,
    maxPixels: Long,
    onRefused: (Long) -> Unit,
): DecodedImage? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    val width = options.outWidth
    val height = options.outHeight
    if (width <= 0 || height <= 0) {
        return null
    }
    val pixels = width.toLong() * height
    if (pixels > maxPixels) {
        onRefused(pixels)
        return null
    }
    val turn =
        if (options.outMimeType == JPEG_MIME_TYPE) {
            imageTurnFor(orientation = exifOrientation(jpeg = bytes))
        } else {
            null
        }
    options.inSampleSize = sampleSize(width = width, height = height)
    options.inJustDecodeBounds = false
    val stored: Bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
    val shown = turn?.let { turned(stored = stored, turn = it) } ?: stored
    if (shown !== stored) {
        stored.recycle()
    }
    val intrinsic =
        if (turn?.swapsWidthAndHeight == true) {
            IntSize(width = height, height = width)
        } else {
            IntSize(width = width, height = height)
        }
    return decodedRaster(bitmap = shown.asImageBitmap(), intrinsic = intrinsic)
}

/** BitmapFactory rounds the requested factor down to a power of two. */
private fun sampleSize(
    width: Int,
    height: Int,
): Int {
    var sample = 1
    while (((width - 1) / sample + 1).toLong() * ((height - 1) / sample + 1) > MAX_PICTURE_PIXELS) {
        sample *= 2
    }
    return sample
}

/** The EXIF orientation of [jpeg], or [ExifInterface.ORIENTATION_UNDEFINED] when it has no readable one. */
private fun exifOrientation(jpeg: ByteArray): Int =
    try {
        ExifInterface(ByteArrayInputStream(jpeg))
            .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_UNDEFINED)
    } catch (_: IOException) {
        ExifInterface.ORIENTATION_UNDEFINED
    } catch (_: RuntimeException) {
        // The platform reader lets several of these escape when a file's thumbnail entries are broken.
        ExifInterface.ORIENTATION_UNDEFINED
    }

private fun turned(
    stored: Bitmap,
    turn: ImageTurn,
): Bitmap {
    val matrix = Matrix()
    if (turn.isMirrored) {
        matrix.setScale(-1f, 1f)
    }
    matrix.postRotate(turn.clockwiseDegrees.toFloat())
    return Bitmap.createBitmap(stored, 0, 0, stored.width, stored.height, matrix, FILTER_PIXELS)
}
