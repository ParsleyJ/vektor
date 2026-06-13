package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.ImageBitmap
import com.parsleyj.vektor.core.DecodedImage
import com.parsleyj.vektor.core.ImageDecoder
import com.parsleyj.vektor.core.ImageRef

/**
 * The opaque [ImageRef.Key] minted by [DefaultImageDecoder] (D18):
 * the decoded bitmap rides inside it, and [ComposeCanvasRenderer]
 * pulls it back out at draw time. Core never sees the type.
 */
internal class BitmapKey(
    val bitmap: ImageBitmap,
) : ImageRef.Key

/**
 * The built-in platform [ImageDecoder] used by `rasterize(...)` and
 * the `Vektor` composable: PNG/JPEG (and whatever else the platform
 * codec handles) via Skia on Skiko targets and `BitmapFactory` on
 * Android. Undecodable payloads yield `null` per the [ImageDecoder]
 * contract — never an exception.
 */
object DefaultImageDecoder : ImageDecoder {
    override suspend fun decode(bytes: ByteArray): DecodedImage? =
        decodeImageBytes(bytes)?.let { DecodedImage(it.width, it.height, BitmapKey(it)) }
}

/** Platform codec hook for [DefaultImageDecoder]; `null` = undecodable. */
internal expect fun decodeImageBytes(bytes: ByteArray): ImageBitmap?
