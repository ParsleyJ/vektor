package com.parsleyj.vektor.raster.headless

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import com.parsleyj.vektor.raster.VektorParser
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HugeFilterValuesRenderTest {
    @Test
    fun hugeBlurDrawsLikeCappedBlur() {
        val capped = largeFilterImage(primitive = """<feGaussianBlur stdDeviation="1000"/>""")
        val huge = largeFilterImage(primitive = """<feGaussianBlur stdDeviation="1e38"/>""")
        assertTrue(actual = capped[10, 30].alpha > 0f)
        assertPixelsEqual(expected = capped, actual = huge)
    }

    @Test
    fun hugeShadowDrawsLikeCappedShadow() {
        val capped = largeFilterImage(primitive = """<feDropShadow dx="0" dy="0" stdDeviation="1000"/>""")
        val huge = largeFilterImage(primitive = """<feDropShadow dx="0" dy="0" stdDeviation="1e38"/>""")
        assertTrue(actual = capped[10, 30].alpha > 0f)
        assertPixelsEqual(expected = capped, actual = huge)
    }

    @Test
    fun overflowingGradientDrawsLikeDegenerateGradient() {
        assertEquals(expected = gradientPixel(x = "0"), actual = gradientPixel(x = "3e38%"))
    }

    @Test
    fun malformedDeviationReportsIssueAndDrawsUnblurred() {
        val first = parse(primitive = """<feGaussianBlur stdDeviation="abc"/>""")
        assertTrue(actual = first.issues.isNotEmpty())
        val unblurred =
            RenderTestSupport.rasterizeToPixels(
                doc = parse(primitive = """<feGaussianBlur stdDeviation="0"/>""").doc,
            )
        for (value in listOf("1 abc", "1 2 3", "1 2 3 4")) {
            val malformed = parse(primitive = """<feGaussianBlur stdDeviation="$value"/>""")
            assertEquals(expected = first.issues.size, actual = malformed.issues.size)
            assertPixelsEqual(expected = unblurred, actual = RenderTestSupport.rasterizeToPixels(doc = malformed.doc))
        }
        assertTrue(actual = parse(primitive = """<feGaussianBlur stdDeviation="1 2"/>""").issues.isEmpty())
    }

    @Test
    fun hugeObjectBoundingBoxMorphologyDraws() {
        for (operator in listOf("dilate", "erode")) {
            val capped = boxedFilterImage(primitive = """<feMorphology operator="$operator" radius="1e30"/>""")
            val huge = boxedFilterImage(primitive = """<feMorphology operator="$operator" radius="3e38"/>""")
            assertPixelsEqual(expected = capped, actual = huge)
            val expected =
                if (operator == "dilate") {
                    Color.Red
                } else {
                    Color.White
                }
            assertEquals(expected = expected, actual = capped[33, 10])
        }
    }

    @Test
    fun overflowingObjectBoundingBoxBlurDrawsLikeCappedBlur() {
        val capped = largeFilterImage(primitive = """<feGaussianBlur stdDeviation="1000"/>""", boxed = true)
        val huge = largeFilterImage(primitive = """<feGaussianBlur stdDeviation="3e38"/>""", boxed = true)
        assertTrue(actual = capped[10, 30].alpha > 0f)
        assertPixelsEqual(expected = capped, actual = huge)
    }

    @Test
    fun overflowingGradientTransformDrawsLikeDegenerateGradient() {
        assertEquals(
            expected = transformedGradientPixel(transform = "scale(0)"),
            actual = transformedGradientPixel(transform = "scale(3e38)"),
        )
    }

    @Test
    fun tinyConvolutionDivisorDrawsLikeSmallDivisor() {
        val moderate = filterPixel(primitive = """<feConvolveMatrix order="1" kernelMatrix="1" divisor="0.001"/>""")
        val tiny = filterPixel(primitive = """<feConvolveMatrix order="1" kernelMatrix="1" divisor="1e-40"/>""")
        assertEquals(expected = moderate, actual = tiny)
        assertEquals(expected = Color.Red, actual = tiny)
    }

    private fun parse(primitive: String) =
        runBlocking {
            VektorParser.parse(
                xml = """<svg viewBox="0 0 40 40"><filter id="f">$primitive</filter><rect width="20" height="20" fill="red" filter="url(#f)"/></svg>""",
            )
        }

    private fun filterPixel(primitive: String) =
        RenderTestSupport.rasterizeToPixels(doc = parse(primitive = primitive).doc)[10, 10]

    private fun boxedFilterImage(primitive: String) =
        RenderTestSupport.rasterizeToPixels(
            doc =
                runBlocking {
                    VektorParser
                        .parse(
                            xml = """<svg viewBox="0 0 40 40"><filter id="f" filterUnits="userSpaceOnUse" x="0" y="0" width="40" height="40" primitiveUnits="objectBoundingBox">$primitive</filter><rect width="20" height="20" fill="red" filter="url(#f)"/></svg>""",
                        ).doc
                },
        )

    private fun largeFilterImage(
        primitive: String,
        boxed: Boolean = false,
    ): PixelMap {
        val units =
            if (boxed) {
                "objectBoundingBox"
            } else {
                "userSpaceOnUse"
            }
        val svg =
            """<svg viewBox="0 0 64 64"><filter id="f" filterUnits="userSpaceOnUse" primitiveUnits="$units" x="-3000" y="-3000" width="6000" height="6000" color-interpolation-filters="sRGB">$primitive</filter><rect x="32" y="-300" width="800" height="600" fill="red" filter="url(#f)"/></svg>"""
        return RenderTestSupport.rasterizeToPixels(
            doc =
                runBlocking {
                    VektorParser.parse(xml = svg).doc
                },
            background = Color.Transparent,
        )
    }

    private fun assertPixelsEqual(
        expected: PixelMap,
        actual: PixelMap,
    ) {
        assertEquals(expected = expected.width, actual = actual.width)
        assertEquals(expected = expected.height, actual = actual.height)
        for (y in 0 until expected.height) {
            for (x in 0 until expected.width) {
                assertEquals(expected = expected[x, y], actual = actual[x, y], message = "pixel ($x, $y)")
            }
        }
    }

    private fun transformedGradientPixel(transform: String) =
        RenderTestSupport.rasterizeToPixels(
            doc =
                runBlocking {
                    VektorParser
                        .parse(
                            xml = """<svg viewBox="0 0 40 40"><linearGradient id="g" x1="3e38" gradientTransform="$transform"><stop stop-color="red"/><stop offset="1" stop-color="blue"/></linearGradient><rect width="20" height="20" fill="url(#g)"/></svg>""",
                        ).doc
                },
        )[10, 10]

    private fun gradientPixel(x: String) =
        RenderTestSupport.rasterizeToPixels(
            doc =
                runBlocking {
                    VektorParser
                        .parse(
                            xml = """<svg viewBox="0 0 40 40"><linearGradient id="g" gradientUnits="userSpaceOnUse" x1="$x" x2="0"><stop stop-color="red"/><stop offset="1" stop-color="blue"/></linearGradient><rect width="20" height="20" fill="url(#g)"/></svg>""",
                        ).doc
                },
        )[10, 10]
}
