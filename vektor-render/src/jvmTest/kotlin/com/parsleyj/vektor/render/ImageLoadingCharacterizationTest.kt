package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.DecodedImage
import com.parsleyj.vektor.core.ImageDecoder
import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.loadAssets
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgImage
import com.parsleyj.vektor.render.internal.outbound.BitmapKey
import com.parsleyj.vektor.render.internal.outbound.ComposeCanvasRenderer
import com.parsleyj.vektor.render.internal.outbound.InMemoryDocumentProjectionCache
import kotlinx.coroutines.runBlocking
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Characterization of the image-loading path behind
 * [VektorRasterizer.prepareSvg] and [VektorRasterizer.rasterize]:
 * [com.parsleyj.vektor.render.internal.inbound.SvgAwareImageDecoder] over [DefaultImageDecoder], the nested-SVG
 * recursion guard, intrinsic sizes, foreign handles, issue order, font
 * lookups and the projection cache's treatment of the caller's decoder.
 *
 * Every assertion records what the code does today so a restructuring can be
 * checked against it. Where a pinned value is a known inefficiency or gap,
 * the comment says it is baseline behaviour, not a goal.
 */
class ImageLoadingCharacterizationTest {
    @Test
    fun `a self-referencing svg image is fetched twice and the outer image still resolves`() {
        val fetched = mutableListOf<String>()
        val issues = mutableListOf<SvgIssue>()
        val resolver = MapResolver(mapOf("self.svg" to SELF_REFERENCING_SVG), fetched)

        val prepared = runBlocking { VektorRasterizer.prepareSvg(outerDocument("self.svg"), resolver, { issues += it }) }

        // Baseline behaviour, not a goal: the outer load fetches the payload,
        // then the nested load fetches it again before the content-hash guard
        // refuses the re-entry.
        assertEquals(listOf("self.svg", "self.svg"), fetched)
        assertEquals(listOf("resolved 10x10 intrinsic=true"), imageRefs(prepared.resolved))
        assertTrue(prepared.dependsOnFontResolver, "a rasterized nested svg marks the tree font-dependent")
        // The refused inner image warns only inside the nested rasterize, whose issues are dropped.
        assertEquals(emptyList(), issues.map { it.message })
    }

    @Test
    fun `an indirect a to b to a cycle is fetched three times and refused at the repeat`() {
        val fetched = mutableListOf<String>()
        val resolver = MapResolver(mapOf("a.svg" to referencing("b.svg"), "b.svg" to referencing("a.svg")), fetched)

        val prepared = runBlocking { VektorRasterizer.prepareSvg(outerDocument("a.svg"), resolver) }

        assertEquals(listOf("a.svg", "b.svg", "a.svg"), fetched)
        assertEquals(listOf("resolved 10x10 intrinsic=true"), imageRefs(prepared.resolved))
    }

    @Test
    fun `a chain of distinct nested svgs stops decoding at depth four`() {
        val fetched = mutableListOf<String>()
        val chain = (0 until CHAIN_LENGTH).associate { "d$it.svg" to referencing("d${it + 1}.svg", tag = "d$it") }
        val resolver = MapResolver(chain, fetched)

        val prepared = runBlocking { VektorRasterizer.prepareSvg(outerDocument("d0.svg"), resolver) }

        // d0..d3 rasterize (four nested levels); d4 is fetched by d3's load but
        // refused by the depth cap, so d5 is never requested.
        assertEquals(listOf("d0.svg", "d1.svg", "d2.svg", "d3.svg", "d4.svg"), fetched)
        assertEquals(listOf("resolved 10x10 intrinsic=true"), imageRefs(prepared.resolved))
    }

    @Test
    fun `decoded raster and nested svg images report these intrinsic sizes and bitmap sizes`() {
        val payloads =
            mapOf(
                "raster.png" to RED_8X8_PNG,
                "sized.svg" to svgBytes("""width="10" height="7""""),
                "viewbox.svg" to svgBytes("""viewBox="0 0 30 20""""),
                "bare.svg" to svgBytes(""),
                "fraction.svg" to svgBytes("""width="12.5" height="5""""),
                "one-dimension.svg" to svgBytes("""width="40" viewBox="0 0 20 10""""),
                "percent.svg" to svgBytes("""width="50%" height="50%" viewBox="0 0 6 3""""),
            )
        val doc = parse(imagesDocument(payloads.keys.toList()))

        val prepared = runBlocking { VektorRasterizer.prepareSvg(doc, MapResolver(payloads, mutableListOf())) }

        assertEquals(
            listOf(
                "resolved 8x8 intrinsic=true bitmap 8x8",
                // No viewBox: rasterized 1:1.
                "resolved 10x7 intrinsic=true bitmap 10x7",
                // viewBox only: oversampled 2.5x.
                "resolved 30x20 intrinsic=false bitmap 75x50",
                // Neither size nor viewBox: the 100x100 fallback, 1:1.
                "resolved 100x100 intrinsic=false bitmap 100x100",
                // Fractional sizes round up.
                "resolved 13x5 intrinsic=true bitmap 13x5",
                // One absolute dimension keeps the viewBox aspect.
                "resolved 40x20 intrinsic=false bitmap 100x50",
                // Percentages are ignored; the viewBox gives the size.
                "resolved 6x3 intrinsic=false bitmap 15x8",
            ),
            imageRefs(prepared.resolved, withBitmap = true),
        )
    }

    @Test
    fun `issues come out as load warnings in document order then pipeline warnings`() {
        val issues = mutableListOf<SvgIssue>()
        val payloads = mapOf("garbage.bin" to "not an image".encodeToByteArray())
        val doc =
            parse(
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" viewBox="0 0 20 20">
                  <image xlink:href="missing.png" width="4" height="4"/>
                  <image xlink:href="garbage.bin" x="5" width="4" height="4"/>
                  <use xlink:href="#nowhere"/>
                </svg>
                """.trimIndent(),
            )

        runBlocking { VektorRasterizer.prepareSvg(doc, MapResolver(payloads, mutableListOf()), { issues += it }) }

        assertEquals(
            listOf(
                "image href 'missing.png' did not resolve; leaving unresolved",
                "image href 'garbage.bin' resolved but did not decode; leaving unresolved",
                // renderTree expands uses before it projects images.
                "unresolved use href '#nowhere'; node dropped",
                "image not loaded; reserving bounds and painting nothing",
                "image not loaded; reserving bounds and painting nothing",
            ),
            issues.map { it.message },
        )
    }

    @Test
    fun `a foreign image handle resolves the image but paints nothing and reports nothing`() {
        val issues = mutableListOf<SvgIssue>()
        val doc = parse(imagesDocument(listOf("foreign.png")))
        val decoder = RecordingForeignDecoder()

        val result =
            runBlocking {
                VektorRasterizer.rasterize(
                    doc,
                    IntSize(RASTER_SIDE, RASTER_SIDE),
                    assetResolver = MapResolver(mapOf("foreign.png" to RED_8X8_PNG), mutableListOf()),
                    onIssue = { issues += it },
                    imageDecoder = decoder,
                )
            }
        assertEquals(1, decoder.minted.size, "rasterize decodes the image once, with the caller's decoder")

        val centre = result.bitmap.toPixelMap()[RASTER_SIDE / 2, RASTER_SIDE / 2]
        assertEquals(0f, centre.alpha, "an unrecognised CustomKey paints nothing; got $centre")
        assertEquals(emptyList(), issues.map { it.message })
        // The same load, inspected: the image resolves at the decoder's 8x8, keyed by the very
        // handle the decoder returned for it.
        val loaded =
            runBlocking { loadAssets(doc, MapResolver(mapOf("foreign.png" to RED_8X8_PNG), mutableListOf()), decoder) }
        assertEquals(listOf("resolved 8x8 intrinsic=true bitmap custom"), imageRefs(loaded, withBitmap = true))
        assertEquals(2, decoder.minted.size)
        assertSame<ImageRef.Key?>(
            decoder.minted.last(),
            keyOf(
                loaded.root.children
                    .filterIsInstance<SvgImage>()
                    .single()
                    .href,
            ),
        )
    }

    @Test
    fun `one headless rasterize looks a font family up twice`() {
        val lookups = mutableListOf<String>()
        val doc =
            parse(
                """
                <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 40 40">
                  <text x="2" y="20" font-family="Brand" font-size="16">A</text>
                </svg>
                """.trimIndent(),
            )

        runBlocking { VektorRasterizer.rasterize(doc, IntSize(RASTER_SIDE, RASTER_SIDE), fontResolver = RecordingFonts(lookups)) }

        // Baseline behaviour, not a goal: the unresolved-font report and the
        // draw each consult the resolver.
        assertEquals(listOf("Brand", "Brand"), lookups)
    }

    @Test
    fun `a projection cache hit ignores a different image decoder from the caller`() {
        val cache = InMemoryDocumentProjectionCache()
        val rasterizer = VektorRasterizer(VektorParser.Default, VektorPipeline.Default, ComposeCanvasRenderer(), cache)
        val resolver = MapResolver(mapOf("red.png" to RED_8X8_PNG), mutableListOf())
        val doc = parse(imagesDocument(listOf("red.png"), size = RASTER_SIDE))
        val firstIssues = mutableListOf<SvgIssue>()
        val secondIssues = mutableListOf<SvgIssue>()

        val first =
            runBlocking {
                rasterizer.rasterize(
                    doc,
                    IntSize(RASTER_SIDE, RASTER_SIDE),
                    assetResolver = resolver,
                    onIssue = { firstIssues += it },
                    imageDecoder = RefusingDecoder,
                )
            }
        cache.resetMisses()
        val second =
            runBlocking {
                rasterizer.rasterize(
                    doc,
                    IntSize(RASTER_SIDE, RASTER_SIDE),
                    assetResolver = resolver,
                    onIssue = { secondIssues += it },
                    imageDecoder = DefaultImageDecoder,
                )
            }
        val fresh =
            runBlocking {
                VektorRasterizer(VektorParser.Default, VektorPipeline.Default, ComposeCanvasRenderer(), InMemoryDocumentProjectionCache())
                    .rasterize(doc, IntSize(RASTER_SIDE, RASTER_SIDE), assetResolver = resolver, imageDecoder = DefaultImageDecoder)
            }

        assertEquals(
            listOf(
                "image href 'red.png' resolved but did not decode; leaving unresolved",
                "image not loaded; reserving bounds and painting nothing",
            ),
            firstIssues.map { it.message },
        )
        assertEquals(0f, centreRed(first.bitmap), "the refusing decoder leaves the image blank")
        // Baseline behaviour, not a goal: the decoder is not a cache key, so the
        // second call hits the tree loaded with the refusing decoder. The image
        // stays blank and the hit reports neither the load nor the pipeline issue.
        assertEquals(0, cache.misses, "the second rasterize is a cache hit")
        assertEquals(0f, centreRed(second.bitmap), "the cached tree still has the unresolved image")
        assertEquals(emptyList(), secondIssues.map { it.message })
        assertEquals(1f, centreRed(fresh.bitmap), "the default decoder paints red on a cold cache")
    }
}

/** Serves fixed payloads by href and records every href it is asked for. */
private class MapResolver(
    private val payloads: Map<String, ByteArray>,
    private val fetched: MutableList<String>,
) : AssetResolver {
    override suspend fun resolve(href: String): ByteArray? {
        fetched += href
        return payloads[href]
    }
}

/** Decoder that rejects every payload. */
private object RefusingDecoder : ImageDecoder {
    override suspend fun decode(bytes: ByteArray): DecodedImage? = null
}

/** Handle no built-in renderer recognises. */
private class ForeignKey : ImageRef.CustomKey

/** Decoder that mints a fresh [ForeignKey] for every payload and keeps each one, in call order. */
private class RecordingForeignDecoder : ImageDecoder {
    val minted: MutableList<ForeignKey> = mutableListOf()

    override suspend fun decode(bytes: ByteArray): DecodedImage {
        val key = ForeignKey()
        minted += key
        return DecodedImage(width = 8, height = 8, key = key)
    }
}

/** Records each family it is asked for and resolves none. */
private class RecordingFonts(
    private val lookups: MutableList<String>,
) : FontResolver {
    override fun resolve(
        family: String,
        weight: FontWeight,
        style: FontStyle,
    ): FontFamily? {
        lookups += family
        return null
    }
}

private fun parse(svg: String): SvgDocument = runBlocking { VektorParser.parse(svg).doc }

/** A 20×20 document with one 10×10 `<image>` pointing at [href]. */
private fun outerDocument(href: String): SvgDocument = parse(imagesDocument(listOf(href)))

/** A document with one `<image>` per href, in order, each [size]×[size] at the origin. */
private fun imagesDocument(
    hrefs: List<String>,
    size: Int = 10,
): String =
    hrefs.joinToString(
        separator = "\n",
        prefix = """<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" viewBox="0 0 $size $size">""",
        postfix = "</svg>",
    ) { """<image xlink:href="$it" width="$size" height="$size"/>""" }

/** A 10×10 nested SVG whose only content is an `<image>` pointing at [href]; [tag] makes payloads distinct. */
private fun referencing(
    href: String,
    tag: String = "",
): ByteArray =
    (
        """<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" """ +
            """width="10" height="10" viewBox="0 0 10 10" id="n$tag">""" +
            """<image xlink:href="$href" width="10" height="10"/></svg>"""
    ).encodeToByteArray()

/** A nested SVG with root attributes [attributes] and one rect. */
private fun svgBytes(attributes: String): ByteArray =
    """<svg xmlns="http://www.w3.org/2000/svg" $attributes><rect width="1" height="1"/></svg>""".encodeToByteArray()

private fun imageRefs(
    doc: SvgDocument,
    withBitmap: Boolean = false,
): List<String> =
    doc.root.children
        .filterIsInstance<SvgImage>()
        .map { describe(it.href, withBitmap) }

private fun describe(
    ref: ImageRef,
    withBitmap: Boolean,
): String =
    when (ref) {
        is ImageRef.Unresolved -> {
            "unresolved ${ref.href}"
        }

        is ImageRef.Resolved -> {
            val base = "resolved ${ref.width}x${ref.height} intrinsic=${ref.hasIntrinsicSize}"
            if (withBitmap) {
                "$base bitmap ${bitmapSize(ref.key)}"
            } else {
                base
            }
        }
    }

private fun bitmapSize(key: ImageRef.Key): String =
    when (key) {
        is BitmapKey -> "${key.bitmap.width}x${key.bitmap.height}"
        is ImageRef.CustomKey -> "custom"
    }

private fun keyOf(ref: ImageRef): ImageRef.Key? =
    when (ref) {
        is ImageRef.Unresolved -> null
        is ImageRef.Resolved -> ref.key
    }

private fun centreRed(bitmap: ImageBitmap): Float = bitmap.toPixelMap()[RASTER_SIDE / 2, RASTER_SIDE / 2].red

private const val RASTER_SIDE = 40

/** Number of distinct nested SVGs in the depth-chain fixture (d0..d5). */
private const val CHAIN_LENGTH = 6

/** A 10×10 nested SVG that points its only `<image>` at itself. */
private val SELF_REFERENCING_SVG: ByteArray = referencing("self.svg")

/** Solid-red 8×8 PNG. */
private val RED_8X8_PNG: ByteArray =
    Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAgAAAAICAIAAABLbSncAAAAEklEQVR4nGP4z8CAFWEXHbQSACj/P8Fu7N9hAAAAAElFTkSuQmCC")
