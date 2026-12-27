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
 * a caller that passes this decoder to `loadAssets` gets none. The same holds for a
 * file that is cut off or damaged, of which the readable part is drawn; Android gives
 * no warning for it, and Skia often none for a progressive JPEG, because they do not tell.
 * Undecodable payloads yield `null` per the [ImageDecoder]
 * contract — never an exception.
 */
public object DefaultImageDecoder : ImageDecoder {
    override suspend fun decode(bytes: ByteArray): DecodedImage? = decodeImageBytes(bytes)
}

/** [DefaultImageDecoder] that also gives [onIssue] a warning for each picture it makes smaller or can read only in part. */
@InternalVektorApi
public fun warningImageDecoder(onIssue: (SvgIssue) -> Unit): ImageDecoder =
    object : ImageDecoder {
        override suspend fun decode(bytes: ByteArray): DecodedImage? {
            val picture = decodeImageBytes(bytes)
            warnIfPartial(picture, onIssue)
            warnIfReduced(picture?.key as? BitmapKey, onIssue)
            return picture
        }
    }

private fun warnIfPartial(
    picture: DecodedImage?,
    onIssue: (SvgIssue) -> Unit,
) {
    if ((picture?.key as? BitmapKey)?.isPartial != true) {
        return
    }
    onIssue(
        SvgIssue(
            Severity.Warning,
            "an embedded picture of ${picture.width} × ${picture.height} pixels is cut off or damaged; only the part that can be read is drawn",
            source = null,
        ),
    )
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
