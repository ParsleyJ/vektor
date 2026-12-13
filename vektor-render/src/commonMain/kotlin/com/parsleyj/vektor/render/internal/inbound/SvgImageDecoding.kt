package com.parsleyj.vektor.render.internal.inbound

import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.DecodedImage
import com.parsleyj.vektor.core.ImageDecoder
import com.parsleyj.vektor.render.RenderKoin
import com.parsleyj.vektor.render.internal.domain.ResolveNestedSvg
import org.koin.core.parameter.parametersOf
import kotlin.concurrent.Volatile

/**
 * An [ImageDecoder] that decodes SVG documents referenced by `<image>`
 * on top of a [platform] raster codec: payloads the codec rejects go to the
 * [ResolveNestedSvg] use case, which sniffs, parses and rasterizes them
 * off-screen through [rasterizer].
 *
 * **Recursion guard (ADR-0020 policy, keyed by content):** [seen] carries
 * the content hashes of every SVG payload currently being decoded up the
 * chain; [ResolveNestedSvg] refuses repeats and over-deep chains. The inner
 * rasterize re-enters through a new decoder carrying the grown set.
 *
 * [fontResolver] is forwarded to the inner rasterize, so text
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
     * then holds bitmaps that depend on [fontResolver].
     */
    @Volatile
    internal var decodedSvg: Boolean = false
        private set

    override suspend fun decode(bytes: ByteArray): DecodedImage? {
        platform.decode(bytes)?.let { return it }
        val resolveNestedSvg = RenderKoin.koin.get<ResolveNestedSvg> { parametersOf(rasterizer, platform, resolver, fontResolver) }
        val decoded = resolveNestedSvg(bytes, seen) ?: return null
        decodedSvg = true
        return decoded
    }
}
