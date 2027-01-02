package com.parsleyj.vektor.samples

import androidx.compose.ui.graphics.PixelMap
import com.parsleyj.vektor.raster.RasterImage

/** A Compose [PixelMap] view of this raster, for pixel assertions in samples tests. */
internal fun RasterImage.toPixelMap(): PixelMap {
    val pixels = readPixels()
    return PixelMap(
        buffer = pixels.toIntArray(),
        width = pixels.size.width,
        height = pixels.size.height,
        bufferOffset = 0,
        stride = pixels.size.width,
    )
}

/** Alias matching the render tests' pixel helper name. */
internal fun RasterImage.toRasterPixelMap(): PixelMap = toPixelMap()
