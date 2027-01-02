package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import com.parsleyj.vektor.ImageFormat
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image

internal actual fun encodeImage(
    bitmap: ImageBitmap,
    format: ImageFormat,
    quality: Int,
): ByteArray {
    val skiaFormat =
        when (format) {
            ImageFormat.PNG -> EncodedImageFormat.PNG
            ImageFormat.WEBP -> EncodedImageFormat.WEBP
            ImageFormat.JPEG -> EncodedImageFormat.JPEG
        }
    val skiaBitmap = bitmap.asSkiaBitmap()
    val image = Image.makeFromBitmap(bitmap = skiaBitmap)
    try {
        val data =
            image.encodeToData(format = skiaFormat, quality = quality)
                ?: error(message = "Skiko failed to encode $format for ${bitmap.width}x${bitmap.height} bitmap")
        try {
            return data.bytes
        } finally {
            data.close()
        }
    } finally {
        image.close()
    }
}
