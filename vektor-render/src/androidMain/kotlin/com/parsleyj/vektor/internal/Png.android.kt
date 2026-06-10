package com.parsleyj.vektor.internal

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import java.io.ByteArrayOutputStream

internal actual fun encodePng(bitmap: ImageBitmap): ByteArray {
    val androidBitmap = bitmap.asAndroidBitmap()
    val output = ByteArrayOutputStream(bitmap.width * bitmap.height)
    val ok = androidBitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
    check(ok) { "Bitmap.compress(PNG) returned false for ${bitmap.width}x${bitmap.height}" }
    return output.toByteArray()
}
