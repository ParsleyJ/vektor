package com.parsleyj.vektor.internal

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image

internal actual fun encodePng(bitmap: ImageBitmap): ByteArray {
    val skiaBitmap = bitmap.asSkiaBitmap()
    val image = Image.makeFromBitmap(skiaBitmap)
    try {
        val data =
            image.encodeToData(EncodedImageFormat.PNG)
                ?: error("Skiko failed to encode PNG for ${bitmap.width}x${bitmap.height} bitmap")
        try {
            return data.bytes
        } finally {
            data.close()
        }
    } finally {
        image.close()
    }
}
