package com.parsleyj.vektor.feature.rasterize.outbound.render

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import java.io.ByteArrayOutputStream

// Bitmap.CompressFormat.WEBP is deprecated on API ≥ 30 in favour of
// WEBP_LOSSY / WEBP_LOSSLESS. We target a broad API range, so suppress
// the deprecation warning here rather than branching on API level.
@Suppress("DEPRECATION")
public actual fun encodeImage(
    bitmap: ImageBitmap,
    format: RasterFormat,
    quality: Int,
): ByteArray {
    // PNG is lossless — Android ignores the quality value, but we pass 100
    // explicitly so the branch is self-documenting and symmetric with lossy formats.
    val encoding =
        when (format) {
            RasterFormat.PNG -> Bitmap.CompressFormat.PNG to MAX_QUALITY
            RasterFormat.JPEG -> Bitmap.CompressFormat.JPEG to quality
            RasterFormat.WEBP -> Bitmap.CompressFormat.WEBP to quality
        }
    val androidBitmap = bitmap.asAndroidBitmap()
    val output = ByteArrayOutputStream(bitmap.width * bitmap.height)
    val ok = androidBitmap.compress(encoding.first, encoding.second, output)
    check(value = ok) { "Bitmap.compress($format) returned false for ${bitmap.width}x${bitmap.height}" }
    return output.toByteArray()
}
