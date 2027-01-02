package com.parsleyj.vektor.samples.composition

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image

internal actual fun encodePng(bitmap: ImageBitmap): ByteArray =
    Image
        .makeFromBitmap(bitmap = bitmap.asSkiaBitmap())
        .encodeToData(format = EncodedImageFormat.PNG)
        ?.bytes
        ?: error(message = "Skia could not encode the test bitmap as PNG")
