package com.parsleyj.vektor.render

import com.parsleyj.vektor.core.DecodedImage
import com.parsleyj.vektor.core.ImageDecoder
import com.parsleyj.vektor.core.InternalVektorApi
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.render.internal.outbound.BitmapKey
import com.parsleyj.vektor.render.internal.outbound.decodeImageBytes

/**
 * The built-in platform [ImageDecoder] used by `VektorRasterizer.rasterize(...)` and
 * the `Vektor` composable: PNG/JPEG (and whatever else the platform
 * codec handles) via Skia on Skiko targets and `BitmapFactory` on
 * Android. The EXIF orientation of a JPEG is applied on every platform.
 * Pictures above 16,777,216 pixels use a smaller bitmap and keep their
 * intrinsic size. `rasterize`, `prepareSvg` and `Vektor` give a warning for each;
 * a caller that passes this decoder to `loadAssets` gets none.
 * Undecodable payloads yield `null` per the [ImageDecoder]
 * contract — never an exception.
 */
public object DefaultImageDecoder : ImageDecoder {
    override suspend fun decode(bytes: ByteArray): DecodedImage? = decodeImageBytes(bytes)
}

/** [DefaultImageDecoder] that also gives [onIssue] a warning for each picture it makes smaller. */
@InternalVektorApi
public fun warningImageDecoder(onIssue: (SvgIssue) -> Unit): ImageDecoder =
    object : ImageDecoder {
        override suspend fun decode(bytes: ByteArray): DecodedImage? {
            val picture = decodeImageBytes(bytes)
            warnIfReduced(picture?.key as? BitmapKey, onIssue)
            return picture
        }
    }

private fun warnIfReduced(
    key: BitmapKey?,
    onIssue: (SvgIssue) -> Unit,
) {
    val original = key?.reducedFrom ?: return
    val drawn = key.bitmap
    onIssue(
        SvgIssue(
            Severity.Warning,
            "an embedded picture of ${original.width} × ${original.height} pixels is drawn from a copy of ${drawn.width} × ${drawn.height}",
            source = null,
        ),
    )
}
