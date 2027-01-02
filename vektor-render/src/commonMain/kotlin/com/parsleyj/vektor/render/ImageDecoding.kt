package com.parsleyj.vektor.render

import com.parsleyj.vektor.document.DecodedImage
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.render.internal.outbound.BitmapKey
import com.parsleyj.vektor.render.internal.outbound.decodeImageBytes

/** Default and highest allowed limit: a four-byte bitmap above it needs more than 2 GB. */
public const val DEFAULT_MAX_IMAGE_PIXELS: Long = 536_870_911L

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
    /**
     * Returns a built-in decoder for an `imageDecoder` parameter, refusing pictures above [maxPixels].
     * The range is 1 through [DEFAULT_MAX_IMAGE_PIXELS]; outside it, throws [IllegalArgumentException].
     */
    public fun withMaxPixels(maxPixels: Long): ImageDecoder {
        require(value = maxPixels in 1..DEFAULT_MAX_IMAGE_PIXELS) {
            "maxPixels must be between 1 and $DEFAULT_MAX_IMAGE_PIXELS"
        }
        return LimitedImageDecoder(maxPixels = maxPixels)
    }

    override suspend fun decode(bytes: ByteArray): DecodedImage? =
        decodeImageBytes(bytes = bytes, maxPixels = DEFAULT_MAX_IMAGE_PIXELS)
}

private data class LimitedImageDecoder(
    val maxPixels: Long,
) : ImageDecoder {
    override suspend fun decode(bytes: ByteArray): DecodedImage? =
        decodeImageBytes(bytes = bytes, maxPixels = maxPixels)
}

/** [DefaultImageDecoder] with warnings for refused, reduced and partial pictures. */
@InternalVektorApi
public fun warningImageDecoder(onIssue: (SvgIssue) -> Unit): ImageDecoder =
    requireNotNull(
        value = warningImageDecoder(onIssue = onIssue, decoder = null),
    ) { "default decoder must be built in" }

/** Adds built-in picture warnings, or returns null for a custom [decoder]. */
@InternalVektorApi
public fun warningImageDecoder(
    onIssue: (SvgIssue) -> Unit,
    decoder: ImageDecoder?,
): ImageDecoder? {
    val limit =
        when (decoder) {
            null, DefaultImageDecoder -> DEFAULT_MAX_IMAGE_PIXELS
            is LimitedImageDecoder -> decoder.maxPixels
            else -> return null
        }
    return object : ImageDecoder {
        override suspend fun decode(bytes: ByteArray): DecodedImage? {
            val picture =
                decodeImageBytes(bytes = bytes, maxPixels = limit) { pixels ->
                    onIssue(
                        SvgIssue(
                            severity = Severity.Warning,
                            message = "an embedded picture declares $pixels pixels, more than the decoder limit of $limit pixels",
                            source = null,
                        ),
                    )
                }
            warnIfPartial(picture = picture, onIssue = onIssue)
            warnIfReduced(key = picture?.key as? BitmapKey, onIssue = onIssue)
            return picture
        }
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
            severity = Severity.Warning,
            message = "an embedded picture of ${picture.width} × ${picture.height} pixels is cut off or damaged; only the part that can be read is drawn",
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
            severity = Severity.Warning,
            message = "an embedded picture of ${original.width} × ${original.height} pixels is drawn from a copy of ${drawn.width} × ${drawn.height}",
            source = null,
        ),
    )
}
