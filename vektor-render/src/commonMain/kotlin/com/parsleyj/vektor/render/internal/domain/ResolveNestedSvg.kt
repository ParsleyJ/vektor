package com.parsleyj.vektor.render.internal.domain

import com.parsleyj.vektor.document.DecodedImage
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthContext
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.Size
import com.parsleyj.vektor.document.geometry.resolve
import com.parsleyj.vektor.document.model.SvgDocument
import kotlin.math.ceil

/**
 * Decodes an SVG payload referenced by `<image>`: the bytes are sniffed for
 * SVG markup, parsed through the call's parser, and rasterized through the
 * call's rasterizer at [SVG_IMAGE_RASTER_SCALE]× their intrinsic size. The reported
 * [DecodedImage] dimensions are the INTRINSIC user units (so `<image>`
 * auto-sizing behaves like a raster with that natural size) while the
 * backing raster is the oversampled render (the draw-time fit rescales).
 *
 * Stateless: the ports arrive as arguments of [invoke], so one instance
 * serves every caller.
 *
 * **Behaviour**
 * - Non-SVG payloads, gzip'd SVGZ included, decode to `null`.
 * - A payload inside [MAX_SVG_IMAGE_DEPTH] others decodes to `null` (the
 *   `<image>` stays unresolved and paints nothing), which also ends a file
 *   that contains itself (ADR-0020). The rasterizer receives the depth of what
 *   is inside this payload.
 * - Unparseable markup or a non-positive intrinsic size decodes to `null`.
 * - A document without a `viewBox` rasterizes at exactly its intrinsic
 *   size; each raster dimension is clamped to `1..`[MAX_SVG_IMAGE_DIM].
 * - Failures of the rasterizer, cancellation included, propagate unchanged.
 */
internal class ResolveNestedSvg {
    /**
     * Decode [bytes] as a nested SVG image inside [depth] others: the markup parses through [parser]
     * and rasterizes through [rasterizer]. [beforeParse] is called once for markup
     * that is not refused already; what it throws propagates unchanged.
     */
    public suspend inline operator fun invoke(
        bytes: ByteArray,
        depth: Int,
        parser: NestedSvgParser,
        rasterizer: NestedSvgRasterizer,
        beforeParse: () -> Unit = {},
    ): DecodedImage? {
        if (depth >= MAX_SVG_IMAGE_DEPTH) {
            return null
        }
        val text = svgTextOrNull(bytes = bytes) ?: return null
        beforeParse()
        val doc =
            when (val parse = parser.parse(text = text)) {
                is NestedParse.Parsed -> parse.doc
                NestedParse.Unparseable -> return null
            }
        val intrinsic = intrinsicSizeOf(doc = doc)
        if (intrinsic.width <= 0f || intrinsic.height <= 0f) {
            return null
        }
        val key =
            rasterizer.rasterize(
                doc = doc,
                width = rasterDimension(intrinsic = intrinsic.width, doc = doc),
                height = rasterDimension(intrinsic = intrinsic.height, doc = doc),
                depth = depth + 1,
            )
        return DecodedImage(
            width = ceil(x = intrinsic.width).toInt(),
            height = ceil(x = intrinsic.height).toInt(),
            key = key,
            hasIntrinsicSize = hasIntrinsicSize(doc = doc),
        )
    }
}

/**
 * Raster pixels for one [intrinsic] dimension of [doc], clamped to
 * `1..`[MAX_SVG_IMAGE_DIM]. Oversampling relies on the viewBox fit to scale
 * content into the larger canvas; a viewBox-less document draws 1:1 user
 * units, so it rasterizes at exactly its intrinsic size.
 */
private fun rasterDimension(
    intrinsic: Float,
    doc: SvgDocument,
): Int {
    val scale =
        if (doc.root.viewBox != null) {
            SVG_IMAGE_RASTER_SCALE
        } else {
            UNSCALED
        }
    return ceil(x = intrinsic * scale).toInt().coerceIn(minimumValue = MIN_RASTER_DIM, maximumValue = MAX_SVG_IMAGE_DIM)
}

/** Whether both root `width` and `height` of [doc] are absolute lengths. */
private fun hasIntrinsicSize(doc: SvgDocument): Boolean =
    absoluteOrNull(length = doc.root.width) != null && absoluteOrNull(length = doc.root.height) != null

/** Shortest payload whose leading bytes are checked for a binary signature. */
private const val MIN_SNIFF_LENGTH: Int = 4

/** First and second bytes of the gzip magic number, which starts SVGZ payloads. */
private const val GZIP_MAGIC_FIRST: Byte = 0x1F.toByte()
private const val GZIP_MAGIC_SECOND: Byte = 0x8B.toByte()

/** Start tag that marks SVG markup in a sniffed text payload. */
private const val SVG_START_TAG: String = "<svg"

/** Font size assumed when resolving lengths of an intrinsic size, in CSS pixels. */
private const val DEFAULT_FONT_SIZE_PX: Float = 16f

/** Oversampling factor for the off-screen SVG raster (crispness under upscale). */
private const val SVG_IMAGE_RASTER_SCALE: Float = 2.5f

/** Raster scale of a document without a `viewBox`: its user units map 1:1 to pixels. */
private const val UNSCALED: Float = 1f

/** Recursion-depth cap for SVG-in-image chains (ADR-0020). */
private const val MAX_SVG_IMAGE_DEPTH: Int = 4

/** Smallest off-screen raster dimension, in pixels. */
private const val MIN_RASTER_DIM: Int = 1

/** Hard cap on the off-screen raster's pixel dimensions. */
private const val MAX_SVG_IMAGE_DIM: Int = 4096

/** Sniff window for the `<svg` start tag. */
private const val SVG_SNIFF_WINDOW: Int = 1024

/** Intrinsic fallback when neither size nor viewBox is authored (resvg parity). */
private const val DEFAULT_INTRINSIC: Float = 100f

/**
 * Sniff [bytes] for SVG markup: decoded as UTF-8, the payload must contain
 * an `<svg` start tag within its first non-whitespace region (XML prologs,
 * comments and DOCTYPEs allowed before it). Returns the text, or `null`
 * for non-SVG payloads (including gzip'd SVGZ, which starts 0x1F 0x8B).
 */
private fun svgTextOrNull(bytes: ByteArray): String? {
    if (bytes.size < MIN_SNIFF_LENGTH) {
        return null
    }
    // Quick binary rejections: gzip magic, PNG/JPEG/GIF signatures.
    if (bytes[0] == GZIP_MAGIC_FIRST && bytes[1] == GZIP_MAGIC_SECOND) {
        return null
    }
    val text =
        try {
            bytes.decodeToString(throwOnInvalidSequence = true)
        } catch (_: CharacterCodingException) {
            return null
        }
    val head = text.take(n = SVG_SNIFF_WINDOW)
    return if (SVG_START_TAG in head) {
        text
    } else {
        null
    }
}

/** [length] when it is authored and absolute; percentages have no containing block here. */
private fun absoluteOrNull(length: Length?): Length? =
    if (length != null && length.unit != LengthUnit.PERCENT) {
        length
    } else {
        null
    }

/**
 * The document's intrinsic size in user units (SVG-in-image sizing): the root's absolute `width`/`height` when authored
 * (percentages have no containing block here and are ignored), else the
 * `viewBox` dimensions, else the CSS 100×100 fallback resvg uses.
 */
private fun intrinsicSizeOf(doc: SvgDocument): Size {
    val root = doc.root
    val ctx = LengthContext(viewportRefLength = 0f, fontSize = root.style.fontSize ?: DEFAULT_FONT_SIZE_PX)
    val w = absoluteOrNull(length = root.width)?.resolve(ctx = ctx)
    val h = absoluteOrNull(length = root.height)?.resolve(ctx = ctx)
    if (w != null && h != null) {
        return Size(width = w, height = h)
    }
    root.viewBox?.let { vb ->
        // One authored absolute dimension keeps the viewBox aspect.
        if (w != null) {
            return Size(width = w, height = w * vb.height / vb.width)
        }
        if (h != null) {
            return Size(width = h * vb.width / vb.height, height = h)
        }
        return Size(width = vb.width, height = vb.height)
    }
    return Size(width = w ?: DEFAULT_INTRINSIC, height = h ?: DEFAULT_INTRINSIC)
}
