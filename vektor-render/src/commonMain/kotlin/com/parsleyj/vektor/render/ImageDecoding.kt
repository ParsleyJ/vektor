package com.parsleyj.vektor.render

import com.parsleyj.vektor.core.DecodedImage
import com.parsleyj.vektor.core.ImageDecoder
import com.parsleyj.vektor.render.internal.outbound.BitmapKey
import com.parsleyj.vektor.render.internal.outbound.decodeImageBytes

/**
 * The built-in platform [ImageDecoder] used by `VektorRasterizer.rasterize(...)` and
 * the `Vektor` composable: PNG/JPEG (and whatever else the platform
 * codec handles) via Skia on Skiko targets and `BitmapFactory` on
 * Android. The EXIF orientation of a JPEG is applied on every platform.
 * Undecodable payloads yield `null` per the [ImageDecoder]
 * contract — never an exception.
 */
public object DefaultImageDecoder : ImageDecoder {
    override suspend fun decode(bytes: ByteArray): DecodedImage? =
        decodeImageBytes(bytes)?.let { DecodedImage(it.width, it.height, BitmapKey(it)) }
}
