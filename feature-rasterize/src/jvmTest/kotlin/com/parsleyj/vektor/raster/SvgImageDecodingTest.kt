package com.parsleyj.vektor.raster

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.DataUriAssetResolver
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.chain
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Pins for SVG-in-`<image>` decoding (ADR-0020): a data-URI
 * SVG payload rasterizes into the image slot, and two references to a
 * self-recursive SVG share its rendering.
 */
class SvgImageDecodingTest {
    /** @covers SVG11.5.7.01 */
    @Test
    fun `an svg data uri renders into the image slot`() {
        // Percent-encoded so the data URI is a legal XML attribute value.
        val inner =
            "%3Csvg xmlns=%22http://www.w3.org/2000/svg%22 width=%2210%22 height=%2210%22%3E" +
                "%3Crect width=%2210%22 height=%2210%22 fill=%22lime%22/%3E%3C/svg%3E"
        val outer =
            """<svg viewBox="0 0 20 20" xmlns="http://www.w3.org/2000/svg">
                <image x="5" y="5" width="10" height="10" href="data:image/svg+xml,$inner"/>
            </svg>"""
        val issues = mutableListOf<Any>()
        val bitmap =
            runBlocking {
                VektorRasterizer
                    .rasterize(
                        document =
                            VektorParser
                                .parse(
                                    xml = outer,
                                ).doc,
                        size = PixelSize(width = 40, height = 40),
                        onIssue = {
                            issues +=
                                it
                        },
                    ).bitmap
            }
        val px = IntArray(size = bitmap.width * bitmap.height)
        bitmap.readPixels(buffer = px)
        val centre = px[20 * bitmap.width + 20]
        val g = (centre shr 8) and 0xFF
        val r = (centre shr 16) and 0xFF
        assertTrue(
            actual = g > 200 && r < 60,
            message = "the embedded SVG's lime rect must paint the image slot; got argb=${centre.toUInt().toString(
                radix = 16,
            )}; issues=$issues",
        )
    }

    @Test
    fun `the size of an svg picture in em is measured with its own font size`() {
        // 40 by 40 units with the font size of 20, whose right edge is lime.
        val picture =
            """<svg width="2em" height="2em" font-size="20"><rect x="34" width="6" height="40" fill="lime"/></svg>"""
        val outer = """<svg viewBox="0 0 40 40"><image width="40" height="40" href="picture.svg"/></svg>"""
        val bitmap =
            runBlocking {
                VektorRasterizer
                    .rasterize(
                        document = VektorParser.parse(xml = outer).doc,
                        size = PixelSize(width = 40, height = 40),
                        assetResolver = AssetResolver { picture.encodeToByteArray() },
                    ).bitmap
            }

        assertEquals(expected = Color.Green, actual = bitmap.toPixelMap()[37, 20])
    }

    @Test
    fun `repeated self-recursive svg references share their rendering`() {
        // The resolver hands back the SAME svg bytes for every href — a
        // self-recursive chain. The depth limit must end it (no stack
        // overflow, no infinite loop); the file draws nothing of its own.
        val selfRef =
            """<svg xmlns="http://www.w3.org/2000/svg" width="10" height="10" viewBox="0 0 10 10">""" +
                """<image width="10" height="10" href="self.svg"/><image width="10" height="10" href="self.svg"/></svg>"""
        val outer =
            """<svg viewBox="0 0 20 20" xmlns="http://www.w3.org/2000/svg">
                <image x="5" y="5" width="10" height="10" href="self.svg"/>
                <image x="5" y="5" width="10" height="10" href="self.svg"/>
            </svg>"""
        val reads = mutableListOf<String>()
        val resolver =
            AssetResolver { href ->
                reads += href
                if (href == "self.svg") {
                    selfRef.encodeToByteArray()
                } else {
                    null
                }
            }
        val bitmap =
            runBlocking {
                VektorRasterizer
                    .rasterize(
                        document = VektorParser.parse(xml = outer).doc,
                        size = PixelSize(width = 40, height = 40),
                        assetResolver = DataUriAssetResolver().chain(other = resolver),
                    ).bitmap
            }
        val px = IntArray(size = bitmap.width * bitmap.height)
        bitmap.readPixels(buffer = px)
        val centre = px[20 * bitmap.width + 20]
        val alpha = (centre ushr 24) and 0xFF
        assertEquals(
            expected =
                List(size = 5) {
                    "self.svg"
                },
            actual = reads,
            message = "one read in the outer load and one in each of the four levels",
        )
        assertTrue(
            actual = alpha == 0,
            message = "the recursive chain must bottom out blank; got argb=${centre.toUInt().toString(radix = 16)}",
        )
    }

    @Test
    fun `each nested reference to a failed href reports its warning`() =
        runBlocking {
            val inner =
                """<svg xmlns="http://www.w3.org/2000/svg" width="10" height="10">
                    <image href="broken.png" width="10" height="10"/>
                    <defs><filter id="f"><feImage href="broken.png"/></filter></defs>
                </svg>"""
            val outer =
                """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 10 10">
                    <image href="inner.svg" width="10" height="10"/>
                </svg>"""
            val reads = mutableListOf<String>()
            val resolver =
                AssetResolver { href ->
                    reads += href
                    if (href == "inner.svg") {
                        inner.encodeToByteArray()
                    } else {
                        error(message = "offline")
                    }
                }
            val issues = mutableListOf<SvgIssue>()
            VektorRasterizer.prepareSvg(
                document = VektorParser.parse(xml = outer).doc,
                resolver = resolver,
                onIssue = issues::add,
            )
            assertEquals(expected = listOf("inner.svg", "broken.png"), actual = reads)
            assertEquals(
                expected =
                    listOf(
                        "image href 'broken.png' did not resolve (offline); leaving unresolved",
                        "feImage href 'broken.png' did not resolve (offline); primitive disabled",
                    ),
                actual = issues.map { it.message },
            )
            assertEquals(expected = listOf(Severity.Warning, Severity.Warning), actual = issues.map { it.severity })
        }
}
