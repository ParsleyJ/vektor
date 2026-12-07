package com.parsleyj.vektor.render

import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.DecodedImage
import com.parsleyj.vektor.core.ImageDecoder
import com.parsleyj.vektor.core.geometry.LengthContext
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.resolve
import com.parsleyj.vektor.core.model.SvgDocument
import kotlin.concurrent.Volatile
import kotlin.math.ceil
import kotlin.text.CharacterCodingException

/**
 * An [ImageDecoder] that decodes SVG documents referenced by `<image>`
 * (issue #184a) on top of a [platform] raster codec: payloads the codec
 * rejects are sniffed for SVG markup, parsed, and rasterized off-screen at
 * [SVG_IMAGE_RASTER_SCALE]× their intrinsic size. The reported
 * [DecodedImage] dimensions are the INTRINSIC user units (so `<image>`
 * auto-sizing behaves like a raster with that natural size) while the
 * backing bitmap is the oversampled render (the draw-time fit rescales).
 *
 * **Recursion guard (ADR-0020 policy, keyed by content):** [seen] carries
 * the content hashes of every SVG payload currently being decoded up the
 * chain. A payload whose hash is already present — a self- or mutually-
 * recursive image reference — refuses to decode (`null` → the `<image>`
 * stays unresolved and paints nothing, matching resvg), as does any chain
 * deeper than [MAX_SVG_IMAGE_DEPTH]. The inner rasterize re-enters through
 * a new decoder carrying the grown set.
 *
 * [fontResolver] is forwarded to the inner rasterize (issue #342), so text
 * inside a nested SVG resolves fonts like the host document's text.
 *
 * SVGZ (gzip) payloads are not decoded — no cross-platform inflater is
 * available in this tier (documented limitation; the fixtures stay
 * explicit skips).
 */
internal class SvgAwareImageDecoder(
    // Parses and rasterizes the nested document; shares its projection cache.
    private val rasterizer: VektorRasterizer,
    private val platform: ImageDecoder,
    private val resolver: AssetResolver,
    private val seen: Set<Int> = emptySet(),
    private val fontResolver: FontResolver? = null,
) : ImageDecoder {
    /**
     * True once this decoder has rasterized an SVG payload: the loaded tree
     * then holds bitmaps that depend on [fontResolver] (issue #342).
     */
    @Volatile
    internal var decodedSvg: Boolean = false
        private set

    override suspend fun decode(bytes: ByteArray): DecodedImage? {
        platform.decode(bytes)?.let { return it }
        val text = svgTextOrNull(bytes) ?: return null
        val hash = bytes.contentHashCode()
        if (hash in seen || seen.size >= MAX_SVG_IMAGE_DEPTH) {
            return null
        }
        val doc =
            try {
                rasterizer.parser.parse(text).doc
            } catch (_: Exception) {
                return null
            }
        val (w, h) = intrinsicSizeOf(doc)
        if (w <= 0f || h <= 0f) {
            return null
        }
        // Oversampling relies on the viewBox fit to scale content into the
        // larger canvas; a viewBox-less document draws 1:1 user units, so it
        // must rasterize at exactly its intrinsic size.
        val scale =
            if (doc.root.viewBox != null) {
                SVG_IMAGE_RASTER_SCALE
            } else {
                1f
            }
        val ctxLen = LengthContext(viewportRefLength = 0f, fontSize = DEFAULT_FONT_SIZE_PX)
        val hasIntrinsic =
            doc.root.width
                ?.let {
                    if (it.unit != LengthUnit.PERCENT) {
                        it
                    } else {
                        null
                    }
                }?.resolve(ctxLen) != null &&
                doc.root.height
                    ?.let {
                        if (it.unit != LengthUnit.PERCENT) {
                            it
                        } else {
                            null
                        }
                    }?.resolve(ctxLen) != null
        val bitmap =
            rasterizer
                .rasterize(
                    doc,
                    IntSize(
                        ceil(w * scale).toInt().coerceIn(1, MAX_SVG_IMAGE_DIM),
                        ceil(h * scale).toInt().coerceIn(1, MAX_SVG_IMAGE_DIM),
                    ),
                    assetResolver = resolver,
                    fontResolver = fontResolver,
                    imageDecoder = SvgAwareImageDecoder(rasterizer, platform, resolver, seen + hash, fontResolver),
                ).bitmap
        decodedSvg = true
        return DecodedImage(ceil(w).toInt(), ceil(h).toInt(), BitmapKey(bitmap), hasIntrinsicSize = hasIntrinsic)
    }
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

/**
 * The document's intrinsic size in user units (SVG-in-image sizing,
 * issue #184): the root's absolute `width`/`height` when authored
 * (percentages have no containing block here and are ignored), else the
 * `viewBox` dimensions, else the CSS 100×100 fallback resvg uses.
 */
private fun intrinsicSizeOf(doc: SvgDocument): Pair<Float, Float> {
    val root = doc.root
    val ctx = LengthContext(viewportRefLength = 0f, fontSize = DEFAULT_FONT_SIZE_PX)
    val w =
        root.width
            ?.let {
                if (it.unit != LengthUnit.PERCENT) {
                    it
                } else {
                    null
                }
            }?.resolve(ctx)
    val h =
        root.height
            ?.let {
                if (it.unit != LengthUnit.PERCENT) {
                    it
                } else {
                    null
                }
            }?.resolve(ctx)
    if (w != null && h != null) {
        return Pair(w, h)
    }
    root.viewBox?.let { vb ->
        // One authored absolute dimension keeps the viewBox aspect.
        if (w != null) {
            return Pair(w, w * vb.height / vb.width)
        }
        if (h != null) {
            return Pair(h * vb.width / vb.height, h)
        }
        return Pair(vb.width, vb.height)
    }
    return Pair(w ?: DEFAULT_INTRINSIC, h ?: DEFAULT_INTRINSIC)
}

/** Oversampling factor for the off-screen SVG raster (crispness under upscale). */
private const val SVG_IMAGE_RASTER_SCALE = 2.5f

/** Recursion-depth cap for SVG-in-image chains (ADR-0020). */
private const val MAX_SVG_IMAGE_DEPTH = 4

/** Hard cap on the off-screen raster's pixel dimensions. */
private const val MAX_SVG_IMAGE_DIM = 4096

/** Sniff window for the `<svg` start tag. */
private const val SVG_SNIFF_WINDOW = 1024

/** Intrinsic fallback when neither size nor viewBox is authored (resvg parity). */
private const val DEFAULT_INTRINSIC = 100f
