package com.parsleyj.vektor.render.internal.outbound

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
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
internal actual fun decodeImageBytes(bytes: ByteArray): ImageBitmap? {
    val options = BitmapFactory.Options()
    val stored: Bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
    val turn =
        if (options.outMimeType == JPEG_MIME_TYPE) {
            imageTurnFor(exifOrientation(bytes))
        } else {
            null
        }
    val shown = turn?.let { turned(stored, it) } ?: stored
    return shown.asImageBitmap()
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
