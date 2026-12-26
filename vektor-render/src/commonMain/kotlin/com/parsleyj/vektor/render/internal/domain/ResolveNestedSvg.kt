package com.parsleyj.vektor.render.internal.domain

import com.parsleyj.vektor.core.DecodedImage
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthContext
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Size
import com.parsleyj.vektor.core.geometry.resolve
import com.parsleyj.vektor.core.model.SvgDocument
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
 * - Recursion guard (ADR-0020 policy, keyed by content): a payload whose
 *   content hash is already in `seen`, or a chain already
 *   [MAX_SVG_IMAGE_DEPTH] deep, decodes to `null` (the `<image>` stays
 *   unresolved and paints nothing, matching resvg). The rasterizer receives
 *   `seen` grown by this payload's hash.
 * - Unparseable markup or a non-positive intrinsic size decodes to `null`.
 * - A document without a `viewBox` rasterizes at exactly its intrinsic
 *   size; each raster dimension is clamped to `1..`[MAX_SVG_IMAGE_DIM].
 * - Failures of the rasterizer, cancellation included, propagate unchanged.
 */
internal class ResolveNestedSvg {
    /**
     * Decode [bytes] as a nested SVG image, with [seen] holding the hashes of
     * the payloads decoding up the chain: the markup parses through [parser]
     * and rasterizes through [rasterizer]. [beforeParse] is called once for markup
     * that is not refused already; what it throws propagates unchanged.
     */
    public suspend inline operator fun invoke(
        bytes: ByteArray,
        seen: Set<Int>,
        parser: NestedSvgParser,
        rasterizer: NestedSvgRasterizer,
        beforeParse: () -> Unit = {},
    ): DecodedImage? {
        val text = svgTextOrNull(bytes) ?: return null
        val hash = bytes.contentHashCode()
        if (hash in seen || seen.size >= MAX_SVG_IMAGE_DEPTH) {
            return null
        }
        beforeParse()
        val doc =
            when (val parse = parser.parse(text)) {
                is NestedParse.Parsed -> parse.doc
                NestedParse.Unparseable -> return null
            }
        val intrinsic = intrinsicSizeOf(doc)
        if (intrinsic.width <= 0f || intrinsic.height <= 0f) {
            return null
        }
        val key =
            rasterizer.rasterize(
                doc,
                rasterDimension(intrinsic.width, doc),
                rasterDimension(intrinsic.height, doc),
                seen + hash,
            )
        return DecodedImage(
            ceil(intrinsic.width).toInt(),
            ceil(intrinsic.height).toInt(),
            key,
            hasIntrinsicSize = hasIntrinsicSize(doc),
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
    return ceil(intrinsic * scale).toInt().coerceIn(MIN_RASTER_DIM, MAX_SVG_IMAGE_DIM)
}

/** Whether both root `width` and `height` of [doc] are absolute lengths. */
private fun hasIntrinsicSize(doc: SvgDocument): Boolean {
    val ctxLen = LengthContext(viewportRefLength = 0f, fontSize = DEFAULT_FONT_SIZE_PX)
    return absoluteOrNull(doc.root.width)?.resolve(ctxLen) != null && absoluteOrNull(doc.root.height)?.resolve(ctxLen) != null
}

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
    val head = text.take(SVG_SNIFF_WINDOW)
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
    val ctx = LengthContext(viewportRefLength = 0f, fontSize = DEFAULT_FONT_SIZE_PX)
    val w = absoluteOrNull(root.width)?.resolve(ctx)
    val h = absoluteOrNull(root.height)?.resolve(ctx)
    if (w != null && h != null) {
        return Size(w, h)
    }
    root.viewBox?.let { vb ->
        // One authored absolute dimension keeps the viewBox aspect.
        if (w != null) {
            return Size(w, w * vb.height / vb.width)
        }
        if (h != null) {
            return Size(h * vb.width / vb.height, h)
        }
        return Size(vb.width, vb.height)
    }
    return Size(w ?: DEFAULT_INTRINSIC, h ?: DEFAULT_INTRINSIC)
}
