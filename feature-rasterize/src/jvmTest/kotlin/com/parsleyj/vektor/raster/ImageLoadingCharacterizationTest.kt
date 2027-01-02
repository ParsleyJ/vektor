package com.parsleyj.vektor.raster

import androidx.compose.ui.graphics.ImageBitmap
import com.parsleyj.vektor.raster.FontData
import com.parsleyj.vektor.raster.FontWeight
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.RasterFontResolver
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.shared.render.assembly.loadAssets
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.DecodedImage
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgImage
import com.parsleyj.vektor.infra.draw.assembly.BitmapKey
import com.parsleyj.vektor.infra.draw.assembly.ComposeCanvasRenderer
import com.parsleyj.vektor.infra.draw.assembly.DefaultImageDecoder
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.shared.render.assembly.RenderAssembly
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import kotlinx.coroutines.runBlocking
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Characterization of the image-loading path behind
 * [VektorRasterizer.prepareSvg] and [VektorRasterizer.rasterize]:
 * [com.parsleyj.vektor.feature.rasterize.outbound.render.SvgAwareImageDecoder] over [DefaultImageDecoder], the nested-SVG
 * depth limit, intrinsic sizes, foreign handles, issue order, font
 * lookups and the projection cache's treatment of the caller's decoder.
 *
 * Every assertion records what the code does today so a restructuring can be
 * checked against it. Where a pinned value is a known inefficiency or gap,
 * the comment says it is baseline behaviour, not a goal.
 */
class ImageLoadingCharacterizationTest {
    @Test
    fun `a self-referencing svg image stops at depth four and the outer image still resolves`() {
        val fetched = mutableListOf<String>()
        val issues = mutableListOf<SvgIssue>()
        val resolver = MapResolver(payloads = mapOf(pair = "self.svg" to SELF_REFERENCING_SVG), fetched = fetched)

        val prepared =
            runBlocking {
                VektorRasterizer.prepareSvg(
                    document =
                        outerDocument(
                            href = "self.svg",
                        ),
                    resolver = resolver,
                    onIssue = {
                        issues +=
                            it
                    },
                )
            }

        // One read in the outer load and one in each of the four levels; the fifth is not decoded.
        assertEquals(expected = List(size = SELF_REFERENCE_READS) { "self.svg" }, actual = fetched)
        assertEquals(
            expected = listOf(element = "resolved 10x10 intrinsic=true"),
            actual = imageRefs(doc = prepared.resolved),
        )
        assertTrue(
            actual = prepared.dependsOnFontResolver,
            message = "a rasterized nested svg marks the tree font-dependent",
        )
        // The refused inner image warns only inside the nested rasterize, whose issues are dropped.
        assertEquals(expected = emptyList(), actual = issues.map { it.message })
    }

    @Test
    fun `an indirect a to b to a cycle stops at depth four`() {
        val fetched = mutableListOf<String>()
        val resolver =
            MapResolver(
                payloads =
                    mapOf(
                        "a.svg" to referencing(href = "b.svg"),
                        "b.svg" to referencing(href = "a.svg"),
                    ),
                fetched = fetched,
            )

        val prepared =
            runBlocking { VektorRasterizer.prepareSvg(document = outerDocument(href = "a.svg"), resolver = resolver) }

        assertEquals(expected = listOf("a.svg", "b.svg", "a.svg", "b.svg", "a.svg"), actual = fetched)
        assertEquals(
            expected = listOf(element = "resolved 10x10 intrinsic=true"),
            actual = imageRefs(doc = prepared.resolved),
        )
    }

    @Test
    fun `a chain of distinct nested svgs stops decoding at depth four`() {
        val fetched = mutableListOf<String>()
        val chain =
            (0 until CHAIN_LENGTH).associate {
                "d$it.svg" to
                    referencing(
                        href = "d${it + 1}.svg",
                        tag = "d$it",
                    )
            }
        val resolver = MapResolver(payloads = chain, fetched = fetched)

        val prepared =
            runBlocking { VektorRasterizer.prepareSvg(document = outerDocument(href = "d0.svg"), resolver = resolver) }

        // d0..d3 rasterize (four nested levels); d4 is fetched by d3's load but
        // refused by the depth cap, so d5 is never requested.
        assertEquals(expected = listOf("d0.svg", "d1.svg", "d2.svg", "d3.svg", "d4.svg"), actual = fetched)
        assertEquals(
            expected = listOf(element = "resolved 10x10 intrinsic=true"),
            actual = imageRefs(doc = prepared.resolved),
        )
    }

    @Test
    fun `decoded raster and nested svg images report these intrinsic sizes and bitmap sizes`() {
        val payloads =
            mapOf(
                "raster.png" to RED_8X8_PNG,
                "sized.svg" to svgBytes(attributes = """width="10" height="7""""),
                "viewbox.svg" to svgBytes(attributes = """viewBox="0 0 30 20""""),
                "bare.svg" to svgBytes(attributes = ""),
                "fraction.svg" to svgBytes(attributes = """width="12.5" height="5""""),
                "one-dimension.svg" to svgBytes(attributes = """width="40" viewBox="0 0 20 10""""),
                "percent.svg" to svgBytes(attributes = """width="50%" height="50%" viewBox="0 0 6 3""""),
            )
        val doc = parse(svg = imagesDocument(hrefs = payloads.keys.toList()))

        val prepared =
            runBlocking {
                VektorRasterizer.prepareSvg(
                    document = doc,
                    resolver = MapResolver(payloads = payloads, fetched = mutableListOf()),
                )
            }

        assertEquals(
            expected =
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
            actual = imageRefs(doc = prepared.resolved, withBitmap = true),
        )
    }

    @Test
    fun `issues come out as load warnings in document order then pipeline warnings`() {
        val issues = mutableListOf<SvgIssue>()
        val payloads = mapOf(pair = "garbage.bin" to "not an image".encodeToByteArray())
        val doc =
            parse(
                svg =
                    """
                    <svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" viewBox="0 0 20 20">
                      <image xlink:href="missing.png" width="4" height="4"/>
                      <image xlink:href="garbage.bin" x="5" width="4" height="4"/>
                      <use xlink:href="#nowhere"/>
                    </svg>
                    """.trimIndent(),
            )

        runBlocking {
            VektorRasterizer.prepareSvg(
                document = doc,
                resolver =
                    MapResolver(
                        payloads = payloads,
                        fetched = mutableListOf(),
                    ),
                onIssue = {
                    issues +=
                        it
                },
            )
        }

        assertEquals(
            expected =
                listOf(
                    "image href 'missing.png' did not resolve; leaving unresolved",
                    "image href 'garbage.bin' resolved but did not decode; leaving unresolved",
                    // renderTree expands uses before it projects images.
                    "unresolved use href '#nowhere'; node dropped",
                    "image not loaded; reserving bounds and painting nothing",
                    "image not loaded; reserving bounds and painting nothing",
                ),
            actual = issues.map { it.message },
        )
    }

    @Test
    fun `a foreign image handle resolves the image but paints nothing and reports nothing`() {
        val issues = mutableListOf<SvgIssue>()
        val doc = parse(svg = imagesDocument(hrefs = listOf(element = "foreign.png")))
        val decoder = RecordingForeignDecoder()

        val result =
            runBlocking {
                VektorRasterizer.rasterize(
                    document = doc,
                    size = PixelSize(width = RASTER_SIDE, height = RASTER_SIDE),
                    assetResolver =
                        MapResolver(
                            payloads = mapOf(pair = "foreign.png" to RED_8X8_PNG),
                            fetched = mutableListOf(),
                        ),
                    onIssue = { issues += it },
                    imageDecoder = decoder,
                )
            }
        assertEquals(
            expected = 1,
            actual = decoder.minted.size,
            message = "rasterize decodes the image once, with the caller's decoder",
        )

        val centre = result.bitmap.toRasterPixelMap()[RASTER_SIDE / 2, RASTER_SIDE / 2]
        assertEquals(
            expected = 0f,
            actual = centre.alpha,
            message = "an unrecognised CustomKey paints nothing; got $centre",
        )
        assertEquals(expected = emptyList(), actual = issues.map { it.message })
        // The same load, inspected: the image resolves at the decoder's 8x8, keyed by the very
        // handle the decoder returned for it.
        val loaded =
            runBlocking {
                loadAssets(
                    doc = doc,
                    resolver =
                        MapResolver(
                            payloads =
                                mapOf(
                                    pair =
                                        "foreign.png" to RED_8X8_PNG,
                                ),
                            fetched = mutableListOf(),
                        ),
                    decoder = decoder,
                )
            }
        assertEquals(
            expected = listOf(element = "resolved 8x8 intrinsic=true bitmap custom"),
            actual = imageRefs(doc = loaded, withBitmap = true),
        )
        assertEquals(expected = 2, actual = decoder.minted.size)
        assertSame<ImageRef.Key?>(
            expected = decoder.minted.last(),
            actual =
                keyOf(
                    ref =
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
                svg =
                    """
                    <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 40 40">
                      <text x="2" y="20" font-family="Brand" font-size="16">A</text>
                    </svg>
                    """.trimIndent(),
            )

        runBlocking {
            VektorRasterizer.rasterize(
                document = doc,
                size = PixelSize(width = RASTER_SIDE, height = RASTER_SIDE),
                fontResolver = RecordingFonts(lookups = lookups),
            )
        }

        // Baseline behaviour, not a goal: the unresolved-font report and the
        // draw each consult the resolver.
        assertEquals(expected = listOf("Brand", "Brand"), actual = lookups)
    }

    @Test
    fun `a drawing is cached for its image decoder only`() {
        val cache = RenderAssembly.inMemoryDocumentProjectionCache()
        val rasterizer =
            VektorRasterizer(
                pipeline = ProjectAssembly.pipeline(),
                treeRenderer = ComposeCanvasRenderer(),
                projectionCache = cache,
            )
        val resolver = MapResolver(payloads = mapOf(pair = "red.png" to RED_8X8_PNG), fetched = mutableListOf())
        val doc = parse(svg = imagesDocument(hrefs = listOf(element = "red.png"), size = RASTER_SIDE))
        val firstIssues = mutableListOf<SvgIssue>()
        val secondIssues = mutableListOf<SvgIssue>()

        val first =
            runBlocking {
                rasterizer.rasterize(
                    document = doc,
                    size = PixelSize(width = RASTER_SIDE, height = RASTER_SIDE),
                    assetResolver = resolver,
                    onIssue = { firstIssues += it },
                    imageDecoder = RefusingDecoder,
                )
            }
        cache.resetMisses()
        val second =
            runBlocking {
                rasterizer.rasterize(
                    document = doc,
                    size = PixelSize(width = RASTER_SIDE, height = RASTER_SIDE),
                    assetResolver = resolver,
                    onIssue = { secondIssues += it },
                    imageDecoder = DefaultImageDecoder,
                )
            }

        assertEquals(
            expected =
                listOf(
                    "image href 'red.png' resolved but did not decode; leaving unresolved",
                    "image not loaded; reserving bounds and painting nothing",
                ),
            actual = firstIssues.map { it.message },
        )
        assertEquals(
            expected = 0f,
            actual = centreRed(image = first.bitmap),
            message = "the refusing decoder leaves the image blank",
        )
        assertEquals(expected = 1, actual = cache.misses, message = "another decoder is another drawing")
        assertEquals(
            expected = 1f,
            actual = centreRed(image = second.bitmap),
            message = "the default decoder paints red",
        )
        assertEquals(expected = emptyList(), actual = secondIssues.map { it.message })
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
) : RasterFontResolver {
    override fun resolve(
        family: String,
        weight: FontWeight,
        style: com.parsleyj.vektor.document.style.FontStyle,
    ): FontData? {
        lookups += family
        return null
    }
}

private fun parse(svg: String): SvgDocument = runBlocking { VektorParser.parse(xml = svg).doc }

/** A 20×20 document with one 10×10 `<image>` pointing at [href]. */
private fun outerDocument(href: String): SvgDocument = parse(svg = imagesDocument(hrefs = listOf(element = href)))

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
        .map { describe(ref = it.href, withBitmap = withBitmap) }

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
                "$base bitmap ${bitmapSize(key = ref.key)}"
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

private fun centreRed(image: com.parsleyj.vektor.raster.RasterImage): Float =
    image.toRasterPixelMap()[RASTER_SIDE / 2, RASTER_SIDE / 2].red

private const val RASTER_SIDE = 40

/** Number of distinct nested SVGs in the depth-chain fixture (d0..d5). */
private const val SELF_REFERENCE_READS: Int = 5
private const val CHAIN_LENGTH = 6

/** A 10×10 nested SVG that points its only `<image>` at itself. */
private val SELF_REFERENCING_SVG: ByteArray = referencing(href = "self.svg")

/** Solid-red 8×8 PNG. */
private val RED_8X8_PNG: ByteArray =
    Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAgAAAAICAIAAABLbSncAAAAEklEQVR4nGP4z8CAFWEXHbQSACj/P8Fu7N9hAAAAAElFTkSuQmCC",
    )
