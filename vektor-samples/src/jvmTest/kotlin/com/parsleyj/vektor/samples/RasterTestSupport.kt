package com.parsleyj.vektor.samples

import androidx.compose.ui.graphics.PixelMap
import com.parsleyj.vektor.RasterImage

/** A Compose [PixelMap] view of this raster, for pixel assertions in samples tests. */
internal fun RasterImage.toPixelMap(): PixelMap {
    val pixels = readPixels()
    return PixelMap(pixels.toIntArray(), pixels.size.width, pixels.size.height, 0, pixels.size.width)
}

/** Alias matching the render tests' pixel helper name. */
internal fun RasterImage.toRasterPixelMap(): PixelMap = toPixelMap()
