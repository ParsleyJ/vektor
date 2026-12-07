package com.parsleyj.vektor.render.internal

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import com.parsleyj.vektor.ImageFormat
import com.parsleyj.vektor.MAX_QUALITY
import java.io.ByteArrayOutputStream

// Bitmap.CompressFormat.WEBP is deprecated on API ≥ 30 in favour of
// WEBP_LOSSY / WEBP_LOSSLESS. We target a broad API range, so suppress
// the deprecation warning here rather than branching on API level.
@Suppress("DEPRECATION")
internal actual fun encodeImage(
    bitmap: ImageBitmap,
    format: ImageFormat,
    quality: Int,
): ByteArray {
    // PNG is lossless — Android ignores the quality value, but we pass 100
    // explicitly so the branch is self-documenting and symmetric with lossy formats.
    val encoding =
        when (format) {
            ImageFormat.PNG -> Bitmap.CompressFormat.PNG to MAX_QUALITY
            ImageFormat.JPEG -> Bitmap.CompressFormat.JPEG to quality
            ImageFormat.WEBP -> Bitmap.CompressFormat.WEBP to quality
        }
    val androidBitmap = bitmap.asAndroidBitmap()
    val output = ByteArrayOutputStream(bitmap.width * bitmap.height)
    val ok = androidBitmap.compress(encoding.first, encoding.second, output)
    check(ok) { "Bitmap.compress($format) returned false for ${bitmap.width}x${bitmap.height}" }
    return output.toByteArray()
}
