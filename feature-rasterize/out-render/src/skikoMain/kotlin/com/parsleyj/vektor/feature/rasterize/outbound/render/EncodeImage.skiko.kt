package com.parsleyj.vektor.feature.rasterize.outbound.render

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image

public actual fun encodeImage(
    bitmap: ImageBitmap,
    format: RasterFormat,
    quality: Int,
): ByteArray {
    val skiaFormat =
        when (format) {
            RasterFormat.PNG -> EncodedImageFormat.PNG
            RasterFormat.WEBP -> EncodedImageFormat.WEBP
            RasterFormat.JPEG -> EncodedImageFormat.JPEG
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
