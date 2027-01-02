package com.parsleyj.vektor.render.internal.inbound

import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.DecodedImage
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.shared.render.inbound.facade.EmbeddedPictureCount
import com.parsleyj.vektor.shared.render.inbound.facade.NestedSvgRasterizer
import com.parsleyj.vektor.shared.render.inbound.facade.ResolveNestedSvg
import kotlin.concurrent.Volatile

/**
 * An [ImageDecoder] that decodes SVG documents referenced by `<image>`
 * on top of a [platform] raster codec: payloads the codec rejects go to the
 * shared [resolveNestedSvg] use case, which sniffs them, parses them with
 * [rasterizer]'s parser and rasterizes them off-screen through [rasterizer],
 * resolving nested assets through [resolver] and text through
 * [fontResolver].
 *
 * Nested documents parse through [rasterizer]'s shared parser port. The
 * rasterizer port is built through [rasterizerFactory] on the first payload
 * the codec rejects and kept for the decoder's lifetime, so a decoder that only sees raster images, or
 * none, allocates nothing for nested SVG.
 *
 * [depth] is how many SVG pictures are around those of this decoder;
 * [ResolveNestedSvg] refuses the ones that lie too deep (ADR-0020). The inner
 * rasterize re-enters through a new decoder with the next depth.
 *
 * [pictures] counts every SVG payload before it is drawn, at any depth, and
 * passes on the issues of the pictures; one that is over the limit throws.
 *
 * SVGZ (gzip) payloads are not decoded — no cross-platform inflater is
 * available in this tier (documented limitation; the fixtures stay
 * explicit skips).
 */
internal class SvgAwareImageDecoder(
    private val rasterizer: VektorRasterizer,
    private val platform: ImageDecoder,
    private val resolver: AssetResolver,
    private val resolveNestedSvg: ResolveNestedSvg,
    private val rasterizerFactory: NestedSvgRasterizerFactory,
    private val pictures: EmbeddedPictureCount,
    private val fontResolver: FontResolver? = null,
    private val depth: Int = 0,
) : ImageDecoder {
    /**
     * True once this decoder has drawn an SVG payload, or tried to: the
     * loaded tree then depends on [fontResolver].
     */
    @Volatile
    internal var decodedSvg: Boolean = false
        private set

    private var nestedRasterizer: NestedSvgRasterizer? = null

    /** The rasterizer port, or `null` while no payload has been rejected; read by tests only. */
    internal val builtRasterizerPort: NestedSvgRasterizer?
        get() = nestedRasterizer

    override suspend fun decode(bytes: ByteArray): DecodedImage? {
        platform.decode(bytes = bytes)?.let { return it }
        return resolveNestedSvg.resolve(
            bytes = bytes,
            depth = depth,
            parser = rasterizer.nestedParser,
            rasterizer = rasterizerPort(),
        ) {
            // set before the drawing, which a throwing font resolver can end
            decodedSvg = true
            pictures.count(bytes = bytes)
        }
    }

    private fun rasterizerPort(): NestedSvgRasterizer {
        val built =
            nestedRasterizer
                ?: rasterizerFactory.create(
                    rasterizer = rasterizer,
                    platform = platform,
                    resolver = resolver,
                    fontResolver = fontResolver,
                    pictures = pictures,
                )
        nestedRasterizer = built
        return built
    }
}

/**
 * Builds the [NestedSvgRasterizer] port of one [SvgAwareImageDecoder].
 * Implementations hold no state, so one instance serves every decoder.
 */
internal fun interface NestedSvgRasterizerFactory {
    /**
     * A new rasterizer port over [rasterizer]: nested assets resolve through
     * [resolver], text through [fontResolver], and nested images decode over
     * [platform]. [pictures] counts them all.
     */
    public fun create(
        rasterizer: VektorRasterizer,
        platform: ImageDecoder,
        resolver: AssetResolver,
        fontResolver: FontResolver?,
        pictures: EmbeddedPictureCount,
    ): NestedSvgRasterizer
}
