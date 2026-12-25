package com.parsleyj.vektor.render.internal.inbound

import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.DecodedImage
import com.parsleyj.vektor.core.ImageDecoder
import com.parsleyj.vektor.render.internal.domain.EmbeddedPictureCount
import com.parsleyj.vektor.render.internal.domain.NestedSvgRasterizer
import com.parsleyj.vektor.render.internal.domain.ResolveNestedSvg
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
 * **Recursion guard (ADR-0020 policy, keyed by content):** [seen] carries
 * the content hashes of every SVG payload currently being decoded up the
 * chain; [ResolveNestedSvg] refuses repeats and over-deep chains. The inner
 * rasterize re-enters through a new decoder carrying the grown set.
 *
 * [pictures] counts what the pictures create, at any depth; once that is too
 * much, an SVG payload decodes to `null`. It also passes on their issues.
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
    private val seen: Set<Int> = emptySet(),
) : ImageDecoder {
    /**
     * True once this decoder has rasterized an SVG payload, or tried to: the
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
        platform.decode(bytes)?.let { return it }
        if (!pictures.admits(bytes)) {
            return null
        }
        // Set before the drawing, which a throwing font resolver can end.
        return resolveNestedSvg(bytes, seen, rasterizer.nestedParser, rasterizerPort(), onRasterize = { decodedSvg = true })
    }

    private fun rasterizerPort(): NestedSvgRasterizer {
        val built = nestedRasterizer ?: rasterizerFactory.create(rasterizer, platform, resolver, fontResolver, pictures)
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
