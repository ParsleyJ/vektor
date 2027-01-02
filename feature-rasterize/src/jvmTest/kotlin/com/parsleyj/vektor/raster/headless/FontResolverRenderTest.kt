package com.parsleyj.vektor.raster.headless

import androidx.compose.ui.graphics.PixelMap
import com.parsleyj.vektor.raster.ArgbColor
import com.parsleyj.vektor.raster.FontData
import com.parsleyj.vektor.raster.FontWeight
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.RasterFontResolver
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.raster.rasterFontResolverOf
import com.parsleyj.vektor.raster.headless.RenderTestSupport.WIDE_CANVAS
import com.parsleyj.vektor.raster.headless.RenderTestSupport.rasterizeToPixels
import com.parsleyj.vektor.infra.draw.assembly.fontFamilyOf
import com.parsleyj.vektor.raster.toRasterPixelMap
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

internal class FontResolverRenderTest {
    private val mono = bundled(file = "NotoMono-Regular")

    @Test
    public fun `bundled monospace face is used by name`() {
        val issues = mutableListOf<SvgIssue>()
        val doc = document(family = "Brand Mono")
        val resolver = rasterFontResolverOf(families = mapOf(pair = "Brand Mono" to mono))
        assertMono(
            px = rasterizeToPixels(doc = doc, size = WIDE_CANVAS, fontResolver = resolver, onIssue = issues::add),
        )
        assertMono(px = rasterizeToPixels(doc = doc, size = WIDE_CANVAS), expected = false)
        assertTrue(actual = issues.isEmpty(), message = issues.toString())
    }

    @Test
    public fun `resolver face changes pixels`() {
        val doc = document(family = "Brand")
        val first =
            rasterizeToPixels(
                doc = doc,
                size = WIDE_CANVAS,
                fontResolver =
                    rasterFontResolverOf(
                        families =
                            mapOf(
                                pair =
                                    "Brand" to mono,
                            ),
                    ),
            )
        val display = bundled(file = "SedgwickAveDisplay-Regular")
        val second =
            rasterizeToPixels(
                doc = doc,
                size = WIDE_CANVAS,
                fontResolver =
                    rasterFontResolverOf(
                        families =
                            mapOf(
                                pair =
                                    "Brand" to display,
                            ),
                    ),
            )
        assertFalse(actual = first.samePixels(other = second))
    }

    @Test
    public fun `weight selects the bold face`() {
        val regularFace = bundled(file = "NotoSans-Regular")
        val boldFace = bundled(file = "NotoSans-Bold")
        val resolver =
            RasterFontResolver { family, weight, _ ->
                when {
                    family != "Brand" -> null
                    weight.weight >= FontWeight.BOLD.weight -> boldFace
                    else -> regularFace
                }
            }
        val regular =
            rasterizeToPixels(
                doc = document(family = "Brand", weight = 400),
                size = WIDE_CANVAS,
                fontResolver = resolver,
            ).inkIn(x0 = 0, y0 = 0, x1 = 200, y1 = 60)
        val boldDoc = document(family = "Brand", weight = 700)
        val boldPixels = rasterizeToPixels(doc = boldDoc, size = WIDE_CANVAS, fontResolver = resolver)
        val bold = boldPixels.inkIn(x0 = 0, y0 = 0, x1 = 200, y1 = 60)
        assertTrue(actual = bold > 1.15 * regular, message = "bold ink $bold versus regular $regular")
        val regularOnly = rasterFontResolverOf(families = mapOf(pair = "Brand" to regularFace))
        assertFalse(
            actual =
                boldPixels.samePixels(
                    other = rasterizeToPixels(doc = boldDoc, size = WIDE_CANVAS, fontResolver = regularOnly),
                ),
            message = "the bundled bold face must differ from synthesized bold",
        )
    }

    @Test
    public fun `regular font bytes are synthesized to bold`() {
        val resolver = rasterFontResolverOf(families = mapOf(pair = "Brand" to bundled(file = "NotoSans-Regular")))
        val regular =
            rasterizeToPixels(
                doc = document(family = "Brand", weight = 400),
                size = WIDE_CANVAS,
                fontResolver = resolver,
            )
        val bold =
            rasterizeToPixels(
                doc = document(family = "Brand", weight = 700),
                size = WIDE_CANVAS,
                fontResolver = resolver,
            )
        val regularInk = regular.inkIn(x0 = 0, y0 = 0, x1 = 200, y1 = 60)
        val boldInk = bold.inkIn(x0 = 0, y0 = 0, x1 = 200, y1 = 60)
        assertTrue(actual = boldInk > regularInk, message = "synthesized bold ink $boldInk versus regular $regularInk")
        assertFalse(actual = regular.samePixels(other = bold), message = "bold must differ from regular")
    }

    @Test
    public fun `regular font bytes are synthesized to italic`() {
        val resolver = rasterFontResolverOf(families = mapOf(pair = "Brand" to bundled(file = "NotoSans-Regular")))
        val regular =
            rasterizeToPixels(
                doc = document(family = "Brand", weight = 400),
                size = WIDE_CANVAS,
                fontResolver = resolver,
            )
        val italic =
            rasterizeToPixels(
                doc = document(family = "Brand", weight = 400, style = "italic"),
                size = WIDE_CANVAS,
                fontResolver = resolver,
            )
        assertFalse(actual = regular.samePixels(other = italic), message = "italic must differ from upright")
    }

    @Test
    public fun `regular font data keeps its own weight and slant`() {
        val family =
            fontFamilyOf(
                identity = bundled(file = "NotoSans-Regular").identity,
                bytes = bundled(file = "NotoSans-Regular").toByteArray(),
                weight = androidx.compose.ui.text.font.FontWeight.Bold,
                style = androidx.compose.ui.text.font.FontStyle.Italic,
            )
        val font = (family as androidx.compose.ui.text.font.FontListFontFamily).fonts.single()
        assertEquals(expected = androidx.compose.ui.text.font.FontWeight.Normal, actual = font.weight)
        assertEquals(expected = androidx.compose.ui.text.font.FontStyle.Normal, actual = font.style)
    }

    /** @covers SVG11.10.10.01 */
    @Test
    public fun `prioritized list falls back to the next family`() {
        val resolver = rasterFontResolverOf(families = mapOf(pair = "Brand Mono" to mono))
        val issues = mutableListOf<SvgIssue>()
        assertTrue(
            actual =
                pixels(
                    family = "Missing, Brand Mono",
                    resolver = resolver,
                    onIssue = issues::add,
                ).samePixels(other = pixels(family = "Brand Mono", resolver = resolver)),
        )
        assertTrue(actual = issues.isEmpty(), message = issues.toString())
    }

    @Test
    public fun `miss warns once and falls back to the generic`() {
        val resolver = rasterFontResolverOf(families = mapOf(pair = "Brand" to mono))
        val doc = document(family = "Missing, monospace")
        val result =
            runBlocking {
                VektorRasterizer.rasterize(
                    document = doc,
                    size = PixelSize(width = WIDE_CANVAS.width, height = WIDE_CANVAS.height),
                    background = ArgbColor.WHITE,
                    fontResolver = resolver,
                )
            }
        val warning = result.issues.single()
        assertEquals(expected = Severity.Warning, actual = warning.severity)
        assertTrue(actual = "Missing" in warning.message)
        assertTrue(
            actual =
                result.bitmap.toRasterPixelMap().samePixels(
                    other = pixels(family = "monospace", resolver = resolver),
                ),
        )
    }

    @Test
    public fun `generic can be pinned`() {
        assertMono(
            px =
                pixels(
                    family = "sans-serif",
                    resolver =
                        rasterFontResolverOf(
                            families =
                                mapOf(
                                    pair =
                                        "sans-serif" to mono,
                                ),
                        ),
                ),
        )
    }

    @Test
    public fun `no resolver walks past named entries to the generic`() {
        val issues = mutableListOf<SvgIssue>()
        assertTrue(
            actual =
                pixels(
                    family = "Arial, serif",
                    resolver = null,
                    onIssue = issues::add,
                ).samePixels(other = pixels(family = "serif", resolver = null)),
        )
        assertTrue(actual = issues.isEmpty(), message = issues.toString())
    }

    @Test
    public fun `rasterizeToPng forwards the resolver`() =
        runBlocking {
            val doc = document(family = "Brand")
            val resolver = rasterFontResolverOf(families = mapOf(pair = "Brand" to mono))
            assertFalse(
                actual =
                    VektorRasterizer
                        .rasterizeToPng(
                            document = doc,
                            size = PixelSize(width = WIDE_CANVAS.width, height = WIDE_CANVAS.height),
                            fontResolver = resolver,
                        ).contentEquals(
                            other =
                                VektorRasterizer.rasterizeToPng(
                                    document = doc,
                                    size = PixelSize(width = WIDE_CANVAS.width, height = WIDE_CANVAS.height),
                                ),
                        ),
            )
        }

    @Test
    public fun `nested svg image text uses the resolver`() {
        val asked = mutableListOf<String>()
        val byName = rasterFontResolverOf(families = mapOf(pair = "Brand Mono" to mono))
        val recording =
            RasterFontResolver { family, weight, style ->
                byName.resolve(family = family, weight = weight, style = style).also {
                    asked +=
                        family
                }
            }
        val doc = nestedImageDocument()
        val withFonts =
            runBlocking {
                VektorRasterizer.rasterize(
                    document = doc,
                    size = PixelSize(width = WIDE_CANVAS.width, height = WIDE_CANVAS.height),
                    background = ArgbColor.WHITE,
                    fontResolver = recording,
                )
            }
        val without =
            runBlocking {
                VektorRasterizer.rasterize(
                    document = doc,
                    size = PixelSize(width = WIDE_CANVAS.width, height = WIDE_CANVAS.height),
                    background = ArgbColor.WHITE,
                )
            }
        assertTrue(actual = "Brand Mono" in asked, message = asked.toString())
        assertFalse(actual = withFonts.bitmap.toRasterPixelMap().samePixels(other = without.bitmap.toRasterPixelMap()))
    }

    @Test
    public fun `two-level nested svg image text uses the resolver`() {
        val asked = mutableListOf<String>()
        val recording = RasterFontResolver { family, _, _ -> null.also { asked += family } }
        val deepest =
            """<svg xmlns="http://www.w3.org/2000/svg" width="60" height="60" viewBox="0 0 60 60">
            <text x="2" y="24" font-family="Deep" font-size="20">A</text></svg>"""
        val middle =
            """<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" width="60" height="60" viewBox="0 0 60 60">
            <image width="60" height="60" xlink:href="${svgDataUri(svg = deepest)}"/></svg>"""
        val doc =
            runBlocking {
                VektorParser
                    .parse(
                        xml = """<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" viewBox="0 0 60 60">
                    <image width="60" height="60" xlink:href="${svgDataUri(svg = middle)}"/></svg>""",
                    ).doc
            }
        runBlocking {
            VektorRasterizer.rasterize(
                document = doc,
                size = PixelSize(width = WIDE_CANVAS.width, height = WIDE_CANVAS.height),
                fontResolver = recording,
            )
        }
        assertTrue(actual = "Deep" in asked, message = asked.toString())
    }

    private fun svgDataUri(svg: String): String =
        "data:image/svg+xml;base64," + Base64.getEncoder().encodeToString(svg.encodeToByteArray())

    private fun nestedImageDocument(): SvgDocument {
        val inner =
            """<svg xmlns="http://www.w3.org/2000/svg" width="200" height="60" viewBox="0 0 200 60">
            <text x="2" y="24" font-family="Brand Mono" font-size="20">iiiiiiiiii</text></svg>"""
        val href = "data:image/svg+xml;base64," + Base64.getEncoder().encodeToString(inner.encodeToByteArray())
        return runBlocking {
            VektorParser
                .parse(
                    xml = """<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" viewBox="0 0 200 60">
                <image x="0" y="0" width="200" height="60" xlink:href="$href"/></svg>""",
                ).doc
        }
    }

    private fun bundled(file: String): FontData =
        FontData(
            identity = "$file.ttf",
            data = Files.readAllBytes(Path.of("test-resources/resvg-suite/fonts/$file.ttf")),
        )

    private fun document(
        family: String,
        weight: Int = 400,
        style: String? = null,
    ): SvgDocument =
        runBlocking {
            val styleAttribute = style?.let { """ font-style="$it"""" } ?: ""
            VektorParser
                .parse(
                    xml = """<svg viewBox="0 0 200 60" font-family="$family" font-size="20" font-weight="$weight"$styleAttribute>
            <text x="2" y="24">iiiiiiiiii</text><text x="2" y="54">MMMMMMMMMM</text></svg>""",
                ).doc
        }

    private fun pixels(
        family: String,
        resolver: RasterFontResolver?,
        onIssue: (SvgIssue) -> Unit = {},
    ): PixelMap =
        rasterizeToPixels(
            doc = document(family = family),
            size = WIDE_CANVAS,
            fontResolver = resolver,
            onIssue = onIssue,
        )

    private fun PixelMap.samePixels(other: PixelMap): Boolean =
        (0 until height).all { y -> (0 until width).all { x -> this[x, y] == other[x, y] } }

    private fun assertMono(
        px: PixelMap,
        expected: Boolean = true,
    ) {
        val narrow = (0 until px.width).last { px.inkIn(x0 = it, y0 = 0, x1 = it + 1, y1 = 30) > 0 }
        val wide = (0 until px.width).last { px.inkIn(x0 = it, y0 = 30, x1 = it + 1, y1 = 60) > 0 }
        assertEquals(
            expected = expected,
            actual = abs(n = narrow - wide) < 14,
            message = "ink extents of i and M strings: $narrow and $wide",
        )
    }
}
