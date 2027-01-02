package com.parsleyj.vektor.raster

import androidx.compose.ui.graphics.PixelMap

internal fun RasterImage.toRasterPixelMap(): PixelMap {
    val pixels = readPixels()
    return PixelMap(
        buffer = pixels.toIntArray(),
        width = pixels.size.width,
        height = pixels.size.height,
        bufferOffset = 0,
        stride = pixels.size.width,
    )
}

internal val RasterImage.width: Int get() = size.width

internal val RasterImage.height: Int get() = size.height
