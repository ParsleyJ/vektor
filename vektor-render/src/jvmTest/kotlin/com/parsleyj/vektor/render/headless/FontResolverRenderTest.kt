package com.parsleyj.vektor.render.headless

import androidx.compose.ui.graphics.PixelMap
import com.parsleyj.vektor.ArgbColor
import com.parsleyj.vektor.FontData
import com.parsleyj.vektor.FontWeight
import com.parsleyj.vektor.PixelSize
import com.parsleyj.vektor.RasterFontResolver
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.rasterFontResolverOf
import com.parsleyj.vektor.render.internal.outbound.fontFamilyOf
import com.parsleyj.vektor.render.toRasterPixelMap
import com.parsleyj.vektor.render.headless.RenderTestSupport.WIDE_CANVAS
import com.parsleyj.vektor.render.headless.RenderTestSupport.rasterizeToPixels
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
    private val mono = bundled("NotoMono-Regular")

    @Test
    public fun `bundled monospace face is used by name`() {
        val issues = mutableListOf<SvgIssue>()
        val doc = document("Brand Mono")
        val resolver = rasterFontResolverOf(mapOf("Brand Mono" to mono))
        assertMono(rasterizeToPixels(doc, WIDE_CANVAS, fontResolver = resolver, onIssue = issues::add))
        assertMono(rasterizeToPixels(doc, WIDE_CANVAS), expected = false)
        assertTrue(issues.isEmpty(), issues.toString())
    }

    @Test
    public fun `resolver face changes pixels`() {
        val doc = document("Brand")
        val first = rasterizeToPixels(doc, WIDE_CANVAS, fontResolver = rasterFontResolverOf(mapOf("Brand" to mono)))
        val display = bundled("SedgwickAveDisplay-Regular")
        val second = rasterizeToPixels(doc, WIDE_CANVAS, fontResolver = rasterFontResolverOf(mapOf("Brand" to display)))
        assertFalse(first.samePixels(second))
    }

    @Test
    public fun `weight selects the bold face`() {
        val regularFace = bundled("NotoSans-Regular")
        val boldFace = bundled("NotoSans-Bold")
        val resolver =
            RasterFontResolver { family, weight, _ ->
                when {
                    family != "Brand" -> null
                    weight.weight >= FontWeight.BOLD.weight -> boldFace
                    else -> regularFace
                }
            }
        val regular = rasterizeToPixels(document("Brand", 400), WIDE_CANVAS, fontResolver = resolver).inkIn(0, 0, 200, 60)
        val boldDoc = document("Brand", 700)
        val boldPixels = rasterizeToPixels(boldDoc, WIDE_CANVAS, fontResolver = resolver)
        val bold = boldPixels.inkIn(0, 0, 200, 60)
        assertTrue(bold > 1.15 * regular, "bold ink $bold versus regular $regular")
        val regularOnly = rasterFontResolverOf(mapOf("Brand" to regularFace))
        assertFalse(
            boldPixels.samePixels(rasterizeToPixels(boldDoc, WIDE_CANVAS, fontResolver = regularOnly)),
            "the bundled bold face must differ from synthesized bold",
        )
    }

    @Test
    public fun `regular font bytes are synthesized to bold`() {
        val resolver = rasterFontResolverOf(mapOf("Brand" to bundled("NotoSans-Regular")))
        val regular = rasterizeToPixels(document("Brand", 400), WIDE_CANVAS, fontResolver = resolver)
        val bold = rasterizeToPixels(document("Brand", 700), WIDE_CANVAS, fontResolver = resolver)
        val regularInk = regular.inkIn(0, 0, 200, 60)
        val boldInk = bold.inkIn(0, 0, 200, 60)
        assertTrue(boldInk > regularInk, "synthesized bold ink $boldInk versus regular $regularInk")
        assertFalse(regular.samePixels(bold), "bold must differ from regular")
    }

    @Test
    public fun `regular font bytes are synthesized to italic`() {
        val resolver = rasterFontResolverOf(mapOf("Brand" to bundled("NotoSans-Regular")))
        val regular = rasterizeToPixels(document("Brand", 400), WIDE_CANVAS, fontResolver = resolver)
        val italic = rasterizeToPixels(document("Brand", 400, style = "italic"), WIDE_CANVAS, fontResolver = resolver)
        assertFalse(regular.samePixels(italic), "italic must differ from upright")
    }

    @Test
    public fun `regular font data keeps its own weight and slant`() {
        val family =
            fontFamilyOf(
                bundled("NotoSans-Regular"),
                androidx.compose.ui.text.font.FontWeight.Bold,
                androidx.compose.ui.text.font.FontStyle.Italic,
            )
        val font = (family as androidx.compose.ui.text.font.FontListFontFamily).fonts.single()
        assertEquals(androidx.compose.ui.text.font.FontWeight.Normal, font.weight)
        assertEquals(androidx.compose.ui.text.font.FontStyle.Normal, font.style)
    }

    /** @covers SVG11.10.10.01 */
    @Test
    public fun `prioritized list falls back to the next family`() {
        val resolver = rasterFontResolverOf(mapOf("Brand Mono" to mono))
        val issues = mutableListOf<SvgIssue>()
        assertTrue(pixels("Missing, Brand Mono", resolver, issues::add).samePixels(pixels("Brand Mono", resolver)))
        assertTrue(issues.isEmpty(), issues.toString())
    }

    @Test
    public fun `miss warns once and falls back to the generic`() {
        val resolver = rasterFontResolverOf(mapOf("Brand" to mono))
        val doc = document("Missing, monospace")
        val result = runBlocking { VektorRasterizer.rasterize(doc, PixelSize(WIDE_CANVAS.width, WIDE_CANVAS.height), background = ArgbColor.WHITE, fontResolver = resolver) }
        val warning = result.issues.single()
        assertEquals(Severity.Warning, warning.severity)
        assertTrue("Missing" in warning.message)
        assertTrue(result.bitmap.toRasterPixelMap().samePixels(pixels("monospace", resolver)))
    }

    @Test
    public fun `generic can be pinned`() {
        assertMono(pixels("sans-serif", rasterFontResolverOf(mapOf("sans-serif" to mono))))
    }

    @Test
    public fun `no resolver walks past named entries to the generic`() {
        val issues = mutableListOf<SvgIssue>()
        assertTrue(pixels("Arial, serif", null, issues::add).samePixels(pixels("serif", null)))
        assertTrue(issues.isEmpty(), issues.toString())
    }

    @Test
    public fun `rasterizeToPng forwards the resolver`() =
        runBlocking {
            val doc = document("Brand")
            val resolver = rasterFontResolverOf(mapOf("Brand" to mono))
            assertFalse(
                VektorRasterizer
                    .rasterizeToPng(
                        doc,
                        PixelSize(WIDE_CANVAS.width, WIDE_CANVAS.height),
                        fontResolver = resolver,
                    ).contentEquals(VektorRasterizer.rasterizeToPng(doc, PixelSize(WIDE_CANVAS.width, WIDE_CANVAS.height))),
            )
        }

    @Test
    public fun `nested svg image text uses the resolver`() {
        val asked = mutableListOf<String>()
        val byName = rasterFontResolverOf(mapOf("Brand Mono" to mono))
        val recording = RasterFontResolver { family, weight, style -> byName.resolve(family, weight, style).also { asked += family } }
        val doc = nestedImageDocument()
        val withFonts = runBlocking { VektorRasterizer.rasterize(doc, PixelSize(WIDE_CANVAS.width, WIDE_CANVAS.height), background = ArgbColor.WHITE, fontResolver = recording) }
        val without = runBlocking { VektorRasterizer.rasterize(doc, PixelSize(WIDE_CANVAS.width, WIDE_CANVAS.height), background = ArgbColor.WHITE) }
        assertTrue("Brand Mono" in asked, asked.toString())
        assertFalse(withFonts.bitmap.toRasterPixelMap().samePixels(without.bitmap.toRasterPixelMap()))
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
            <image width="60" height="60" xlink:href="${svgDataUri(deepest)}"/></svg>"""
        val doc =
            runBlocking {
                VektorParser
                    .parse(
                        """<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" viewBox="0 0 60 60">
                    <image width="60" height="60" xlink:href="${svgDataUri(middle)}"/></svg>""",
                    ).doc
            }
        runBlocking { VektorRasterizer.rasterize(doc, PixelSize(WIDE_CANVAS.width, WIDE_CANVAS.height), fontResolver = recording) }
        assertTrue("Deep" in asked, asked.toString())
    }

    private fun svgDataUri(svg: String): String = "data:image/svg+xml;base64," + Base64.getEncoder().encodeToString(svg.encodeToByteArray())

    private fun nestedImageDocument(): SvgDocument {
        val inner =
            """<svg xmlns="http://www.w3.org/2000/svg" width="200" height="60" viewBox="0 0 200 60">
            <text x="2" y="24" font-family="Brand Mono" font-size="20">iiiiiiiiii</text></svg>"""
        val href = "data:image/svg+xml;base64," + Base64.getEncoder().encodeToString(inner.encodeToByteArray())
        return runBlocking {
            VektorParser
                .parse(
                    """<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" viewBox="0 0 200 60">
                <image x="0" y="0" width="200" height="60" xlink:href="$href"/></svg>""",
                ).doc
        }
    }

    private fun bundled(file: String): FontData =
        FontData("$file.ttf", Files.readAllBytes(Path.of("test-resources/resvg-suite/fonts/$file.ttf")))

    private fun document(
        family: String,
        weight: Int = 400,
        style: String? = null,
    ): SvgDocument =
        runBlocking {
            val styleAttribute = style?.let { """ font-style="$it"""" } ?: ""
            VektorParser
                .parse(
                    """<svg viewBox="0 0 200 60" font-family="$family" font-size="20" font-weight="$weight"$styleAttribute>
            <text x="2" y="24">iiiiiiiiii</text><text x="2" y="54">MMMMMMMMMM</text></svg>""",
                ).doc
        }

    private fun pixels(
        family: String,
        resolver: RasterFontResolver?,
        onIssue: (SvgIssue) -> Unit = {},
    ): PixelMap = rasterizeToPixels(document(family), WIDE_CANVAS, fontResolver = resolver, onIssue = onIssue)

    private fun PixelMap.samePixels(other: PixelMap): Boolean =
        (0 until height).all { y -> (0 until width).all { x -> this[x, y] == other[x, y] } }

    private fun assertMono(
        px: PixelMap,
        expected: Boolean = true,
    ) {
        val narrow = (0 until px.width).last { px.inkIn(it, 0, it + 1, 30) > 0 }
        val wide = (0 until px.width).last { px.inkIn(it, 30, it + 1, 60) > 0 }
        assertEquals(expected, abs(narrow - wide) < 14, "ink extents of i and M strings: $narrow and $wide")
    }
}
